package com.example

/**
 * Konfigurasi utama aplikasi WebView.
 * Ubah [HOME_URL] ke alamat HTTPS landing page web app Anda.
 * Warna utama diatur di ui/theme/Color.kt ([BrandPrimary]).
 */
object AppConfig {
  const val HOME_URL: String = "https://madhapps.ai.studio"
  const val BACK_EXIT_WINDOW_MS: Long = 2_000L
  const val SPLASH_MIN_DURATION_MS: Long = 900L
  const val SPLASH_MAX_DURATION_MS: Long = 2_600L
}
