package com.voltpulse.app

import com.voltpulse.app.update.GitHubAppUpdater
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GitHubAppUpdaterTest {

    @Test
    fun isNewerVersion_comparesSemverProperly() {
        assertTrue(GitHubAppUpdater.isNewerVersion("1.1.0", "1.0.0"))
        assertTrue(GitHubAppUpdater.isNewerVersion("v2.0.0", "1.9.9"))
        assertTrue(GitHubAppUpdater.isNewerVersion("1.0.2", "1.0.1"))
        assertFalse(GitHubAppUpdater.isNewerVersion("1.0.0", "1.0.0"))
        assertFalse(GitHubAppUpdater.isNewerVersion("0.9.9", "1.0.0"))
    }

    @Test
    fun parseLatestReleaseJson_extractsApkAssetWhenNewer() {
        val updater = GitHubAppUpdater()
        val payload = """
            {
              "tag_name": "v1.2.0",
              "draft": false,
              "body": "Improved screen-off deep sleep telemetry",
              "assets": [
                {
                  "name": "VoltPulse.apk",
                  "browser_download_url": "https://github.com/prasanthgajula08/battery-utilization-app/releases/download/v1.2.0/VoltPulse.apk",
                  "size": 3891200
                }
              ]
            }
        """.trimIndent()

        val update = updater.parseLatestReleaseJson(payload, "1.0.0")
        assertNotNull(update)
        assertEquals("v1.2.0", update?.tagName)
        assertEquals("1.2.0", update?.versionName)
        assertEquals(3891200L, update?.assetSizeBytes)

        assertNull(updater.parseLatestReleaseJson(payload, "1.2.0"))
    }
}
