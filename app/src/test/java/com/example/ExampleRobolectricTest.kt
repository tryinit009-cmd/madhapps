package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.update.ApkDownloadManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
}
