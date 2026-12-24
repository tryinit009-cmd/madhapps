package com.example.update

import android.app.DownloadManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import com.example.AppConfig
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import kotlinx.coroutines.Dispatchers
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
  val notes: String,
  val htmlUrl: String,
)

sealed interface UpdateDownloadStatus {
  data object Idle : UpdateDownloadStatus

  data class Downloading(
    val progressPercent: Int,
    val downloadedBytes: Long,
    val totalBytes: Long,
  ) : UpdateDownloadStatus

  data class Ready(val downloadId: Long) : UpdateDownloadStatus

  data object Failed : UpdateDownloadStatus
}

data class UpdateDialogState(
  val release: GitHubReleaseInfo,
  val status: UpdateDownloadStatus = UpdateDownloadStatus.Idle,
)

/**
 * Parsing versi semantik & pemilihan asset APK HTTPS terbaik dari respons GitHub Releases API.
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
    val body = obj.optString("body").trim()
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
    return GitHubReleaseInfo(
      tagName = tag,
      releaseName = releaseName,
      notes = body,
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
 * Mengelola pengunduhan APK update di background via DownloadManager dengan anti-duplikasi
 * berbasis SharedPreferences, penyimpanan metadata untuk BroadcastReceiver, dan fallback aman
 * tanpa izin REQUEST_INSTALL_PACKAGES.
 */
class ApkDownloadManager(private val context: Context) {
  private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
  private val downloadManager =
    context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager

  fun getSavedPendingUpdate(): PendingUpdateRecord? {
    val tag = prefs.getString(KEY_PENDING_TAG, null)?.takeIf { it.isNotBlank() } ?: return null
    val id = prefs.getLong(KEY_PENDING_DOWNLOAD_ID, -1L)
    if (id <= 0L) return null
    val notes = prefs.getString(KEY_PENDING_NOTES, "").orEmpty()
    val htmlUrl = prefs.getString(KEY_PENDING_HTML_URL, "").orEmpty()
    return PendingUpdateRecord(tagName = tag, downloadId = id, notes = notes, htmlUrl = htmlUrl)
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

  /**
   * Mengecek apakah unduhan untuk tag versi tertentu sudah ada (sedang berjalan atau selesai)
   * tanpa memulai unduhan baru.
   */
  fun findExistingDownloadForTag(tagName: String): Pair<Long, UpdateDownloadStatus>? {
    val savedTag = prefs.getString(KEY_PENDING_TAG, null)
    val savedId = prefs.getLong(KEY_PENDING_DOWNLOAD_ID, -1L)
    if (savedTag != tagName || savedId <= 0L) return null
    val status = queryDownloadStatus(savedId)
    return if (status is UpdateDownloadStatus.Downloading || status is UpdateDownloadStatus.Ready) {
      savedId to status
    } else {
      null
    }
  }

  /**
   * Menghapus file APK hasil unduhan dari DownloadManager beserta notifikasinya begitu versi baru
   * sudah terpasang, lalu menyimpan penanda versi agar pop-up "Update Selesai" tampil sekali.
   */
  fun cleanupInstalledUpdateApkIfNeeded(
    currentVersion: String,
    forceCleanup: Boolean = false,
  ): Boolean {
    val pending = getSavedPendingUpdate()
    val installedLabel = formatVersionTag(currentVersion)
    if (pending == null) {
      if (!forceCleanup) return false
      UpdateNotificationHelper.cancel(context)
      prefs.edit().putString(KEY_JUST_UPDATED_VERSION, installedLabel).apply()
      return true
    }
    val alreadyInstalled =
      forceCleanup || UpdateVersionParser.compareSemver(pending.tagName, currentVersion) <= 0
    if (!alreadyInstalled) return false

    try {
      downloadManager.remove(pending.downloadId)
    } catch (_: Exception) {
      // Abaikan jika entri sudah dihapus manual oleh pengguna
    }

    UpdateNotificationHelper.cancel(context)
    prefs
      .edit()
      .remove(KEY_PENDING_TAG)
      .remove(KEY_PENDING_DOWNLOAD_ID)
      .remove(KEY_PENDING_NOTES)
      .remove(KEY_PENDING_HTML_URL)
      .remove(KEY_AUTO_TRIGGERED_TAG)
      .putString(KEY_JUST_UPDATED_VERSION, installedLabel)
      .apply()
    return true
  }

  fun getOrEnqueueDownload(release: GitHubReleaseInfo, forceRestart: Boolean = false): Long? {
    if (!forceRestart) {
      val savedTag = prefs.getString(KEY_PENDING_TAG, null)
      val savedId = prefs.getLong(KEY_PENDING_DOWNLOAD_ID, -1L)
      if (savedTag == release.tagName && savedId > 0L) {
        val status = queryDownloadStatus(savedId)
        if (status is UpdateDownloadStatus.Downloading || status is UpdateDownloadStatus.Ready) {
          return savedId
        }
      }
    }

    val url = release.apkAsset.downloadUrl
    if (!url.startsWith("https://", ignoreCase = true)) {
      return null
    }

    val safeName =
      release.apkAsset.name.replace(Regex("[^a-zA-Z0-9._-]"), "_").ifBlank {
        "${AppConfig.APP_NAME}-${release.tagName}.apk"
      }

    fun buildRequest(visibility: Int): DownloadManager.Request {
      return DownloadManager.Request(Uri.parse(url)).apply {
        setTitle("${AppConfig.APP_NAME} ${release.tagName}")
        setDescription("Mengunduh pembaruan aplikasi")
        setMimeType(APK_MIME_TYPE)
        setNotificationVisibility(visibility)
        setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, safeName)
      }
    }

    return try {
      // Gunakan VISIBILITY_HIDDEN agar hanya notifikasi progres kaya milik aplikasi yang tampil
      val downloadId =
        try {
          downloadManager.enqueue(buildRequest(DownloadManager.Request.VISIBILITY_HIDDEN))
        } catch (_: SecurityException) {
          downloadManager.enqueue(
            buildRequest(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
          )
        }
      prefs
        .edit()
        .putString(KEY_PENDING_TAG, release.tagName)
        .putLong(KEY_PENDING_DOWNLOAD_ID, downloadId)
        .putString(KEY_PENDING_NOTES, release.notes)
        .putString(KEY_PENDING_HTML_URL, release.htmlUrl)
        .apply()
      downloadId
    } catch (_: Exception) {
      null
    }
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
          DownloadManager.STATUS_SUCCESSFUL -> UpdateDownloadStatus.Ready(downloadId)
          DownloadManager.STATUS_FAILED -> UpdateDownloadStatus.Failed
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
   * Membuka konfirmasi instalasi sistem Android secara manual. Jika gagal, fallback ke folder
   * Downloads sistem lalu ke halaman HTTPS release di browser.
   */
  fun openInstallerOrFallback(downloadId: Long, fallbackHttpsUrl: String) {
    val fileUri = runCatching { downloadManager.getUriForDownloadedFile(downloadId) }.getOrNull()
    if (fileUri != null) {
      val installIntent =
        Intent(Intent.ACTION_VIEW).apply {
          setDataAndType(fileUri, APK_MIME_TYPE)
          addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
      if (tryStartActivity(installIntent)) return
    }

    val downloadsIntent =
      Intent(DownloadManager.ACTION_VIEW_DOWNLOADS).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
      }
    if (tryStartActivity(downloadsIntent)) return

    if (fallbackHttpsUrl.startsWith("https://", ignoreCase = true)) {
      val browserIntent =
        Intent(Intent.ACTION_VIEW, Uri.parse(fallbackHttpsUrl)).apply {
          addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
      tryStartActivity(browserIntent)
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
    private const val KEY_PENDING_TAG = "pending_tag"
    private const val KEY_PENDING_DOWNLOAD_ID = "pending_download_id"
    private const val KEY_PENDING_NOTES = "pending_notes"
    private const val KEY_PENDING_HTML_URL = "pending_html_url"
    private const val KEY_AUTO_TRIGGERED_TAG = "auto_triggered_tag"
    private const val KEY_JUST_UPDATED_VERSION = "just_updated_version"
    private const val APK_MIME_TYPE = "application/vnd.android.package-archive"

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
