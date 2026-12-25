package com.example.update

import android.app.DownloadManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Menjaga kompatibilitas jika ada unduhan lama dari DownloadManager yang baru selesai.
 */
class UpdateDownloadReceiver : BroadcastReceiver() {
  override fun onReceive(context: Context?, intent: Intent?) {
    if (context == null || intent?.action != DownloadManager.ACTION_DOWNLOAD_COMPLETE) return
    val completedId = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1L)
    if (completedId <= 0L) return

    val manager = ApkDownloadManager(context.applicationContext)
    val pending = manager.getSavedPendingUpdate() ?: return
    if (pending.downloadId != completedId) return

    when (val status = manager.queryDownloadStatus(completedId)) {
      is UpdateDownloadStatus.Ready -> {
        UpdateNotificationHelper.showReadyToInstall(
          context = context.applicationContext,
          tagName = pending.tagName,
          fileName = status.fileName,
        )
      }
      is UpdateDownloadStatus.Failed -> {
        UpdateNotificationHelper.showFailed(
          context = context.applicationContext,
          tagName = pending.tagName,
        )
      }
      else -> Unit
    }
  }
}

/**
 * Dipanggil sistem Android tepat setelah aplikasi selesai diperbarui ke versi baru, untuk
 * menghapus file APK bekas update agar tidak menumpuk di penyimpanan perangkat.
 */
class UpdateInstalledReceiver : BroadcastReceiver() {
  override fun onReceive(context: Context?, intent: Intent?) {
    if (context == null || intent?.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
    val appContext = context.applicationContext
    ApkDownloadManager(appContext)
      .cleanupInstalledUpdateApkIfNeeded(
        currentVersion = com.example.BuildConfig.VERSION_NAME,
        forceCleanup = true,
      )
  }
}
