package com.example.update

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.AppConfig
import com.example.MadhappsActivity
import com.example.R

/**
 * Mengelola notifikasi pembaruan aplikasi yang bersih (tanpa teks rilis/browser eksternal).
 */
object UpdateNotificationHelper {
  private const val CHANNEL_PROGRESS_ID = "madhapps_update_progress"
  private const val CHANNEL_READY_ID = "madhapps_update_ready"
  private const val NOTIFICATION_ID_UPDATE = 4201

  const val EXTRA_LAUNCH_DIRECT_INSTALL = "com.example.madhapps.EXTRA_LAUNCH_DIRECT_INSTALL"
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

    val notification =
      NotificationCompat.Builder(context, CHANNEL_PROGRESS_ID)
        .setSmallIcon(android.R.drawable.stat_sys_download)
        .setContentTitle("Memperbarui ${AppConfig.APP_NAME} $tagName")
        .setContentText(sizeSummary)
        .setProgress(100, progressPercent.coerceIn(0, 100), !hasKnownTotal)
        .setOngoing(true)
        .setOnlyAlertOnce(true)
        .setPriority(NotificationCompat.PRIORITY_LOW)
        .setCategory(NotificationCompat.CATEGORY_PROGRESS)
        .setContentIntent(openAppPendingIntent)
        .build()

    notifySafely(context, notification)
  }

  fun showReadyToInstall(
    context: Context,
    tagName: String,
    fileName: String,
  ) {
    if (!canPostNotifications(context)) return
    ensureChannels(context)

    val installIntent =
      Intent(context, MadhappsActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        putExtra(EXTRA_LAUNCH_DIRECT_INSTALL, true)
      }
    val installPendingIntent =
      PendingIntent.getActivity(
        context,
        102,
        installIntent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
      )

    val notification =
      NotificationCompat.Builder(context, CHANNEL_READY_ID)
        .setSmallIcon(android.R.drawable.stat_sys_download_done)
        .setContentTitle("${AppConfig.APP_NAME} $tagName siap dipasang")
        .setContentText("Ketuk untuk langsung memasang pembaruan ($fileName)")
        .setSubText("Selesai 100%")
        .setProgress(0, 0, false)
        .setOngoing(false)
        .setAutoCancel(true)
        .setPriority(NotificationCompat.PRIORITY_DEFAULT)
        .setCategory(NotificationCompat.CATEGORY_STATUS)
        .setContentIntent(installPendingIntent)
        .addAction(0, context.getString(R.string.update_action_install), installPendingIntent)
        .build()

    notifySafely(context, notification)
  }

  fun showFailed(
    context: Context,
    tagName: String,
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
        103,
        openAppIntent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
      )

    val notification =
      NotificationCompat.Builder(context, CHANNEL_READY_ID)
        .setSmallIcon(android.R.drawable.stat_notify_error)
        .setContentTitle("Gagal mengunduh ${AppConfig.APP_NAME} $tagName")
        .setContentText("Buka aplikasi untuk mencoba mengunduh ulang")
        .setAutoCancel(true)
        .setPriority(NotificationCompat.PRIORITY_DEFAULT)
        .setContentIntent(openAppPendingIntent)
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
