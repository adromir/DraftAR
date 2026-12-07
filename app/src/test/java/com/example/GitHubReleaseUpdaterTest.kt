package com.example

import com.example.update.GitHubReleaseChecker
import com.example.update.GitHubRepoSlug
import com.example.update.ReleaseUrlValidator
import com.example.update.SemanticVersion
import com.example.update.UpdateCheckResult
import com.example.update.UpdateErrorType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GitHubReleaseUpdaterTest {

    private val checker = GitHubReleaseChecker()

    @Test
    fun semanticVersion_parsesAndComparesCorrectly() {
        val v10 = SemanticVersion.parse("1.0")
        val v100 = SemanticVersion.parse("v1.0.0")
        val v110 = SemanticVersion.parse("v1.1.0")
        val v110Beta1 = SemanticVersion.parse("v1.1.0-beta.1")
        val v110Beta2 = SemanticVersion.parse("v1.1.0-beta.2")
        val v200 = SemanticVersion.parse("V2.0.0+build42")

        assertNotNull(v10)
        assertNotNull(v100)
        assertNotNull(v110)
        assertNotNull(v110Beta1)
        assertNotNull(v110Beta2)
        assertNotNull(v200)

        assertEquals(0, v10!!.compareTo(v100!!))
        assertTrue(v110!! > v100)
        assertTrue(v110 > v110Beta2!!)
        assertTrue(v110Beta2 > v110Beta1!!)
        assertTrue(v200!! > v110)

        assertNull(SemanticVersion.parse(""))
        assertNull(SemanticVersion.parse("release-candidate"))
    }

    @Test
    fun repoSlug_parsesValidInputsAndRejectsMaliciousInput() {
        assertEquals(
            GitHubRepoSlug("acme-org", "draftar-android"),
            GitHubRepoSlug.parse("acme-org/draftar-android")
        )
        assertEquals(
            GitHubRepoSlug("acme-org", "draftar.app"),
            GitHubRepoSlug.parse("https://github.com/acme-org/draftar.app.git")
        )
        assertEquals(
            GitHubRepoSlug("acme-org", "draftar"),
            GitHubRepoSlug.parse("github.com/acme-org/draftar/")
        )

        // Reject traversal, query injection, non-GitHub hosts, credentials, and extra path segments
        assertNull(GitHubRepoSlug.parse(""))
        assertNull(GitHubRepoSlug.parse("onlyowner"))
        assertNull(GitHubRepoSlug.parse("owner/repo/extra"))
        assertNull(GitHubRepoSlug.parse("owner/.."))
        assertNull(GitHubRepoSlug.parse("../etc/passwd"))
        assertNull(GitHubRepoSlug.parse("owner/repo?token=123"))
        assertNull(GitHubRepoSlug.parse("owner/repo#frag"))
        assertNull(GitHubRepoSlug.parse("https://evil.example.com/owner/repo"))
        assertNull(GitHubRepoSlug.parse("https://user:pass@github.com/owner/repo"))
        assertNull(GitHubRepoSlug.parse("javascript://github.com/owner/repo"))
    }

    @Test
    fun urlValidator_enforcesHttpsGitHubAllowlist() {
        assertTrue(ReleaseUrlValidator.isAllowedGitHubUrl("https://github.com/acme/draftar/releases/tag/v1.2.0"))
        assertTrue(ReleaseUrlValidator.isAllowedGitHubUrl("https://github.com/acme/draftar/releases/download/v1.2.0/draftar-release.apk"))
        assertTrue(ReleaseUrlValidator.isAllowedGitHubUrl("https://objects.githubusercontent.com/github-production-release-asset/app.apk"))
        assertTrue(ReleaseUrlValidator.isAllowedGitHubUrl("https://release-assets.githubusercontent.com/12345/app.apk"))

        // Reject non-HTTPS, lookalike domains, embedded credentials, and non-GitHub hosts
        assertFalse(ReleaseUrlValidator.isAllowedGitHubUrl("http://github.com/acme/draftar/releases/tag/v1.2.0"))
        assertFalse(ReleaseUrlValidator.isAllowedGitHubUrl("https://github.com.evil.example/acme/draftar.apk"))
        assertFalse(ReleaseUrlValidator.isAllowedGitHubUrl("https://evil.example/app.apk"))
        assertFalse(ReleaseUrlValidator.isAllowedGitHubUrl("https://user:pass@github.com/acme/draftar"))
        assertFalse(ReleaseUrlValidator.isAllowedGitHubUrl("file:///sdcard/update.apk"))
        assertFalse(ReleaseUrlValidator.isAllowedGitHubUrl(""))
    }

    @Test
    fun parseReleaseJson_detectsNewerReleaseAndPrefersNonDebugApk() {
        val json = """
            {
              "tag_name": "v1.4.0",
              "name": "DraftAR 1.4.0",
              "body": "- Added shared wall snapping\n- Improved PDF scaling",
              "html_url": "https://github.com/acme/draftar/releases/tag/v1.4.0",
              "published_at": "2026-11-29T12:00:00Z",
              "draft": false,
              "prerelease": false,
              "assets": [
                {
                  "name": "draftar-debug.apk",
                  "browser_download_url": "https://github.com/acme/draftar/releases/download/v1.4.0/draftar-debug.apk",
                  "size": 12500000
                },
                {
                  "name": "draftar-release.apk",
                  "browser_download_url": "https://github.com/acme/draftar/releases/download/v1.4.0/draftar-release.apk",
                  "size": 9800000
                },
                {
                  "name": "evil.apk",
                  "browser_download_url": "https://evil.example/evil.apk",
                  "size": 100
                }
              ]
            }
        """.trimIndent()

        val result = checker.parseReleaseJson(json, currentVersionName = "1.0")
        assertTrue(result is UpdateCheckResult.UpdateAvailable)
        val available = result as UpdateCheckResult.UpdateAvailable
        assertEquals("v1.4.0", available.release.tagName)
        assertEquals("1.4.0", available.release.versionName)
        assertEquals("draftar-release.apk", available.release.apkAsset?.name)
        assertEquals(
            "https://github.com/acme/draftar/releases/download/v1.4.0/draftar-release.apk",
            available.release.preferredOpenUrl
        )
    }

    @Test
    fun parseReleaseJson_reportsUpToDateWhenVersionMatchesOrIsNewer() {
        val json = """
            {
              "tag_name": "v1.0.0",
              "name": "DraftAR 1.0.0",
              "body": "Initial release",
              "html_url": "https://github.com/acme/draftar/releases/tag/v1.0.0",
              "draft": false,
              "assets": []
            }
        """.trimIndent()

        val sameResult = checker.parseReleaseJson(json, currentVersionName = "1.0", nowMillis = 1234L)
        assertTrue(sameResult is UpdateCheckResult.UpToDate)
        assertEquals("1.0.0", (sameResult as UpdateCheckResult.UpToDate).latestVersion)

        val newerInstalled = checker.parseReleaseJson(json, currentVersionName = "1.2.0", nowMillis = 1234L)
        assertTrue(newerInstalled is UpdateCheckResult.UpToDate)
    }

    @Test
    fun parseReleaseJson_stripsUntrustedAssetUrlsAndFallsBackToReleasePage() {
        val json = """
            {
              "tag_name": "v2.0.0",
              "name": "DraftAR 2.0",
              "body": "Release notes",
              "html_url": "https://github.com/acme/draftar/releases/tag/v2.0.0",
              "draft": false,
              "assets": [
                {
                  "name": "tampered.apk",
                  "browser_download_url": "https://malicious.example/tampered.apk",
                  "size": 5000000
                }
              ]
            }
        """.trimIndent()

        val result = checker.parseReleaseJson(json, currentVersionName = "1.0")
        assertTrue(result is UpdateCheckResult.UpdateAvailable)
        val release = (result as UpdateCheckResult.UpdateAvailable).release
        assertNull(release.apkAsset)
        assertEquals("https://github.com/acme/draftar/releases/tag/v2.0.0", release.preferredOpenUrl)
    }

    @Test
    fun parseReleaseJson_rejectsUntrustedHtmlUrlAndDrafts() {
        val untrustedHtmlJson = """
            {
              "tag_name": "v2.0.0",
              "html_url": "https://evil.example/releases/v2.0.0",
              "draft": false,
              "assets": []
            }
        """.trimIndent()
        val untrustedResult = checker.parseReleaseJson(untrustedHtmlJson, currentVersionName = "1.0")
        assertTrue(untrustedResult is UpdateCheckResult.Error)
        assertEquals(UpdateErrorType.PARSE_ERROR, (untrustedResult as UpdateCheckResult.Error).errorType)

        val draftJson = """
            {
              "tag_name": "v2.0.0",
              "html_url": "https://github.com/acme/draftar/releases/tag/v2.0.0",
              "draft": true,
              "assets": []
            }
        """.trimIndent()
        val draftResult = checker.parseReleaseJson(draftJson, currentVersionName = "1.0")
        assertTrue(draftResult is UpdateCheckResult.Error)
        assertEquals(UpdateErrorType.NOT_FOUND, (draftResult as UpdateCheckResult.Error).errorType)
    }

    @Test
    fun buildLatestReleaseUrl_targetsOfficialGitHubApiHost() {
        val slug = GitHubRepoSlug("acme", "draftar")
        val url = GitHubReleaseChecker.buildLatestReleaseUrl(slug)
        assertEquals("https://api.github.com/repos/acme/draftar/releases/latest", url.toString())
    }
}
