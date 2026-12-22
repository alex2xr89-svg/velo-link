package com.example

import com.example.update.AppUpdateChecker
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
class AppUpdateCheckerTest {

    @Test
    fun `parseUpdateJson returns update when remote versionCode is newer`() {
        val json = """
            {
              "versionCode": 12,
              "versionName": "1.0.12",
              "downloadUrl": "https://github.com/user/velo-link/releases/download/latest/VeloLink-debug.apk",
              "releaseUrl": "https://github.com/user/velo-link/releases/tag/latest",
              "notes": "Mejoras al escáner QR"
            }
        """.trimIndent()

        val info = AppUpdateChecker.parseUpdateJson(json, currentVersionCode = 11)
        assertNotNull(info)
        info!!
        assertEquals(12, info.versionCode)
        assertEquals("1.0.12", info.versionName)
        assertEquals("Mejoras al escáner QR", info.notes)
        assertTrue(info.downloadUrl.startsWith("https://"))
    }

    @Test
    fun `parseUpdateJson returns null when current version is same or newer`() {
        val json = """
            {
              "versionCode": 5,
              "versionName": "1.0.5",
              "downloadUrl": "https://github.com/user/velo-link/releases/download/latest/VeloLink-debug.apk"
            }
        """.trimIndent()

        assertNull(AppUpdateChecker.parseUpdateJson(json, currentVersionCode = 5))
        assertNull(AppUpdateChecker.parseUpdateJson(json, currentVersionCode = 6))
    }

    @Test
    fun `parseUpdateJson rejects non-https URLs`() {
        val json = """
            {
              "versionCode": 20,
              "versionName": "1.0.20",
              "downloadUrl": "http://evil.example/app.apk",
              "releaseUrl": "javascript:alert(1)"
            }
        """.trimIndent()

        assertNull(AppUpdateChecker.parseUpdateJson(json, currentVersionCode = 1))
        assertFalse(AppUpdateChecker.isSafeHttpsUrl("http://example.com/a.apk"))
        assertTrue(AppUpdateChecker.isSafeHttpsUrl("https://github.com/user/velo-link/releases/latest"))
    }
}
