package com.example

import com.example.update.ApkAssetInfo
import com.example.update.UpdateVersionParser
import com.example.webview.BackAction
import com.example.webview.BackPressController
import com.example.webview.NavigationDecision
import com.example.webview.ThemeColorContrast
import com.example.webview.WebSecurityPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WebAppPolicyTest {

  @Test
  fun `classifyUrl allows only https links and about blank inside webview`() {
    assertEquals(
      NavigationDecision.ALLOW_IN_WEBVIEW,
      WebSecurityPolicy.classifyUrl("https://madhapps.ai.studio"),
    )
    assertEquals(
      NavigationDecision.ALLOW_IN_WEBVIEW,
      WebSecurityPolicy.classifyUrl("https://other-domain.org/docs?q=test 1"),
    )
    assertEquals(
      NavigationDecision.ALLOW_IN_WEBVIEW,
      WebSecurityPolicy.classifyUrl("about:blank"),
    )
  }

  @Test
  fun `classifyUrl routes tel mailto and whatsapp externally`() {
    assertEquals(
      NavigationDecision.OPEN_EXTERNAL_APP,
      WebSecurityPolicy.classifyUrl("tel:+6281234567890"),
    )
    assertEquals(
      NavigationDecision.OPEN_EXTERNAL_APP,
      WebSecurityPolicy.classifyUrl("mailto:halo@example.com"),
    )
    assertEquals(
      NavigationDecision.OPEN_EXTERNAL_APP,
      WebSecurityPolicy.classifyUrl("whatsapp://send?phone=6281234567890"),
    )
    assertEquals(
      NavigationDecision.OPEN_EXTERNAL_APP,
      WebSecurityPolicy.classifyUrl("https://wa.me/6281234567890"),
    )
    assertEquals(
      NavigationDecision.OPEN_EXTERNAL_APP,
      WebSecurityPolicy.classifyUrl("https://api.whatsapp.com/send?text=hi"),
    )
    assertEquals(
      NavigationDecision.OPEN_EXTERNAL_APP,
      WebSecurityPolicy.classifyUrl("https://chat.whatsapp.com/invitecode"),
    )
  }

  @Test
  fun `classifyUrl blocks non-https schemes`() {
    assertEquals(
      NavigationDecision.BLOCK_NON_HTTPS,
      WebSecurityPolicy.classifyUrl("http://example.com"),
    )
    assertEquals(
      NavigationDecision.BLOCK_NON_HTTPS,
      WebSecurityPolicy.classifyUrl("file:///etc/passwd"),
    )
    assertEquals(
      NavigationDecision.BLOCK_NON_HTTPS,
      WebSecurityPolicy.classifyUrl("javascript:alert(1)"),
    )
  }

  @Test
  fun `isHomeDomain grants permissions strictly to https home domain`() {
    val home = "https://madhapps.ai.studio"
    assertTrue(WebSecurityPolicy.isHomeDomain("https://madhapps.ai.studio", home))
    assertTrue(WebSecurityPolicy.isHomeDomain("https://MADHAPPS.AI.STUDIO/camera", home))
    assertTrue(WebSecurityPolicy.isHomeDomain("https://madhapps.ai.studio:443/loc", home))
    assertFalse(WebSecurityPolicy.isHomeDomain("http://madhapps.ai.studio", home))
    assertFalse(WebSecurityPolicy.isHomeDomain("https://evil.madhapps.ai.studio", home))
    assertFalse(WebSecurityPolicy.isHomeDomain("https://madhapps.ai.studio@evil.com", home))
    assertFalse(WebSecurityPolicy.isHomeDomain("https://other.com", home))
  }

  @Test
  fun `themeColorContrast parses css colors and chooses wcag contrasting foreground`() {
    val darkTeal = ThemeColorContrast.parseCssColor("#0E6E66")
    assertEquals(0xFF0E6E66.toInt(), darkTeal)
    assertEquals(0xFFFFFFFF.toInt(), ThemeColorContrast.bestForegroundArgb(darkTeal!!))

    val lightBg = ThemeColorContrast.parseCssColor("#f4f9f9")
    assertEquals(0xFFF4F9F9.toInt(), lightBg)
    assertEquals(0xFF101820.toInt(), ThemeColorContrast.bestForegroundArgb(lightBg!!))

    val shortHex = ThemeColorContrast.parseCssColor("#000")
    assertEquals(0xFF000000.toInt(), shortHex)

    val rgb = ThemeColorContrast.parseCssColor("rgb(255, 255, 255)")
    assertEquals(0xFFFFFFFF.toInt(), rgb)
    assertEquals(0xFF101820.toInt(), ThemeColorContrast.bestForegroundArgb(rgb!!))

    assertNull(ThemeColorContrast.parseCssColor("rgba(0, 0, 0, 0.2)"))
    assertNull(ThemeColorContrast.parseCssColor("not-a-color"))
  }

  @Test
  fun `updateVersionParser compares semantic versions and prioritizes signed https apk`() {
    assertTrue(UpdateVersionParser.compareSemver("v1.0.2", "1.0.1") > 0)
    assertTrue(UpdateVersionParser.compareSemver("v1.2", "1.1.9") > 0)
    assertEquals(0, UpdateVersionParser.compareSemver("v1.0.0", "1.0"))
    assertTrue(UpdateVersionParser.compareSemver("v0.9.9", "1.0.0") < 0)

    val selected =
      UpdateVersionParser.selectBestApkAsset(
        listOf(
          ApkAssetInfo("app-unsigned.apk", "https://github.com/u/r/releases/app-unsigned.apk", 100L),
          ApkAssetInfo("app-insecure.apk", "http://github.com/u/r/releases/app.apk", 100L),
          ApkAssetInfo("MADHAPPS-v1.0.2.apk", "https://github.com/u/r/releases/MADHAPPS-v1.0.2.apk", 200L),
        )
      )
    assertNotNull(selected)
    assertEquals("MADHAPPS-v1.0.2.apk", selected?.name)
    assertEquals(
      "MADHAPPS_v1.0.2.apk",
      com.example.update.ApkDownloadManager.sanitizeApkFileName("MADHAPPS v1.0.2", "v1.0.2"),
    )
  }

  @Test
  fun `backPressController navigates back while history exists then exits on double press`() {
    var nowMs = 1_000L
    val controller = BackPressController(exitWindowMs = 2_000L, clock = { nowMs })

    assertEquals(BackAction.GoBack, controller.onBackPressed(canGoBack = true))

    nowMs = 1_500L
    assertEquals(BackAction.GoBack, controller.onBackPressed(canGoBack = true))

    nowMs = 2_000L
    assertEquals(BackAction.ShowExitPrompt, controller.onBackPressed(canGoBack = false))

    nowMs = 3_200L
    assertEquals(BackAction.ExitApp, controller.onBackPressed(canGoBack = false))
  }

  @Test
  fun `formatBytes renders readable KB and MB sizes`() {
    assertEquals("0 MB", com.example.update.ApkDownloadManager.formatBytes(0L))
    assertEquals("64 KB", com.example.update.ApkDownloadManager.formatBytes(65_536L))
    assertEquals("12.5 MB", com.example.update.ApkDownloadManager.formatBytes(13_107_200L))
  }

  @Test
  fun `fileAndMediaHelper resolves import mime types safely`() {
    val csvXlsx =
      com.example.webview.FileAndMediaHelper.extractAcceptedMimeTypes(arrayOf(".csv,.xlsx"))
    assertEquals(
      listOf(
        "text/csv",
        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
      ),
      csvXlsx.toList(),
    )

    val withUnknown =
      com.example.webview.FileAndMediaHelper.extractAcceptedMimeTypes(
        arrayOf(".json", ".customext"),
        extensionResolver = { ext -> if (ext == "json") "application/json" else null },
      )
    assertEquals(listOf("*/*"), withUnknown.toList())

    val empty = com.example.webview.FileAndMediaHelper.extractAcceptedMimeTypes(emptyArray())
    assertEquals(listOf("*/*"), empty.toList())
  }

  @Test
  fun `fileAndMediaHelper chooses correct camera option`() {
    assertEquals(
      com.example.webview.CameraChooserMode.IMAGE_ONLY,
      com.example.webview.FileAndMediaHelper.shouldOfferCameraOption(arrayOf("image/*"), false),
    )
    assertEquals(
      com.example.webview.CameraChooserMode.VIDEO_ONLY,
      com.example.webview.FileAndMediaHelper.shouldOfferCameraOption(arrayOf("video/*"), false),
    )
    assertEquals(
      com.example.webview.CameraChooserMode.IMAGE_OR_VIDEO,
      com.example.webview.FileAndMediaHelper.shouldOfferCameraOption(
        arrayOf("image/*", "video/*"),
        false,
      ),
    )
    assertEquals(
      com.example.webview.CameraChooserMode.NONE,
      com.example.webview.FileAndMediaHelper.shouldOfferCameraOption(arrayOf(".pdf", ".csv"), false),
    )
    assertEquals(
      com.example.webview.CameraChooserMode.IMAGE_ONLY,
      com.example.webview.FileAndMediaHelper.shouldOfferCameraOption(arrayOf("*/*"), false),
    )
    assertEquals(
      com.example.webview.CameraChooserMode.IMAGE_OR_VIDEO,
      com.example.webview.FileAndMediaHelper.shouldOfferCameraOption(arrayOf("*/*"), true),
    )
  }

  @Test
  fun `sanitizeExportFileName strips path traversal and infers extension`() {
    assertEquals(
      "laporan.csv",
      com.example.webview.FileAndMediaHelper.sanitizeExportFileName(
        rawName = "../../etc/laporan.csv",
        mimeType = "text/csv",
        timestampMs = 100L,
      ),
    )
    assertEquals(
      "export_100.json",
      com.example.webview.FileAndMediaHelper.sanitizeExportFileName(
        rawName = "downloadfile.bin",
        mimeType = "application/json",
        timestampMs = 100L,
      ),
    )
    assertEquals(
      "data_export.xlsx",
      com.example.webview.FileAndMediaHelper.sanitizeExportFileName(
        rawName = "data_export",
        mimeType = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
        timestampMs = 100L,
      ),
    )
    assertEquals(
      "secret.pdf",
      com.example.webview.FileAndMediaHelper.sanitizeExportFileName(
        rawName = "...secret.pdf",
        mimeType = "application/pdf",
        timestampMs = 100L,
      ),
    )
  }
}
