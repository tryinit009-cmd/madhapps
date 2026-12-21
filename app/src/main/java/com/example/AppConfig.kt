package com.example

/**
 * Konfigurasi utama aplikasi WebView MADHAPPS.
 * Ubah [HOME_URL] ke alamat HTTPS landing page web app Anda.
 * Warna tema diatur di ui/theme/Color.kt.
 */
object AppConfig {
  const val APP_NAME: String = "MADHAPPS"
  const val HOME_URL: String = "https://madhapps.ai.studio"
  const val GITHUB_OWNER: String = "tryinit009-cmd"
  const val GITHUB_REPO: String = "madhapps"
  const val BACK_EXIT_WINDOW_MS: Long = 2_000L
  const val SPLASH_MIN_DURATION_MS: Long = 900L
  const val SPLASH_MAX_DURATION_MS: Long = 2_600L
}
