package com.example.update

import android.app.DownloadManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Menerima sinyal selesai unduhan dari DownloadManager bahkan ketika aplikasi ditutup atau berada
 * di latar belakang, lalu menampilkan notifikasi "Siap Dipasang" dengan tombol 1x ketuk.
 */
class UpdateDownloadReceiver : BroadcastReceiver() {
  override fun onReceive(context: Context?, intent: Intent?) {
    if (context == null || intent?.action != DownloadManager.ACTION_DOWNLOAD_COMPLETE) return
    val completedId = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1L)
    if (completedId <= 0L) return

    val manager = ApkDownloadManager(context.applicationContext)
    val pending = manager.getSavedPendingUpdate() ?: return
    if (pending.downloadId != completedId) return

    when (manager.queryDownloadStatus(completedId)) {
      is UpdateDownloadStatus.Ready -> {
        UpdateNotificationHelper.showReadyToInstall(
          context = context.applicationContext,
          tagName = pending.tagName,
          releaseNotes = pending.notes,
          downloadId = completedId,
          fallbackReleaseUrl = pending.htmlUrl,
        )
      }
      is UpdateDownloadStatus.Failed -> {
        UpdateNotificationHelper.showFailed(
          context = context.applicationContext,
          tagName = pending.tagName,
          fallbackReleaseUrl = pending.htmlUrl,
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
