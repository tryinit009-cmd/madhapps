package com.example.webview

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ActivityNotFoundException
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.Settings
import android.util.Base64
import android.webkit.MimeTypeMap
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.example.R
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

enum class CameraChooserMode {
  NONE,
  IMAGE_ONLY,
  VIDEO_ONLY,
  IMAGE_OR_VIDEO,
}

sealed interface ExportSaveResult {
  data class Saved(
    val fileName: String,
    val mimeType: String,
    val contentUri: Uri?,
  ) : ExportSaveResult

  data object TooLarge : ExportSaveResult

  data object Failed : ExportSaveResult
}

object FileAndMediaHelper {
  private const val CAMERA_CAPTURES_SUBDIR = "camera_captures"
  private const val STALE_CAPTURE_MAX_AGE_MS = 60 * 60 * 1000L
  private const val MAX_EXPORT_FILE_BYTES = 50L * 1024L * 1024L
  private const val MAX_BASE64_LENGTH = 70_000_000 // ~50 MB raw decoded
  private const val MAX_FILENAME_LENGTH = 120

  // Pemetaan ekstensi umum impor/ekspor agar file tidak abu-abu pada perangkat Android lama
  private val extensionToMimeFallback: Map<String, String> =
    mapOf(
      "csv" to "text/csv",
      "tsv" to "text/tab-separated-values",
      "json" to "application/json",
      "xml" to "application/xml",
      "txt" to "text/plain",
      "md" to "text/markdown",
      "pdf" to "application/pdf",
      "doc" to "application/msword",
      "docx" to "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
      "xls" to "application/vnd.ms-excel",
      "xlsx" to "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
      "ppt" to "application/vnd.ms-powerpoint",
      "pptx" to "application/vnd.openxmlformats-officedocument.presentationml.presentation",
      "zip" to "application/zip",
      "rar" to "application/vnd.rar",
      "7z" to "application/x-7z-compressed",
      "jpg" to "image/jpeg",
      "jpeg" to "image/jpeg",
      "png" to "image/png",
      "webp" to "image/webp",
      "gif" to "image/gif",
      "svg" to "image/svg+xml",
      "mp4" to "video/mp4",
      "webm" to "video/webm",
      "mov" to "video/quicktime",
      "mp3" to "audio/mpeg",
      "wav" to "audio/wav",
      "m4a" to "audio/mp4",
      "apk" to "application/vnd.android.package-archive",
    )

  private val mimeToExtensionFallback: Map<String, String> =
    mapOf(
      "text/csv" to "csv",
      "text/comma-separated-values" to "csv",
      "text/tab-separated-values" to "tsv",
      "application/json" to "json",
      "application/xml" to "xml",
      "text/xml" to "xml",
      "text/plain" to "txt",
      "text/html" to "html",
      "application/pdf" to "pdf",
      "application/msword" to "doc",
      "application/vnd.openxmlformats-officedocument.wordprocessingml.document" to "docx",
      "application/vnd.ms-excel" to "xls",
      "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet" to "xlsx",
      "application/vnd.ms-powerpoint" to "ppt",
      "application/vnd.openxmlformats-officedocument.presentationml.presentation" to "pptx",
      "application/zip" to "zip",
      "image/jpeg" to "jpg",
      "image/png" to "png",
      "image/webp" to "webp",
      "image/gif" to "gif",
      "image/svg+xml" to "svg",
      "video/mp4" to "mp4",
      "video/webm" to "webm",
      "audio/mpeg" to "mp3",
      "audio/wav" to "wav",
      "application/vnd.android.package-archive" to "apk",
    )

  fun shouldOfferCameraOption(
    acceptTypes: Array<String>?,
    isCaptureEnabled: Boolean,
  ): CameraChooserMode {
    val tokens =
      acceptTypes
        .orEmpty()
        .flatMap { it.split(",") }
        .map { it.trim().lowercase(Locale.ROOT) }
        .filter { it.isNotEmpty() }

    if (tokens.isEmpty() || tokens.any { it == "*/*" }) {
      return if (isCaptureEnabled) CameraChooserMode.IMAGE_OR_VIDEO else CameraChooserMode.IMAGE_ONLY
    }

    val acceptsImage =
      tokens.any { it.startsWith("image/") || it in setOf(".jpg", ".jpeg", ".png", ".webp", ".gif") }
    val acceptsVideo =
      tokens.any { it.startsWith("video/") || it in setOf(".mp4", ".webm", ".mov", ".3gp") }

    return when {
      acceptsImage && acceptsVideo -> CameraChooserMode.IMAGE_OR_VIDEO
      acceptsImage -> CameraChooserMode.IMAGE_ONLY
      acceptsVideo -> CameraChooserMode.VIDEO_ONLY
      isCaptureEnabled -> CameraChooserMode.IMAGE_ONLY
      else -> CameraChooserMode.NONE
    }
  }

  fun extractAcceptedMimeTypes(
    acceptTypes: Array<String>?,
    extensionResolver: ((String) -> String?)? = { ext ->
      extensionToMimeFallback[ext] ?: runCatching {
        MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
      }.getOrNull()
    },
  ): Array<String> {
    if (acceptTypes.isNullOrEmpty()) return arrayOf("*/*")
    val entries =
      acceptTypes
        .flatMap { it.split(",") }
        .map { it.trim().lowercase(Locale.ROOT) }
        .filter { it.isNotEmpty() }
    if (entries.isEmpty() || entries.any { it == "*/*" }) return arrayOf("*/*")

    var sawUnmappedToken = false
    val resolved =
      entries
        .mapNotNull { entry ->
          when {
            entry.contains("/") -> entry
            entry.startsWith(".") -> {
              val ext = entry.removePrefix(".")
              val mime = extensionResolver?.invoke(ext)
              if (mime == null) sawUnmappedToken = true
              mime
            }
            else -> {
              val mime = extensionResolver?.invoke(entry)
              if (mime == null) sawUnmappedToken = true
              mime
            }
          }
        }
        .distinct()

    return if (resolved.isEmpty() || sawUnmappedToken) arrayOf("*/*") else resolved.toTypedArray()
  }

  fun sanitizeExportFileName(
    rawName: String?,
    mimeType: String?,
    timestampMs: Long = System.currentTimeMillis(),
    mimeExtResolver: ((String) -> String?)? = { mime ->
      mimeToExtensionFallback[mime.lowercase(Locale.ROOT)] ?: runCatching {
        MimeTypeMap.getSingleton().getExtensionFromMimeType(mime)
      }.getOrNull()
    },
  ): String {
    val cleanMime = mimeType?.substringBefore(';')?.trim()?.lowercase(Locale.ROOT).orEmpty()
    val inferredExt =
      if (cleanMime.isNotEmpty() && cleanMime != "application/octet-stream") {
        mimeExtResolver?.invoke(cleanMime)
      } else {
        null
      }

    // Ambil hanya segmen nama file terakhir & bersihkan karakter berbahaya / path traversal
    val lastSegment =
      rawName
        .orEmpty()
        .replace('\\', '/')
        .substringAfterLast('/')
        .replace(Regex("[\\u0000-\\u001F\\u007F:*?\"<>|]"), "_")
        .replace(Regex("\\.{2,}"), ".")
        .trim()
        .trimStart('.')
        .trim()

    val baseCandidate =
      if (lastSegment.isBlank() || lastSegment.equals("downloadfile.bin", ignoreCase = true)) {
        val ext = inferredExt ?: "bin"
        "export_$timestampMs.$ext"
      } else {
        lastSegment
      }

    val withExtension =
      if (baseCandidate.contains('.') && baseCandidate.substringAfterLast('.').length in 1..10) {
        if (
          baseCandidate.endsWith(".bin", ignoreCase = true) &&
            !inferredExt.isNullOrBlank() &&
            inferredExt != "bin"
        ) {
          "${baseCandidate.substringBeforeLast('.')}.$inferredExt"
        } else {
          baseCandidate
        }
      } else if (!inferredExt.isNullOrBlank()) {
        "$baseCandidate.$inferredExt"
      } else {
        baseCandidate
      }

    return if (withExtension.length <= MAX_FILENAME_LENGTH) {
      withExtension
    } else {
      val ext = withExtension.substringAfterLast('.', "")
      if (ext.isNotEmpty() && ext.length <= 10) {
        val stem = withExtension.substringBeforeLast('.').take(MAX_FILENAME_LENGTH - ext.length - 1)
        "$stem.$ext"
      } else {
        withExtension.take(MAX_FILENAME_LENGTH)
      }
    }
  }

  fun isSafeExportUrl(url: String?): Boolean {
    if (url.isNullOrBlank()) return false
    return url.startsWith("blob:https://", ignoreCase = true) ||
      url.startsWith("data:", ignoreCase = true) ||
      url.startsWith("https://", ignoreCase = true)
  }

  fun createTempCameraCaptureFile(context: Context, isVideo: Boolean): Pair<File, Uri>? {
    cleanupStaleCameraCaptures(context)
    return try {
      val dir = File(context.cacheDir, CAMERA_CAPTURES_SUBDIR)
      if (!dir.exists() && !dir.mkdirs()) return null
      val prefix = if (isVideo) "vid_" else "img_"
      val ext = if (isVideo) ".mp4" else ".jpg"
      val base = dir.canonicalFile
      val target = File(base, "$prefix${System.currentTimeMillis()}$ext").canonicalFile
      if (!target.path.startsWith(base.path + File.separator)) return null
      val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", target)
      target to uri
    } catch (_: Exception) {
      null
    }
  }

  fun cleanupStaleCameraCaptures(context: Context) {
    val dir = File(context.cacheDir, CAMERA_CAPTURES_SUBDIR)
    if (!dir.exists()) return
    val cutoff = System.currentTimeMillis() - STALE_CAPTURE_MAX_AGE_MS
    dir.listFiles()?.forEach { file ->
      if (file.lastModified() < cutoff) {
        runCatching { file.delete() }
      }
    }
  }

  suspend fun saveExportedDataToDownloads(
    context: Context,
    dataUri: String,
    fallbackMimeType: String?,
    preferredFileName: String? = null,
  ): ExportSaveResult =
    withContext(Dispatchers.IO) {
      try {
        if (!dataUri.startsWith("data:", ignoreCase = true)) {
          return@withContext ExportSaveResult.Failed
        }
        val commaIndex = dataUri.indexOf(',')
        if (commaIndex == -1) return@withContext ExportSaveResult.Failed
        val header = dataUri.substring(5, commaIndex)
        val payload = dataUri.substring(commaIndex + 1)
        if (payload.length > MAX_BASE64_LENGTH) {
          return@withContext ExportSaveResult.TooLarge
        }

        val isBase64 = header.contains(";base64", ignoreCase = true)
        val mimeType =
          header
            .substringBefore(';')
            .trim()
            .ifBlank {
              fallbackMimeType?.substringBefore(';')?.trim().orEmpty()
            }
            .ifBlank { "application/octet-stream" }

        val bytes =
          if (isBase64) {
            Base64.decode(payload, Base64.DEFAULT)
          } else {
            Uri.decode(payload).toByteArray(Charsets.UTF_8)
          }
        if (bytes.size.toLong() > MAX_EXPORT_FILE_BYTES) {
          return@withContext ExportSaveResult.TooLarge
        }

        val fileName = sanitizeExportFileName(preferredFileName, mimeType)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
          val resolver = context.contentResolver
          val values =
            ContentValues().apply {
              put(MediaStore.Downloads.DISPLAY_NAME, fileName)
              put(MediaStore.Downloads.MIME_TYPE, mimeType)
              put(MediaStore.Downloads.IS_PENDING, 1)
            }
          val itemUri =
            resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
              ?: return@withContext ExportSaveResult.Failed
          try {
            resolver.openOutputStream(itemUri)?.use { it.write(bytes) }
              ?: return@withContext ExportSaveResult.Failed
            values.clear()
            values.put(MediaStore.Downloads.IS_PENDING, 0)
            resolver.update(itemUri, values, null, null)
            ExportSaveResult.Saved(fileName = fileName, mimeType = mimeType, contentUri = itemUri)
          } catch (_: Exception) {
            runCatching { resolver.delete(itemUri, null, null) }
            ExportSaveResult.Failed
          }
        } else {
          @Suppress("DEPRECATION")
          val downloadsDir =
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
          downloadsDir.mkdirs()
          val base = downloadsDir.canonicalFile
          val outFile = File(base, fileName).canonicalFile
          if (!outFile.path.startsWith(base.path + File.separator)) {
            return@withContext ExportSaveResult.Failed
          }
          FileOutputStream(outFile).use { it.write(bytes) }
          ExportSaveResult.Saved(fileName = fileName, mimeType = mimeType, contentUri = null)
        }
      } catch (_: OutOfMemoryError) {
        ExportSaveResult.TooLarge
      } catch (_: Exception) {
        ExportSaveResult.Failed
      }
    }

  fun isDeviceLocationEnabled(context: Context): Boolean {
    val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return false
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
      runCatching { lm.isLocationEnabled }.getOrDefault(false)
    } else {
      @Suppress("DEPRECATION")
      runCatching {
        lm.isProviderEnabled(LocationManager.GPS_PROVIDER) ||
          lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
      }.getOrDefault(false)
    }
  }

  fun openAppPermissionSettings(context: Context): Boolean {
    val intent =
      Intent(
        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
        Uri.parse("package:${context.packageName}"),
      ).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
    return try {
      context.startActivity(intent)
      true
    } catch (_: Exception) {
      false
    }
  }

  fun openLocationSettings(context: Context): Boolean {
    val intent =
      Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
      }
    return try {
      context.startActivity(intent)
      true
    } catch (_: ActivityNotFoundException) {
      false
    } catch (_: Exception) {
      false
    }
  }
}

object ExportNotificationHelper {
  private const val CHANNEL_ID = "madhapps_export_ready"

  fun ensureChannel(context: Context) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
    val nm = context.getSystemService(NotificationManager::class.java) ?: return
    val channel =
      NotificationChannel(
        CHANNEL_ID,
        context.getString(R.string.export_notif_channel_name),
        NotificationManager.IMPORTANCE_DEFAULT,
      ).apply {
        description = context.getString(R.string.export_notif_channel_desc)
      }
    nm.createNotificationChannel(channel)
  }

  fun showExportSaved(context: Context, result: ExportSaveResult.Saved) {
    if (
      Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
        PackageManager.PERMISSION_GRANTED
    ) {
      return
    }
    ensureChannel(context)
    val contentIntent =
      if (result.contentUri != null) {
        val viewIntent =
          Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(result.contentUri, result.mimeType)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
          }
        PendingIntent.getActivity(
          context,
          result.fileName.hashCode(),
          viewIntent,
          PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
      } else {
        null
      }

    val notification =
      NotificationCompat.Builder(context, CHANNEL_ID)
        .setSmallIcon(R.mipmap.ic_launcher)
        .setContentTitle(context.getString(R.string.export_notif_title))
        .setContentText(context.getString(R.string.export_notif_body, result.fileName))
        .setAutoCancel(true)
        .setPriority(NotificationCompat.PRIORITY_DEFAULT)
        .apply {
          if (contentIntent != null) setContentIntent(contentIntent)
        }
        .build()

    runCatching {
      NotificationManagerCompat.from(context)
        .notify((System.currentTimeMillis() and 0x7FFF).toInt() + 2000, notification)
    }
  }
}
