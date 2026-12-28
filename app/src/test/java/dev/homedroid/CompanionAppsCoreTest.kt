package dev.homedroid

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CompanionAppsCoreTest {

    @Test
    fun pocketNtCompatibleOnModernArm64With4kPages() {
        val compat = CompanionAppsCore.checkCompatibility(
            app = CompanionAppsCore.POCKETNT,
            sdkInt = 34,
            supportedAbis = listOf("arm64-v8a", "armeabi-v7a"),
            pageSizeBytes = 4096L,
            freeBytes = 20L * CompanionAppsCore.GIB,
        )
        assertTrue(compat.supported)
        assertTrue(compat.meetsAndroidVersion)
        assertTrue(compat.meetsAbi)
        assertTrue(compat.meetsPageSize)
        assertTrue(compat.hasRecommendedStorage)
    }

    @Test
    fun pocketNtRejectsOlderAndroidNonArm64And16kPages() {
        val oldAndroid = CompanionAppsCore.checkCompatibility(
            CompanionAppsCore.POCKETNT, 30, listOf("arm64-v8a"), 4096L, 20L * CompanionAppsCore.GIB,
        )
        assertFalse(oldAndroid.supported)
        assertFalse(oldAndroid.meetsAndroidVersion)

        val x86 = CompanionAppsCore.checkCompatibility(
            CompanionAppsCore.POCKETNT, 34, listOf("x86_64"), 4096L, 20L * CompanionAppsCore.GIB,
        )
        assertFalse(x86.supported)
        assertFalse(x86.meetsAbi)

        val bigPages = CompanionAppsCore.checkCompatibility(
            CompanionAppsCore.POCKETNT, 36, listOf("arm64-v8a"), 16384L, 20L * CompanionAppsCore.GIB,
        )
        assertFalse(bigPages.supported)
        assertFalse(bigPages.meetsPageSize)
    }

    @Test
    fun pocketNtFlagsLowStorageWithoutBlockingSupport() {
        val compat = CompanionAppsCore.checkCompatibility(
            CompanionAppsCore.POCKETNT, 33, listOf("arm64-v8a"), 4096L, 8L * CompanionAppsCore.GIB,
        )
        assertTrue(compat.supported)
        assertFalse(compat.hasRecommendedStorage)
    }

    @Test
    fun parseLatestReleasePrefersHttpsApkAsset() {
        val json = """
            {
              "tag_name": "v0.2.0",
              "draft": false,
              "html_url": "https://github.com/everettjf/PocketNT/releases/tag/v0.2.0",
              "assets": [
                {"name": "SHA256SUMS", "browser_download_url": "https://github.com/everettjf/PocketNT/releases/download/v0.2.0/SHA256SUMS", "size": 120},
                {"name": "PocketNT-v0.2.0.apk", "browser_download_url": "https://github.com/everettjf/PocketNT/releases/download/v0.2.0/PocketNT-v0.2.0.apk", "size": 42000000}
              ]
            }
        """.trimIndent()
        val rel = CompanionAppsCore.parseLatestRelease(json, CompanionAppsCore.POCKETNT.releasesUrl)
        assertNotNull(rel)
        assertEquals("v0.2.0", rel!!.tag)
        assertEquals("PocketNT-v0.2.0.apk", rel.apkName)
        assertEquals("https://github.com/everettjf/PocketNT/releases/download/v0.2.0/PocketNT-v0.2.0.apk", rel.apkUrl)
        assertEquals(42000000L, rel.apkSizeBytes)
    }

    @Test
    fun parseLatestReleaseRejectsInsecureUrlsAndDrafts() {
        val insecure = """
            {
              "tag_name": "v0.2.0",
              "html_url": "http://example.com/release",
              "assets": [
                {"name": "PocketNT.apk", "browser_download_url": "http://example.com/PocketNT.apk", "size": 100}
              ]
            }
        """.trimIndent()
        val rel = CompanionAppsCore.parseLatestRelease(insecure, CompanionAppsCore.POCKETNT.releasesUrl)
        assertNotNull(rel)
        assertNull(rel!!.apkUrl)
        assertEquals(CompanionAppsCore.POCKETNT.releasesUrl, rel.htmlUrl)

        val draft = """{"tag_name": "v0.3.0", "draft": true, "html_url": "https://github.com/everettjf/PocketNT/releases/tag/v0.3.0"}"""
        assertNull(CompanionAppsCore.parseLatestRelease(draft, CompanionAppsCore.POCKETNT.releasesUrl))
        assertNull(CompanionAppsCore.parseLatestRelease("not-json", CompanionAppsCore.POCKETNT.releasesUrl))
    }

    @Test
    fun matchesFiltersBySearchAndInstallState() {
        val app = CompanionAppsCore.POCKETNT
        assertTrue(CompanionAppsCore.matches(app, "pocket", installed = false, filter = 0))
        assertTrue(CompanionAppsCore.matches(app, "windows", installed = false, filter = 2))
        assertFalse(CompanionAppsCore.matches(app, "", installed = false, filter = 1))
        assertTrue(CompanionAppsCore.matches(app, "", installed = true, filter = 1))
        assertFalse(CompanionAppsCore.matches(app, "jellyfin", installed = true, filter = 0))
    }
}
