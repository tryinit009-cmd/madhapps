package com.example.webview

import android.content.Context
import com.example.vault.CredentialOrigin

enum class SitePermissionType(val keyPrefix: String) {
  CAMERA("cam"),
  LOCATION("loc"),
}

/**
 * Menyimpan izin kamera & lokasi per origin HTTPS di SharedPreferences lokal aplikasi,
 * sehingga aplikasi web turunan dari landing page MADHAPPS hanya mendapat akses setelah
 * persetujuan eksplisit pengguna dan dapat dicabut kapan saja.
 */
class SitePermissionStore(context: Context) {
  private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

  private fun storageKey(origin: String, type: SitePermissionType): String? {
    val normalized = CredentialOrigin.normalizeHttpsOrigin(origin) ?: return null
    return "${type.keyPrefix}|$normalized"
  }

  fun getDecision(origin: String?, type: SitePermissionType): Boolean? {
    if (origin.isNullOrBlank()) return null
    val key = storageKey(origin, type) ?: return null
    return if (prefs.contains(key)) prefs.getBoolean(key, false) else null
  }

  fun rememberDecision(origin: String, type: SitePermissionType, allowed: Boolean): Boolean {
    val key = storageKey(origin, type) ?: return false
    prefs.edit().putBoolean(key, allowed).apply()
    return true
  }

  fun countSavedDecisions(): Int = prefs.all.size

  fun clearAll() {
    prefs.edit().clear().apply()
  }

  companion object {
    private const val PREFS_NAME = "madhapps_site_permissions"
  }
}
