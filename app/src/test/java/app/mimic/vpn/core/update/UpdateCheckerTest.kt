package app.mimic.vpn.core.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateCheckerTest {

    private val releaseJson = """
        {
          "tag_name": "v0.1.2",
          "name": "Mimic v0.1.2 — обновление из приложения",
          "body": "Что нового: ...",
          "published_at": "2026-12-30T10:00:00Z",
          "assets": [
            {
              "name": "Mimic-v0.1.2-signed.apk",
              "browser_download_url": "https://github.com/nikitazsaw/mimic/releases/download/v0.1.2/Mimic-v0.1.2-signed.apk",
              "size": 25051210,
              "digest": "sha256:abc123"
            },
            {
              "name": "checksums.txt",
              "browser_download_url": "https://github.com/nikitazsaw/mimic/releases/download/v0.1.2/checksums.txt",
              "size": 100
            }
          ]
        }
    """.trimIndent()

    @Test
    fun parsesLatestReleaseWithSingleApkAsset() {
        val info = UpdateChecker.parseLatestRelease(releaseJson)
        assertEquals("0.1.2", info.version)
        assertEquals("v0.1.2", info.tagName)
        assertEquals("Mimic v0.1.2 — обновление из приложения", info.title)
        assertEquals("Что нового: ...", info.notes)
        assertEquals("2026-12-30T10:00:00Z", info.publishedAt)
        assertEquals("Mimic-v0.1.2-signed.apk", info.apk.name)
        assertTrue(info.apk.downloadUrl.endsWith("Mimic-v0.1.2-signed.apk"))
        assertEquals(25051210L, info.apk.size)
        assertEquals("abc123", info.apk.sha256)
    }

    @Test
    fun picksArbitraryApkAssetNameAndHandlesMissingDigest() {
        val json = """
            {
              "tag_name": "0.2",
              "assets": [
                {"name": "notes.txt", "browser_download_url": "https://example.com/notes.txt"},
                {"name": "mimic-release.APK", "browser_download_url": "https://example.com/mimic-release.apk", "size": 123}
              ]
            }
        """.trimIndent()
        val info = UpdateChecker.parseLatestRelease(json)
        assertEquals("0.2", info.version)
        assertEquals("mimic-release.APK", info.apk.name)
        assertEquals("https://example.com/mimic-release.apk", info.apk.downloadUrl)
        assertEquals(123L, info.apk.size)
        assertNull(info.apk.sha256)
    }

    @Test
    fun rejectsReleaseWithoutApkOrWithBadTag() {
        val noApk = """{"tag_name":"v1.0.0","assets":[{"name":"notes.txt","browser_download_url":"https://example.com/n.txt"}]}"""
        val noApkError = runCatching { UpdateChecker.parseLatestRelease(noApk) }.exceptionOrNull()
        assertTrue(noApkError is UpdateException)
        assertTrue(noApkError?.message.orEmpty().contains("нет APK"))

        val emptyAssets = """{"tag_name":"v1.0.0"}"""
        assertTrue(runCatching { UpdateChecker.parseLatestRelease(emptyAssets) }.exceptionOrNull() is UpdateException)

        val badTag = """{"tag_name":"nightly","assets":[{"name":"a.apk","browser_download_url":"https://example.com/a.apk"}]}"""
        val tagError = runCatching { UpdateChecker.parseLatestRelease(badTag) }.exceptionOrNull()
        assertTrue(tagError is UpdateException)
        assertTrue(tagError?.message.orEmpty().contains("Некорректный тег"))

        val notJson = "not a json"
        assertTrue(runCatching { UpdateChecker.parseLatestRelease(notJson) }.exceptionOrNull() is UpdateException)

        val apiError = """{"message":"API rate limit exceeded"}"""
        val apiErrorResult = runCatching { UpdateChecker.parseLatestRelease(apiError) }.exceptionOrNull()
        assertTrue(apiErrorResult is UpdateException)
        assertTrue(apiErrorResult?.message.orEmpty().contains("API rate limit exceeded"))
    }

    @Test
    fun comparesVersionsByComponents() {
        assertEquals(0, UpdateChecker.compareVersions("0.1.1", "0.1.1"))
        assertEquals(0, UpdateChecker.compareVersions("v0.1.1", "0.1.1"))
        assertEquals(0, UpdateChecker.compareVersions("0.1", "0.1.0"))
        assertEquals(1, UpdateChecker.compareVersions("0.1.2", "0.1.1"))
        assertEquals(-1, UpdateChecker.compareVersions("0.1.1", "0.1.2"))
        assertEquals(1, UpdateChecker.compareVersions("0.1.10", "0.1.2"))
        assertEquals(1, UpdateChecker.compareVersions("0.2.0", "0.1.99"))
        assertEquals(1, UpdateChecker.compareVersions("1.0.0", "0.9.9"))
        assertEquals(-1, UpdateChecker.compareVersions("0.1.9", "0.2"))
        assertEquals(1, UpdateChecker.compareVersions("0.1.1.1", "0.1.1"))
    }

    @Test
    fun detectsNewerReleaseTag() {
        assertTrue(UpdateChecker.isNewer("v0.1.2", "0.1.1"))
        assertTrue(UpdateChecker.isNewer("0.1.10", "0.1.9"))
        assertFalse(UpdateChecker.isNewer("v0.1.1", "0.1.1"))
        assertFalse(UpdateChecker.isNewer("v0.1.0", "0.1.1"))
        assertFalse(UpdateChecker.isNewer("v0.1.0", "0.1.0"))
    }

    @Test
    fun normalizesVersionPrefixes() {
        assertEquals("0.1.2", UpdateChecker.normalizeVersion(" v0.1.2 "))
        assertEquals("0.1.2", UpdateChecker.normalizeVersion("V0.1.2"))
        assertEquals("0.1.2", UpdateChecker.normalizeVersion("0.1.2"))
    }

    @Test
    fun pickLatestReleaseSkipsCoreReleases() {
        val list = """
            [
              {
                "tag_name": "hev-core-2.21.0",
                "name": "hev-core-2.21.0",
                "assets": []
              },
              {
                "tag_name": "wdttplus-android-1.2.8",
                "name": "wdttplus-android-1.2.8",
                "assets": []
              },
              {
                "tag_name": "v0.1.2",
                "name": "Mimic v0.1.2",
                "assets": [
                  {
                    "name": "Mimic-v0.1.2-signed.apk",
                    "browser_download_url": "https://example.com/Mimic-v0.1.2-signed.apk",
                    "size": 100,
                    "digest": "sha256:abc"
                  }
                ]
              },
              {
                "tag_name": "v0.1.1",
                "name": "Mimic v0.1.1",
                "assets": [
                  {
                    "name": "Mimic-v0.1.1-signed.apk",
                    "browser_download_url": "https://example.com/Mimic-v0.1.1-signed.apk",
                    "size": 100,
                    "digest": "sha256:def"
                  }
                ]
              }
            ]
        """.trimIndent()
        val info = UpdateChecker.pickLatestRelease(list)
        assertEquals("0.1.2", info.version)
        assertEquals("v0.1.2", info.tagName)
    }

    @Test
    fun pickLatestReleaseSkipsPrerelease() {
        val list = """
            [
              {
                "tag_name": "v0.2.0",
                "prerelease": true,
                "assets": [
                  {
                    "name": "Mimic-v0.2.0-signed.apk",
                    "browser_download_url": "https://example.com/Mimic-v0.2.0-signed.apk",
                    "size": 100
                  }
                ]
              },
              {
                "tag_name": "v0.1.2",
                "assets": [
                  {
                    "name": "Mimic-v0.1.2-signed.apk",
                    "browser_download_url": "https://example.com/Mimic-v0.1.2-signed.apk",
                    "size": 100
                  }
                ]
              }
            ]
        """.trimIndent()
        val info = UpdateChecker.pickLatestRelease(list)
        assertEquals("0.1.2", info.version)
    }

    @Test
    fun pickLatestReleaseFailsWhenOnlyCoreReleasesExist() {
        val list = """[{"tag_name": "hev-core-2.21.0", "assets": []}]"""
        val error = runCatching { UpdateChecker.pickLatestRelease(list) }.exceptionOrNull()
        assertTrue(error is UpdateException)
    }
}
