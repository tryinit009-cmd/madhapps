package com.example.webview

import android.os.SystemClock
import com.example.AppConfig

sealed interface BackAction {
  data object GoBack : BackAction

  data object ShowExitPrompt : BackAction

  data object ExitApp : BackAction
}

/**
 * Mengatur perilaku tombol Back fisik/gestur:
 * - Selama WebView masih punya riwayat (canGoBack == true) -> selalu mundur 1 halaman.
 * - Jika tidak ada riwayat (canGoBack == false) -> tampilkan pesan "Tekan sekali lagi untuk keluar",
 *   lalu keluar jika ditekan lagi dalam rentang [exitWindowMs].
 */
class BackPressController(
  private val exitWindowMs: Long = AppConfig.BACK_EXIT_WINDOW_MS,
  private val clock: () -> Long = SystemClock::elapsedRealtime,
) {
  private var lastBackPressTimeMs: Long? = null

  fun onBackPressed(canGoBack: Boolean): BackAction {
    if (canGoBack) {
      lastBackPressTimeMs = null
      return BackAction.GoBack
    }

    val now = clock()
    val previous = lastBackPressTimeMs
    if (previous != null && (now - previous) in 0L..exitWindowMs) {
      return BackAction.ExitApp
    }

    lastBackPressTimeMs = now
    return BackAction.ShowExitPrompt
  }

  fun reset() {
    lastBackPressTimeMs = null
  }
}
