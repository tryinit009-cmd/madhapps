package com.example.vault

import android.content.Context
import android.net.Uri
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import org.json.JSONArray
import org.json.JSONObject

data class SavedCredential(
  val id: String = UUID.randomUUID().toString(),
  val origin: String,
  val label: String,
  val username: String,
  val password: String,
  val updatedAtMs: Long = System.currentTimeMillis(),
) {
  val host: String
    get() = CredentialOrigin.extractHost(origin) ?: origin

  val displayLabel: String
    get() = label.trim().ifEmpty { host }
}

data class PendingCredentialPrompt(
  val origin: String,
  val username: String,
  val password: String,
  val existingCredentialId: String? = null,
  val existingLabel: String = "",
)

/**
 * Normalisasi & pencocokan origin HTTPS agar kredensial dari satu aplikasi tidak pernah
 * ditawarkan atau diisi ke domain lain maupun koneksi HTTP tidak terenkripsi.
 */
object CredentialOrigin {
  fun normalizeHttpsOrigin(rawUrl: String?): String? {
    if (rawUrl.isNullOrBlank()) return null
    val uri = runCatching { Uri.parse(rawUrl.trim()) }.getOrNull() ?: return null
    if (!uri.scheme.equals("https", ignoreCase = true)) return null
    val host = uri.host?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: return null
    if (!uri.userInfo.isNullOrEmpty()) return null
    val port = uri.port
    return if (port == -1 || port == 443) {
      "https://$host"
    } else {
      "https://$host:$port"
    }
  }

  fun extractHost(origin: String?): String? {
    val normalized = normalizeHttpsOrigin(origin) ?: return null
    return runCatching { Uri.parse(normalized).host?.lowercase() }.getOrNull()
  }

  fun matchesOrigin(savedOrigin: String, currentUrl: String?): Boolean {
    val a = normalizeHttpsOrigin(savedOrigin) ?: return false
    val b = normalizeHttpsOrigin(currentUrl) ?: return false
    return a == b
  }
}

interface VaultCipher {
  fun encrypt(plainText: String): String
  fun decrypt(cipherText: String): String?
}

/**
 * Enkripsi lokal AES-256-GCM menggunakan Android Keystore (kunci terikat perangkat,
 * tidak pernah diekspor atau disimpan dalam teks biasa).
 */
class AndroidKeystoreCipher(
  private val keyAlias: String = DEFAULT_KEY_ALIAS,
) : VaultCipher {

  private fun getOrCreateKey(): SecretKey {
    val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
    val existing = keyStore.getKey(keyAlias, null) as? SecretKey
    if (existing != null) return existing

    val generator =
      KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
    val spec =
      KeyGenParameterSpec.Builder(
          keyAlias,
          KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
        .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
        .setKeySize(256)
        .setRandomizedEncryptionRequired(true)
        .build()
    generator.init(spec)
    return generator.generateKey()
  }

  override fun encrypt(plainText: String): String {
    val cipher = Cipher.getInstance(TRANSFORMATION)
    cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
    val iv = cipher.iv
    val encrypted = cipher.doFinal(plainText.toByteArray(StandardCharsets.UTF_8))
    val ivB64 = Base64.encodeToString(iv, Base64.NO_WRAP)
    val dataB64 = Base64.encodeToString(encrypted, Base64.NO_WRAP)
    return "$ivB64:$dataB64"
  }

  override fun decrypt(cipherText: String): String? {
    return try {
      val sep = cipherText.indexOf(':')
      if (sep <= 0) return null
      val iv = Base64.decode(cipherText.substring(0, sep), Base64.NO_WRAP)
      val encrypted = Base64.decode(cipherText.substring(sep + 1), Base64.NO_WRAP)
      val cipher = Cipher.getInstance(TRANSFORMATION)
      cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
      val plain = cipher.doFinal(encrypted)
      String(plain, StandardCharsets.UTF_8)
    } catch (_: Exception) {
      null
    }
  }

  companion object {
    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val DEFAULT_KEY_ALIAS = "madhapps_credential_vault_key"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val GCM_TAG_BITS = 128
  }
}

/**
 * Penyimpanan lokal terenkripsi untuk username & password per domain HTTPS.
 */
class LocalCredentialVault(
  context: Context,
  private val cipher: VaultCipher = AndroidKeystoreCipher(),
) {
  private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

  fun getAll(): List<SavedCredential> {
    val encrypted = prefs.getString(KEY_PAYLOAD, null)?.takeIf { it.isNotBlank() } ?: return emptyList()
    val rawJson = cipher.decrypt(encrypted) ?: return emptyList()
    return parseJson(rawJson)
  }

  fun findForUrl(url: String?): List<SavedCredential> {
    val origin = CredentialOrigin.normalizeHttpsOrigin(url) ?: return emptyList()
    return getAll()
      .filter { it.origin == origin }
      .sortedByDescending { it.updatedAtMs }
  }

  /**
   * Mengembalikan null jika kombinasi origin + username + password sudah persis tersimpan.
   * Jika origin + username sudah ada dengan password berbeda, sertakan existingCredentialId
   * agar dialog menawarkan "Perbarui Password?".
   */
  fun buildSavePromptIfNeeded(
    rawUrl: String?,
    rawUsername: String,
    rawPassword: String,
  ): PendingCredentialPrompt? {
    val origin = CredentialOrigin.normalizeHttpsOrigin(rawUrl) ?: return null
    val username = rawUsername.trim().take(MAX_USERNAME_LENGTH)
    val password = rawPassword.take(MAX_PASSWORD_LENGTH)
    if (password.isEmpty()) return null

    val existing =
      getAll().firstOrNull {
        it.origin == origin && it.username.equals(username, ignoreCase = false)
      }
    if (existing != null && existing.password == password) {
      return null
    }
    return PendingCredentialPrompt(
      origin = origin,
      username = username,
      password = password,
      existingCredentialId = existing?.id,
      existingLabel = existing?.label.orEmpty(),
    )
  }

  fun saveOrUpdate(
    originRaw: String,
    label: String,
    username: String,
    password: String,
    existingId: String? = null,
  ): List<SavedCredential> {
    val origin = CredentialOrigin.normalizeHttpsOrigin(originRaw) ?: return getAll()
    val cleanUser = username.trim().take(MAX_USERNAME_LENGTH)
    val cleanPass = password.take(MAX_PASSWORD_LENGTH)
    val cleanLabel = label.trim().take(MAX_LABEL_LENGTH)
    if (cleanPass.isEmpty()) return getAll()

    val current = getAll().toMutableList()
    val targetIdx =
      when {
        !existingId.isNullOrBlank() -> current.indexOfFirst { it.id == existingId }
        else ->
          current.indexOfFirst {
            it.origin == origin && it.username.equals(cleanUser, ignoreCase = false)
          }
      }

    val entry =
      SavedCredential(
        id = if (targetIdx >= 0) current[targetIdx].id else UUID.randomUUID().toString(),
        origin = origin,
        label = cleanLabel,
        username = cleanUser,
        password = cleanPass,
        updatedAtMs = System.currentTimeMillis(),
      )

    if (targetIdx >= 0) {
      current[targetIdx] = entry
    } else {
      current.add(0, entry)
    }
    persist(current)
    return current.sortedByDescending { it.updatedAtMs }
  }

  fun deleteById(id: String): List<SavedCredential> {
    val updated = getAll().filterNot { it.id == id }
    persist(updated)
    return updated.sortedByDescending { it.updatedAtMs }
  }

  private fun persist(items: List<SavedCredential>) {
    val arr = JSONArray()
    for (item in items) {
      val obj =
        JSONObject().apply {
          put("id", item.id)
          put("origin", item.origin)
          put("label", item.label)
          put("username", item.username)
          put("password", item.password)
          put("updatedAtMs", item.updatedAtMs)
        }
      arr.put(obj)
    }
    val encrypted = runCatching { cipher.encrypt(arr.toString()) }.getOrNull() ?: return
    prefs.edit().putString(KEY_PAYLOAD, encrypted).apply()
  }

  private fun parseJson(rawJson: String): List<SavedCredential> {
    return try {
      val arr = JSONArray(rawJson)
      buildList {
        for (i in 0 until arr.length()) {
          val obj = arr.optJSONObject(i) ?: continue
          val origin = CredentialOrigin.normalizeHttpsOrigin(obj.optString("origin")) ?: continue
          val password = obj.optString("password")
          if (password.isEmpty()) continue
          val id = obj.optString("id").ifBlank { UUID.randomUUID().toString() }
          add(
            SavedCredential(
              id = id,
              origin = origin,
              label = obj.optString("label"),
              username = obj.optString("username"),
              password = password,
              updatedAtMs = obj.optLong("updatedAtMs", 0L),
            )
          )
        }
      }.sortedByDescending { it.updatedAtMs }
    } catch (_: Exception) {
      emptyList()
    }
  }

  companion object {
    const val PREFS_NAME = "madhapps_credentials_vault"
    private const val KEY_PAYLOAD = "encrypted_credentials_v1"
    const val MAX_USERNAME_LENGTH = 256
    const val MAX_PASSWORD_LENGTH = 1024
    const val MAX_LABEL_LENGTH = 80
  }
}
