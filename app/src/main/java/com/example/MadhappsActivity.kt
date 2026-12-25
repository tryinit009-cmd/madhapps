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
    val shouldInstall =
      intent.getBooleanExtra(UpdateNotificationHelper.EXTRA_LAUNCH_DIRECT_INSTALL, false)
    if (shouldInstall) {
      intent.removeExtra(UpdateNotificationHelper.EXTRA_LAUNCH_DIRECT_INSTALL)
      ApkDownloadManager(this).launchDirectInstaller()
    }
  }
}
