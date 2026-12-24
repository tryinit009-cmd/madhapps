package com.example

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.example.ui.WebAppScreen
import com.example.ui.theme.MadhappsTheme
import com.example.update.ApkDownloadManager
import com.example.update.UpdateNotificationHelper

class MadhappsActivity : ComponentActivity() {
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()
    UpdateNotificationHelper.ensureChannels(this)
    ApkDownloadManager(this).cleanupInstalledUpdateApkIfNeeded(BuildConfig.VERSION_NAME)
    handleUpdateNotificationIntent(intent)
    setContent {
      MadhappsTheme {
        WebAppScreen()
      }
    }
  }

  override fun onNewIntent(intent: Intent) {
    super.onNewIntent(intent)
    setIntent(intent)
    handleUpdateNotificationIntent(intent)
  }

  private fun handleUpdateNotificationIntent(intent: Intent?) {
    if (intent == null) return
    val downloadId =
      intent.getLongExtra(UpdateNotificationHelper.EXTRA_INSTALL_DOWNLOAD_ID, -1L)
    if (downloadId > 0L) {
      val fallbackUrl =
        intent.getStringExtra(UpdateNotificationHelper.EXTRA_FALLBACK_RELEASE_URL).orEmpty()
      intent.removeExtra(UpdateNotificationHelper.EXTRA_INSTALL_DOWNLOAD_ID)
      intent.removeExtra(UpdateNotificationHelper.EXTRA_FALLBACK_RELEASE_URL)
      ApkDownloadManager(this).openInstallerOrFallback(downloadId, fallbackUrl)
    }
  }
}
