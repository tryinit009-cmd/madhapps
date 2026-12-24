package com.example.update

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.AppConfig
import com.example.MadhappsActivity
import com.example.R

/**
 * Mengelola notifikasi pembaruan aplikasi yang informatif dan jelas:
 * - Saluran progres (IMPORTANCE_LOW): menampilkan bar progres, persentase, dan ukuran MB tanpa suara.
 * - Saluran siap pasang (IMPORTANCE_DEFAULT): menampilkan ringkasan catatan rilis dan tombol langsung
 *   "Pasang Sekarang" agar pengguna cukup 1x ketuk untuk memasang pembaruan.
 */
object UpdateNotificationHelper {
  private const val CHANNEL_PROGRESS_ID = "madhapps_update_progress"
  private const val CHANNEL_READY_ID = "madhapps_update_ready"
  private const val NOTIFICATION_ID_UPDATE = 4201

  const val EXTRA_INSTALL_DOWNLOAD_ID = "com.example.madhapps.EXTRA_INSTALL_DOWNLOAD_ID"
  const val EXTRA_FALLBACK_RELEASE_URL = "com.example.madhapps.EXTRA_FALLBACK_RELEASE_URL"
  const val EXTRA_OPEN_UPDATE_DIALOG = "com.example.madhapps.EXTRA_OPEN_UPDATE_DIALOG"

  fun ensureChannels(context: Context) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
    val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    val progressChannel =
      NotificationChannel(
        CHANNEL_PROGRESS_ID,
        context.getString(R.string.update_notif_channel_progress),
        NotificationManager.IMPORTANCE_LOW,
      ).apply {
        description = context.getString(R.string.update_notif_channel_progress_desc)
        setShowBadge(false)
        enableVibration(false)
        setSound(null, null)
      }

    val readyChannel =
      NotificationChannel(
        CHANNEL_READY_ID,
        context.getString(R.string.update_notif_channel_ready),
        NotificationManager.IMPORTANCE_DEFAULT,
      ).apply {
        description = context.getString(R.string.update_notif_channel_ready_desc)
        setShowBadge(true)
      }

    manager.createNotificationChannel(progressChannel)
    manager.createNotificationChannel(readyChannel)
  }

  private fun canPostNotifications(context: Context): Boolean {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      val granted =
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
          PackageManager.PERMISSION_GRANTED
      if (!granted) return false
    }
    return NotificationManagerCompat.from(context).areNotificationsEnabled()
  }

  fun showDownloading(
    context: Context,
    tagName: String,
    progressPercent: Int,
    downloadedBytes: Long,
    totalBytes: Long,
  ) {
    if (!canPostNotifications(context)) return
    ensureChannels(context)

    val openAppIntent =
      Intent(context, MadhappsActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        putExtra(EXTRA_OPEN_UPDATE_DIALOG, true)
      }
    val openAppPendingIntent =
      PendingIntent.getActivity(
        context,
        101,
        openAppIntent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
      )

    val hasKnownTotal = totalBytes > 0L
    val sizeSummary =
      if (hasKnownTotal) {
        "${ApkDownloadManager.formatBytes(downloadedBytes)} / ${ApkDownloadManager.formatBytes(totalBytes)} • $progressPercent%"
      } else {
        "Menyiapkan unduhan • ${ApkDownloadManager.formatBytes(downloadedBytes)}"
      }

    val detailText = "$sizeSummary\nBerjalan di latar belakang • Anda tetap bisa memakai aplikasi"

    val notification =
      NotificationCompat.Builder(context, CHANNEL_PROGRESS_ID)
        .setSmallIcon(android.R.drawable.stat_sys_download)
        .setContentTitle("Memperbarui ${AppConfig.APP_NAME} $tagName")
        .setContentText(sizeSummary)
        .setSubText("Latar belakang")
        .setStyle(NotificationCompat.BigTextStyle().bigText(detailText))
        .setProgress(100, progressPercent.coerceIn(0, 100), !hasKnownTotal)
        .setOngoing(true)
        .setOnlyAlertOnce(true)
        .setPriority(NotificationCompat.PRIORITY_LOW)
        .setCategory(NotificationCompat.CATEGORY_PROGRESS)
        .setContentIntent(openAppPendingIntent)
        .addAction(0, "Lihat Progres", openAppPendingIntent)
        .build()

    notifySafely(context, notification)
  }

  fun showReadyToInstall(
    context: Context,
    tagName: String,
    releaseNotes: String,
    downloadId: Long,
    fallbackReleaseUrl: String,
  ) {
    if (!canPostNotifications(context)) return
    ensureChannels(context)

    val installIntent =
      Intent(context, MadhappsActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        putExtra(EXTRA_INSTALL_DOWNLOAD_ID, downloadId)
        putExtra(EXTRA_FALLBACK_RELEASE_URL, fallbackReleaseUrl)
      }
    val installPendingIntent =
      PendingIntent.getActivity(
        context,
        102,
        installIntent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
      )

    val notesPreview =
      releaseNotes.trim().takeIf { it.isNotEmpty() }?.let {
        if (it.length > 140) it.take(137) + "…" else it
      }
    val bodyText =
      if (notesPreview != null) {
        "Ketuk untuk langsung memasang ${AppConfig.APP_NAME} $tagName.\n\nCatatan: $notesPreview"
      } else {
        "Unduhan selesai. Ketuk untuk langsung memasang ${AppConfig.APP_NAME} $tagName."
      }

    val notification =
      NotificationCompat.Builder(context, CHANNEL_READY_ID)
        .setSmallIcon(android.R.drawable.stat_sys_download_done)
        .setContentTitle("${AppConfig.APP_NAME} $tagName siap dipasang")
        .setContentText("Ketuk untuk langsung memasang pembaruan")
        .setSubText("Selesai 100%")
        .setStyle(NotificationCompat.BigTextStyle().bigText(bodyText))
        .setProgress(0, 0, false)
        .setOngoing(false)
        .setAutoCancel(true)
        .setPriority(NotificationCompat.PRIORITY_DEFAULT)
        .setCategory(NotificationCompat.CATEGORY_STATUS)
        .setContentIntent(installPendingIntent)
        .addAction(0, context.getString(R.string.update_install), installPendingIntent)
        .build()

    notifySafely(context, notification)
  }

  fun showFailed(
    context: Context,
    tagName: String,
    fallbackReleaseUrl: String,
  ) {
    if (!canPostNotifications(context)) return
    ensureChannels(context)

    val openReleaseIntent =
      Intent(Intent.ACTION_VIEW, Uri.parse(fallbackReleaseUrl)).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
      }
    val releasePendingIntent =
      PendingIntent.getActivity(
        context,
        103,
        openReleaseIntent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
      )

    val notification =
      NotificationCompat.Builder(context, CHANNEL_READY_ID)
        .setSmallIcon(android.R.drawable.stat_notify_error)
        .setContentTitle("Gagal mengunduh ${AppConfig.APP_NAME} $tagName")
        .setContentText("Ketuk untuk membuka halaman rilis di browser")
        .setSubText("Perlu perhatian")
        .setAutoCancel(true)
        .setPriority(NotificationCompat.PRIORITY_DEFAULT)
        .setContentIntent(releasePendingIntent)
        .addAction(0, context.getString(R.string.update_open_release), releasePendingIntent)
        .build()

    notifySafely(context, notification)
  }

  fun cancel(context: Context) {
    runCatching { NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID_UPDATE) }
  }

  private fun notifySafely(context: Context, notification: android.app.Notification) {
    try {
      NotificationManagerCompat.from(context).notify(NOTIFICATION_ID_UPDATE, notification)
    } catch (_: SecurityException) {
      // Izin notifikasi dicabut saat runtime
    }
  }
}
