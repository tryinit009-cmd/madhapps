package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.update.ApkDownloadManager
import com.example.vault.CredentialOrigin
import com.example.vault.LocalCredentialVault
import com.example.vault.VaultCipher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

  @Test
  fun `read string from context`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val appName = context.getString(R.string.app_name)
    assertEquals("MADHAPPS", appName)
  }

  @Test
  fun `cleanupInstalledUpdateApkIfNeeded records completion version only on actual update`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val manager = ApkDownloadManager(context)
    manager.clearJustUpdatedVersion()

    // Fresh launch without pending update should NOT trigger completion pop-up
    assertFalse(manager.cleanupInstalledUpdateApkIfNeeded("1.0.0", forceCleanup = false))
    assertNull(manager.getJustUpdatedVersion())

    // Package replaced broadcast (forceCleanup = true) SHOULD record completion version
    assertTrue(manager.cleanupInstalledUpdateApkIfNeeded("1.0.5", forceCleanup = true))
    assertEquals("v1.0.5", manager.getJustUpdatedVersion())

    // Dismissing completion pop-up clears the flag so it does not appear again
    manager.clearJustUpdatedVersion()
    assertNull(manager.getJustUpdatedVersion())
  }

  @Test
  fun `credentialVault scopes credentials strictly to https origins and handles updates`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val reverseCipher =
      object : VaultCipher {
        override fun encrypt(plainText: String): String = "enc:${plainText.reversed()}"
        override fun decrypt(cipherText: String): String? =
          if (cipherText.startsWith("enc:")) cipherText.removePrefix("enc:").reversed() else null
      }
    val vault = LocalCredentialVault(context, cipher = reverseCipher)

    assertEquals(
      "https://madhapps.ai.studio",
      CredentialOrigin.normalizeHttpsOrigin("https://MADHAPPS.AI.STUDIO:443/login?next=/home"),
    )
    assertNull(CredentialOrigin.normalizeHttpsOrigin("http://madhapps.ai.studio/login"))
    assertNull(CredentialOrigin.normalizeHttpsOrigin("https://user@madhapps.ai.studio/login"))
    assertTrue(
      CredentialOrigin.matchesOrigin(
        "https://madhapps.ai.studio",
        "https://madhapps.ai.studio/app/hr",
      )
    )
    assertFalse(
      CredentialOrigin.matchesOrigin(
        "https://madhapps.ai.studio",
        "https://evil.madhapps.ai.studio/login",
      )
    )

    val firstPrompt =
      vault.buildSavePromptIfNeeded("https://madhapps.ai.studio/login", "admin", "secret123")
    assertNotNull(firstPrompt)
    assertNull(firstPrompt?.existingCredentialId)

    val afterSave =
      vault.saveOrUpdate(
        originRaw = "https://madhapps.ai.studio/login",
        label = "Portal Utama",
        username = "admin",
        password = "secret123",
      )
    assertEquals(1, afterSave.size)
    assertEquals(1, vault.findForUrl("https://madhapps.ai.studio/dashboard").size)
    assertEquals(0, vault.findForUrl("https://other.ai.studio/login").size)

    // Exact same credential should NOT prompt again
    assertNull(vault.buildSavePromptIfNeeded("https://madhapps.ai.studio", "admin", "secret123"))

    // Changed password for same origin+username should prompt update with existing ID
    val updatePrompt =
      vault.buildSavePromptIfNeeded("https://madhapps.ai.studio", "admin", "newSecret456")
    assertNotNull(updatePrompt)
    assertEquals(afterSave.first().id, updatePrompt?.existingCredentialId)
    assertEquals("Portal Utama", updatePrompt?.existingLabel)

    val afterDelete = vault.deleteById(afterSave.first().id)
    assertTrue(afterDelete.isEmpty())
  }

  @Test
  fun `updateVersionParser strips github release notes from parsed update info`() {
    val parsed =
      com.example.update.UpdateVersionParser.parseLatestReleaseJson(
        """
        {
          "tag_name": "v1.0.2",
          "name": "v1.0.2",
          "body": "**Full Changelog**: https://github.com/tryinit009-cmd/madhapps/compare/v1.0.1...v1.0.2",
          "html_url": "https://github.com/tryinit009-cmd/madhapps/releases/tag/v1.0.2",
          "assets": [
            {
              "name": "MADHAPPS-v1.0.2.apk",
              "browser_download_url": "https://github.com/tryinit009-cmd/madhapps/releases/download/v1.0.2/MADHAPPS-v1.0.2.apk",
              "size": 123456
            }
          ]
        }
        """.trimIndent()
      )
    assertNotNull(parsed)
    assertEquals("", parsed?.notes)
  }

  @Test
  fun `sitePermissionStore scopes remembered decisions strictly to https origins`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val store = com.example.webview.SitePermissionStore(context)
    store.clearAll()

    assertFalse(
      store.rememberDecision(
        "http://insecure.example.com",
        com.example.webview.SitePermissionType.CAMERA,
        true,
      )
    )
    assertEquals(0, store.countSavedDecisions())

    assertTrue(
      store.rememberDecision(
        "https://app.example.com/scanner",
        com.example.webview.SitePermissionType.CAMERA,
        true,
      )
    )
    assertTrue(
      store.rememberDecision(
        "https://app.example.com/map",
        com.example.webview.SitePermissionType.LOCATION,
        false,
      )
    )
    assertEquals(
      true,
      store.getDecision("https://APP.EXAMPLE.COM/other", com.example.webview.SitePermissionType.CAMERA),
    )
    assertEquals(
      false,
      store.getDecision("https://app.example.com", com.example.webview.SitePermissionType.LOCATION),
    )
    assertNull(
      store.getDecision("https://evil.app.example.com", com.example.webview.SitePermissionType.CAMERA)
    )
    assertEquals(2, store.countSavedDecisions())

    store.clearAll()
    assertEquals(0, store.countSavedDecisions())
  }
}
