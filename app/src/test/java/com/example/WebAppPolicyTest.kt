package com.example

import com.example.webview.BackAction
import com.example.webview.BackPressController
import com.example.webview.NavigationDecision
import com.example.webview.WebSecurityPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WebAppPolicyTest {

  @Test
  fun `classifyUrl allows http and https links in webview`() {
    assertEquals(
      NavigationDecision.ALLOW_IN_WEBVIEW,
      WebSecurityPolicy.classifyUrl("https://example.com/page"),
    )
    assertEquals(
      NavigationDecision.ALLOW_IN_WEBVIEW,
      WebSecurityPolicy.classifyUrl("http://example.com/page"),
    )
    assertEquals(
      NavigationDecision.ALLOW_IN_WEBVIEW,
      WebSecurityPolicy.classifyUrl("https://other-domain.org/docs?q=test 1"),
    )
  }

  @Test
  fun `classifyUrl routes tel mailto whatsapp and intent externally`() {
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
      WebSecurityPolicy.classifyUrl("intent://scan/#Intent;scheme=zxing;package=com.google.zxing.client.android;end"),
    )
    assertEquals(
      NavigationDecision.OPEN_EXTERNAL_APP,
      WebSecurityPolicy.classifyUrl("https://wa.me/6281234567890"),
    )
    assertEquals(
      NavigationDecision.OPEN_EXTERNAL_APP,
      WebSecurityPolicy.classifyUrl("https://api.whatsapp.com/send?text=hi"),
    )
  }

  @Test
  fun `classifyUrl blocks unsafe schemes`() {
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
    val home = "https://myapp.example.id/landing"
    assertTrue(WebSecurityPolicy.isHomeDomain("https://myapp.example.id", home))
    assertTrue(WebSecurityPolicy.isHomeDomain("https://MYAPP.EXAMPLE.ID/camera", home))
    assertTrue(WebSecurityPolicy.isHomeDomain("https://myapp.example.id:443/loc", home))
    assertFalse(WebSecurityPolicy.isHomeDomain("http://myapp.example.id", home))
    assertFalse(WebSecurityPolicy.isHomeDomain("https://evil.myapp.example.id", home))
    assertFalse(WebSecurityPolicy.isHomeDomain("https://myapp.example.id@evil.com", home))
    assertFalse(WebSecurityPolicy.isHomeDomain("https://other.com", home))
  }

  @Test
  fun `isSecureOrigin allows any https domain and blocks non-https`() {
    assertTrue(WebSecurityPolicy.isSecureOrigin("https://madhapps.ai.studio"))
    assertTrue(WebSecurityPolicy.isSecureOrigin("https://sub.googleusercontent.com/"))
    assertTrue(WebSecurityPolicy.isSecureOrigin("https://other-service.run.app:443"))
    assertFalse(WebSecurityPolicy.isSecureOrigin("http://madhapps.ai.studio"))
    assertFalse(WebSecurityPolicy.isSecureOrigin("file:///android_asset/index.html"))
    assertFalse(WebSecurityPolicy.isSecureOrigin(null))
    assertFalse(WebSecurityPolicy.isSecureOrigin(""))
  }

  @Test
  fun `backPressController always goes back while webview history exists`() {
    var nowMs = 1_000L
    val controller = BackPressController(exitWindowMs = 2_000L, clock = { nowMs })

    assertEquals(BackAction.GoBack, controller.onBackPressed(canGoBack = true))

    nowMs = 1_500L
    assertEquals(BackAction.GoBack, controller.onBackPressed(canGoBack = true))

    nowMs = 2_000L
    assertEquals(BackAction.ShowExitPrompt, controller.onBackPressed(canGoBack = false))
  }

  @Test
  fun `backPressController prompts on root then exits within 2 seconds or resets after 2 seconds`() {
    var nowMs = 1_000L
    val controller = BackPressController(exitWindowMs = 2_000L, clock = { nowMs })

    assertEquals(BackAction.ShowExitPrompt, controller.onBackPressed(canGoBack = false))

    nowMs = 3_500L
    assertEquals(BackAction.ShowExitPrompt, controller.onBackPressed(canGoBack = false))

    nowMs = 4_800L
    assertEquals(BackAction.ExitApp, controller.onBackPressed(canGoBack = false))
  }
}
