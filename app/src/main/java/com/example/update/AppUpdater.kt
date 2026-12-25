package com.example.update

import android.app.DownloadManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.example.AppConfig
import java.io.BufferedReader
import java.io.File
import java.io.FileOutputStream
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

data class ApkAssetInfo(
  val name: String,
  val downloadUrl: String,
  val sizeBytes: Long,
)

data class GitHubReleaseInfo(
  val tagName: String,
  val releaseName: String,
  val notes: String,
  val htmlUrl: String,
  val apkAsset: ApkAssetInfo,
)

data class PendingUpdateRecord(
  val tagName: String,
  val downloadId: Long,
  val savedUri: String?,
  val savedFileName: String?,
)

enum class InstallLaunchResult {
  LAUNCHED,
  NEEDS_PERMISSION,
  FAILED,
}

sealed interface UpdateDownloadStatus {
  data object Idle : UpdateDownloadStatus

  data object Preparing : UpdateDownloadStatus

  data class Downloading(
    val progressPercent: Int,
    val downloadedBytes: Long,
    val totalBytes: Long,
  ) : UpdateDownloadStatus

  data class Ready(
    val fileName: String,
    val needsPermission: Boolean = false,
    val downloadId: Long = -1L,
  ) : UpdateDownloadStatus

  data object Failed : UpdateDownloadStatus
}

data class UpdateDialogState(
  val release: GitHubReleaseInfo,
  val status: UpdateDownloadStatus = UpdateDownloadStatus.Idle,
)

/**
 * Parsing versi semantik & pemilihan file APK HTTPS terbaik dari respons server pembaruan.
 */
object UpdateVersionParser {
  fun compareSemver(remoteTag: String, currentVersion: String): Int {
    val remoteParts = extractNumericParts(remoteTag)
    val currentParts = extractNumericParts(currentVersion)
    val maxLen = maxOf(remoteParts.size, currentParts.size)
    for (i in 0 until maxLen) {
      val r = remoteParts.getOrElse(i) { 0 }
      val c = currentParts.getOrElse(i) { 0 }
      if (r != c) return r.compareTo(c)
    }
    return 0
  }

  private fun extractNumericParts(raw: String): List<Int> {
    val cleaned =
      raw
        .trim()
        .removePrefix("v")
        .removePrefix("V")
        .substringBefore('-')
        .substringBefore('+')
    if (cleaned.isEmpty()) return listOf(0)
    return cleaned.split('.').map { segment ->
      segment.takeWhile { it.isDigit() }.toIntOrNull() ?: 0
    }
  }

  fun selectBestApkAsset(assets: List<ApkAssetInfo>): ApkAssetInfo? {
    val validHttpsApks =
      assets.filter { asset ->
        asset.name.endsWith(".apk", ignoreCase = true) &&
          asset.downloadUrl.startsWith("https://", ignoreCase = true)
      }
    if (validHttpsApks.isEmpty()) return null
    return validHttpsApks.firstOrNull { !it.name.contains("unsigned", ignoreCase = true) }
      ?: validHttpsApks.first()
  }

  fun parseLatestReleaseJson(jsonString: String): GitHubReleaseInfo? {
    val obj = runCatching { JSONObject(jsonString) }.getOrNull() ?: return null
    if (obj.optBoolean("draft", false) || obj.optBoolean("prerelease", false)) {
      return null
    }
    val tag = obj.optString("tag_name").trim().takeIf { it.isNotEmpty() } ?: return null
    val releaseName = obj.optString("name").trim().ifEmpty { tag }
    val htmlUrl =
      obj
        .optString("html_url")
        .trim()
        .takeIf { it.startsWith("https://", ignoreCase = true) } ?: return null

    val assetsArray = obj.optJSONArray("assets") ?: JSONArray()
    val assets = buildList {
      for (i in 0 until assetsArray.length()) {
        val item = assetsArray.optJSONObject(i) ?: continue
        val name = item.optString("name").trim()
        val url = item.optString("browser_download_url").trim()
        val size = item.optLong("size", -1L)
        if (name.isNotEmpty() && url.isNotEmpty()) {
          add(ApkAssetInfo(name = name, downloadUrl = url, sizeBytes = size))
        }
      }
    }

    val bestApk = selectBestApkAsset(assets) ?: return null
    // Catatan rilis eksternal tidak disimpan agar pop-up murni pemberitahuan update & install
    return GitHubReleaseInfo(
      tagName = tag,
      releaseName = releaseName,
      notes = "",
      htmlUrl = htmlUrl,
      apkAsset = bestApk,
    )
  }
}

object GitHubReleaseClient {
  suspend fun fetchLatestRelease(
    owner: String = AppConfig.GITHUB_OWNER,
    repo: String = AppConfig.GITHUB_REPO,
  ): GitHubReleaseInfo? =
    withContext(Dispatchers.IO) {
      if (owner.isBlank() || repo.isBlank()) return@withContext null
      val endpoint = "https://api.github.com/repos/$owner/$repo/releases/latest"
      var connection: HttpURLConnection? = null
      try {
        connection =
          (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 8_000
            readTimeout = 8_000
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "${AppConfig.APP_NAME}-Android-Updater")
          }
        if (connection.responseCode !in 200..299) {
          return@withContext null
        }
        val body =
          BufferedReader(InputStreamReader(connection.inputStream)).use { reader ->
            reader.readText()
          }
        UpdateVersionParser.parseLatestReleaseJson(body)
      } catch (_: Exception) {
        null
      } finally {
        connection?.disconnect()
      }
    }
}

/**
 * Mengelola pengunduhan APK update langsung ke cache internal aplikasi (`cacheDir/updates/`),
 * membagikannya lewat FileProvider terbatas untuk langsung memunculkan pop-up instalasi sistem
 * Android tanpa membuka folder Unduhan, lalu menghapus file bekas begitu versi baru terpasang.
 */
class ApkDownloadManager(private val context: Context) {
  private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
  private val downloadManager =
    context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager

  private val updatesDir: File
    get() = File(context.cacheDir, UPDATES_SUBDIR)

  private fun resolveSafeUpdateFile(fileName: String): File? {
    val clean = sanitizeApkFileName(fileName, "update")
    val base = updatesDir.canonicalFile
    val target = File(base, clean).canonicalFile
    return if (target.path.startsWith(base.path + File.separator)) target else null
  }

  fun canRequestPackageInstalls(): Boolean {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      context.packageManager.canRequestPackageInstalls()
    } else {
      true
    }
  }

  fun getSavedPendingUpdate(): PendingUpdateRecord? {
    val tag = prefs.getString(KEY_PENDING_TAG, null)?.takeIf { it.isNotBlank() } ?: return null
    val id = prefs.getLong(KEY_PENDING_DOWNLOAD_ID, -1L)
    val savedUri = prefs.getString(KEY_SAVED_APK_URI, null)?.takeIf { it.isNotBlank() }
    val savedName = prefs.getString(KEY_SAVED_APK_NAME, null)?.takeIf { it.isNotBlank() }
    if (id <= 0L && savedName == null && savedUri == null) return null
    return PendingUpdateRecord(
      tagName = tag,
      downloadId = id,
      savedUri = savedUri,
      savedFileName = savedName,
    )
  }

  fun hasAutoTriggeredInstall(tagName: String): Boolean {
    return prefs.getString(KEY_AUTO_TRIGGERED_TAG, null) == tagName
  }

  fun markAutoTriggeredInstall(tagName: String) {
    prefs.edit().putString(KEY_AUTO_TRIGGERED_TAG, tagName).apply()
  }

  fun getJustUpdatedVersion(): String? {
    return prefs.getString(KEY_JUST_UPDATED_VERSION, null)?.takeIf { it.isNotBlank() }
  }

  fun clearJustUpdatedVersion() {
    prefs.edit().remove(KEY_JUST_UPDATED_VERSION).apply()
  }

  fun findReadyUpdateForTag(tagName: String): UpdateDownloadStatus.Ready? {
    val pending = getSavedPendingUpdate() ?: return null
    if (pending.tagName != tagName) return null
    val savedName = pending.savedFileName
    if (!savedName.isNullOrBlank()) {
      val cachedFile = resolveSafeUpdateFile(savedName)
      if (cachedFile != null && cachedFile.exists() && cachedFile.length() > 0L) {
        return UpdateDownloadStatus.Ready(
          fileName = cachedFile.name,
          needsPermission = !canRequestPackageInstalls(),
          downloadId = pending.downloadId,
        )
      }
    }
    if (pending.downloadId > 0L) {
      val status = queryDownloadStatus(pending.downloadId)
      if (status is UpdateDownloadStatus.Ready) {
        return status.copy(needsPermission = !canRequestPackageInstalls())
      }
    }
    return null
  }

  /**
   * Mengunduh APK secara streaming HTTPS ke cache internal aplikasi dengan pembaruan progres cepat
   * agar siap langsung dipasang melalui FileProvider tanpa membuka folder Unduhan.
   */
  suspend fun downloadApkDirectly(
    release: GitHubReleaseInfo,
    onProgress: (UpdateDownloadStatus) -> Unit,
  ): UpdateDownloadStatus =
    withContext(Dispatchers.IO) {
      val initialUrl = release.apkAsset.downloadUrl
      if (!initialUrl.startsWith("https://", ignoreCase = true)) {
        return@withContext UpdateDownloadStatus.Failed
      }
      val safeFileName = sanitizeApkFileName(release.apkAsset.name, release.tagName)
      val finalFile = resolveSafeUpdateFile(safeFileName) ?: return@withContext UpdateDownloadStatus.Failed
      val dir = updatesDir
      if (!dir.exists() && !dir.mkdirs()) return@withContext UpdateDownloadStatus.Failed

      val partFile = File(dir, "$safeFileName.part")
      onProgress(UpdateDownloadStatus.Preparing)

      var connection: HttpURLConnection? = null
      try {
        connection = openHttpsConnectionFollowingRedirects(initialUrl)
        if (connection == null) return@withContext UpdateDownloadStatus.Failed
        if (connection.responseCode !in 200..299) return@withContext UpdateDownloadStatus.Failed

        val headerLength = connection.contentLengthLong
        val totalBytes =
          when {
            headerLength > 0L -> headerLength
            release.apkAsset.sizeBytes > 0L -> release.apkAsset.sizeBytes
            else -> -1L
          }

        if (partFile.exists()) partFile.delete()
        var downloadedBytes = 0L
        var lastEmitMs = 0L
        var lastPercent = -1
        val buffer = ByteArray(16 * 1024)

        onProgress(UpdateDownloadStatus.Downloading(0, 0L, totalBytes))

        connection.inputStream.use { input ->
          FileOutputStream(partFile).use { output ->
            while (true) {
              currentCoroutineContext().ensureActive()
              val read = input.read(buffer)
              if (read == -1) break
              output.write(buffer, 0, read)
              downloadedBytes += read
              val now = System.currentTimeMillis()
              val pct =
                if (totalBytes > 0L) {
                  ((downloadedBytes * 100L) / totalBytes).toInt().coerceIn(0, 99)
                } else {
                  0
                }
              if (pct != lastPercent || now - lastEmitMs >= 150L) {
                lastPercent = pct
                lastEmitMs = now
                onProgress(UpdateDownloadStatus.Downloading(pct, downloadedBytes, totalBytes))
              }
            }
            output.flush()
          }
        }

        if (downloadedBytes <= 0L) {
          partFile.delete()
          return@withContext UpdateDownloadStatus.Failed
        }

        // Bersihkan file APK update lama sebelum mengganti dengan file baru
        clearCachedUpdates(exceptFile = partFile)
        if (finalFile.exists()) finalFile.delete()
        if (!partFile.renameTo(finalFile)) {
          partFile.copyTo(finalFile, overwrite = true)
          partFile.delete()
        }

        val prevId = prefs.getLong(KEY_PENDING_DOWNLOAD_ID, -1L)
        if (prevId > 0L) {
          runCatching { downloadManager.remove(prevId) }
        }
        val prevUri = prefs.getString(KEY_SAVED_APK_URI, null)
        if (!prevUri.isNullOrBlank()) {
          runCatching { context.contentResolver.delete(Uri.parse(prevUri), null, null) }
        }

        prefs
          .edit()
          .putString(KEY_PENDING_TAG, release.tagName)
          .putLong(KEY_PENDING_DOWNLOAD_ID, -1L)
          .remove(KEY_SAVED_APK_URI)
          .putString(KEY_SAVED_APK_NAME, finalFile.name)
          .remove(KEY_AUTO_TRIGGERED_TAG)
          .apply()

        onProgress(UpdateDownloadStatus.Downloading(100, downloadedBytes, downloadedBytes))
        UpdateDownloadStatus.Ready(
          fileName = finalFile.name,
          needsPermission = !canRequestPackageInstalls(),
        )
      } catch (e: CancellationException) {
        partFile.delete()
        throw e
      } catch (_: Exception) {
        partFile.delete()
        UpdateDownloadStatus.Failed
      } finally {
        connection?.disconnect()
      }
    }

  private fun openHttpsConnectionFollowingRedirects(startUrl: String): HttpURLConnection? {
    var currentUrl = startUrl
    repeat(MAX_REDIRECTS) {
      if (!currentUrl.startsWith("https://", ignoreCase = true)) return null
      val conn =
        (URL(currentUrl).openConnection() as HttpURLConnection).apply {
          requestMethod = "GET"
          instanceFollowRedirects = false
          connectTimeout = 12_000
          readTimeout = 20_000
          setRequestProperty("User-Agent", "${AppConfig.APP_NAME}-Android-Updater")
          setRequestProperty("Accept", "application/octet-stream,*/*")
        }
      val code = conn.responseCode
      if (
        code == HttpURLConnection.HTTP_MOVED_PERM ||
          code == HttpURLConnection.HTTP_MOVED_TEMP ||
          code == HttpURLConnection.HTTP_SEE_OTHER ||
          code == 307 ||
          code == 308
      ) {
        val location = conn.getHeaderField("Location")?.trim()
        conn.disconnect()
        if (location.isNullOrBlank()) return null
        val resolved = runCatching { URL(URL(currentUrl), location).toString() }.getOrNull() ?: return null
        currentUrl = resolved
      } else {
        return conn
      }
    }
    return null
  }

  private fun clearCachedUpdates(exceptFile: File? = null) {
    val dir = updatesDir
    if (!dir.exists()) return
    dir.listFiles()?.forEach { f ->
      if (exceptFile == null || f.canonicalPath != exceptFile.canonicalPath) {
        runCatching { f.delete() }
      }
    }
  }

  /**
   * Menghapus seluruh file APK bekas update setelah versi baru terpasang, lalu menyimpan
   * penanda versi agar pop-up "Update Selesai" tampil sekali.
   */
  fun cleanupInstalledUpdateApkIfNeeded(
    currentVersion: String,
    forceCleanup: Boolean = false,
  ): Boolean {
    val pending = getSavedPendingUpdate()
    val installedLabel = formatVersionTag(currentVersion)
    if (pending == null) {
      if (!forceCleanup) return false
      clearCachedUpdates()
      UpdateNotificationHelper.cancel(context)
      prefs.edit().putString(KEY_JUST_UPDATED_VERSION, installedLabel).apply()
      return true
    }
    val alreadyInstalled =
      forceCleanup || UpdateVersionParser.compareSemver(pending.tagName, currentVersion) <= 0
    if (!alreadyInstalled) return false

    clearCachedUpdates()
    if (pending.downloadId > 0L) {
      runCatching { downloadManager.remove(pending.downloadId) }
    }
    if (!pending.savedUri.isNullOrBlank()) {
      runCatching { context.contentResolver.delete(Uri.parse(pending.savedUri), null, null) }
    }

    UpdateNotificationHelper.cancel(context)
    prefs
      .edit()
      .remove(KEY_PENDING_TAG)
      .remove(KEY_PENDING_DOWNLOAD_ID)
      .remove(KEY_SAVED_APK_URI)
      .remove(KEY_SAVED_APK_NAME)
      .remove(KEY_AUTO_TRIGGERED_TAG)
      .putString(KEY_JUST_UPDATED_VERSION, installedLabel)
      .apply()
    return true
  }

  fun queryDownloadStatus(downloadId: Long): UpdateDownloadStatus {
    if (downloadId <= 0L) return UpdateDownloadStatus.Failed
    val query = DownloadManager.Query().setFilterById(downloadId)
    return try {
      downloadManager.query(query)?.use { cursor ->
        if (!cursor.moveToFirst()) return UpdateDownloadStatus.Failed
        val statusIdx = cursor.getColumnIndex(DownloadManager.COLUMN_STATUS)
        val bytesIdx = cursor.getColumnIndex(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)
        val totalIdx = cursor.getColumnIndex(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)
        val status = if (statusIdx >= 0) cursor.getInt(statusIdx) else DownloadManager.STATUS_FAILED
        val downloaded = if (bytesIdx >= 0) cursor.getLong(bytesIdx).coerceAtLeast(0L) else 0L
        val total = if (totalIdx >= 0) cursor.getLong(totalIdx) else -1L
        when (status) {
          DownloadManager.STATUS_SUCCESSFUL -> {
            val name = prefs.getString(KEY_SAVED_APK_NAME, null) ?: "${AppConfig.APP_NAME}.apk"
            UpdateDownloadStatus.Ready(
              fileName = name,
              needsPermission = !canRequestPackageInstalls(),
              downloadId = downloadId,
            )
          }
          DownloadManager.STATUS_FAILED -> UpdateDownloadStatus.Failed
          DownloadManager.STATUS_PENDING -> UpdateDownloadStatus.Preparing
          else -> {
            val pct =
              if (total > 0L) ((downloaded * 100L) / total).toInt().coerceIn(0, 99) else 0
            UpdateDownloadStatus.Downloading(pct, downloaded, total)
          }
        }
      } ?: UpdateDownloadStatus.Failed
    } catch (_: Exception) {
      UpdateDownloadStatus.Failed
    }
  }

  /**
   * Langsung memunculkan pop-up instalasi sistem Android tanpa membuka folder Unduhan.
   * Jika izin "Instal aplikasi tidak dikenal" belum aktif (Android 8+), buka layar izin khusus
   * sekali saja agar setelah diizinkan pop-up instalasi langsung terbuka otomatis.
   */
  fun launchDirectInstaller(fileName: String? = null, legacyDownloadId: Long = -1L): InstallLaunchResult {
    if (!canRequestPackageInstalls() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      val settingsIntent =
        Intent(
          Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
          Uri.parse("package:${context.packageName}"),
        ).apply {
          addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
      return if (tryStartActivity(settingsIntent)) {
        InstallLaunchResult.NEEDS_PERMISSION
      } else {
        InstallLaunchResult.FAILED
      }
    }

    val resolvedName = fileName ?: prefs.getString(KEY_SAVED_APK_NAME, null)
    val apkUri: Uri? =
      when {
        !resolvedName.isNullOrBlank() -> {
          val file = resolveSafeUpdateFile(resolvedName)
          if (file != null && file.exists() && file.length() > 0L) {
            runCatching {
              FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            }.getOrNull()
          } else {
            null
          }
        }
        legacyDownloadId > 0L ->
          runCatching { downloadManager.getUriForDownloadedFile(legacyDownloadId) }.getOrNull()
        else -> null
      }

    if (apkUri == null) return InstallLaunchResult.FAILED

    val installIntent =
      Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(apkUri, APK_MIME_TYPE)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
      }
    return if (tryStartActivity(installIntent)) {
      InstallLaunchResult.LAUNCHED
    } else {
      InstallLaunchResult.FAILED
    }
  }

  private fun tryStartActivity(intent: Intent): Boolean {
    return try {
      context.startActivity(intent)
      true
    } catch (_: ActivityNotFoundException) {
      false
    } catch (_: SecurityException) {
      false
    } catch (_: Exception) {
      false
    }
  }

  companion object {
    private const val PREFS_NAME = "madhapps_updater"
    private const val UPDATES_SUBDIR = "updates"
    private const val KEY_PENDING_TAG = "pending_tag"
    private const val KEY_PENDING_DOWNLOAD_ID = "pending_download_id"
    private const val KEY_SAVED_APK_URI = "saved_apk_uri"
    private const val KEY_SAVED_APK_NAME = "saved_apk_name"
    private const val KEY_AUTO_TRIGGERED_TAG = "auto_triggered_tag"
    private const val KEY_JUST_UPDATED_VERSION = "just_updated_version"
    private const val APK_MIME_TYPE = "application/vnd.android.package-archive"
    private const val MAX_REDIRECTS = 5

    fun sanitizeApkFileName(rawName: String, tagName: String): String {
      val cleaned = rawName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
      return when {
        cleaned.isBlank() -> "${AppConfig.APP_NAME}-$tagName.apk"
        cleaned.endsWith(".apk", ignoreCase = true) -> cleaned
        else -> "$cleaned.apk"
      }
    }

    fun formatVersionTag(version: String): String {
      val trimmed = version.trim()
      if (trimmed.isEmpty()) return trimmed
      return if (trimmed.startsWith("v", ignoreCase = true)) trimmed else "v$trimmed"
    }

    fun formatBytes(bytes: Long): String {
      if (bytes <= 0L) return "0 MB"
      val kb = bytes / 1024.0
      val mb = kb / 1024.0
      return if (mb >= 0.1) {
        String.format(Locale.US, "%.1f MB", mb)
      } else {
        String.format(Locale.US, "%.0f KB", kb.coerceAtLeast(1.0))
      }
    }
  }
}
