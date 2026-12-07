package com.example.update

import com.squareup.moshi.Json
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Semantic version parser and comparator supporting optional leading 'v',
 * 1..3 numeric segments (major.minor.patch), and optional pre-release identifiers.
 */
data class SemanticVersion(
    val major: Int,
    val minor: Int = 0,
    val patch: Int = 0,
    val preRelease: String? = null
) : Comparable<SemanticVersion> {

    val normalizedString: String
        get() = buildString {
            append(major).append('.').append(minor).append('.').append(patch)
            if (!preRelease.isNullOrBlank()) {
                append('-').append(preRelease)
            }
        }

    override fun compareTo(other: SemanticVersion): Int {
        if (major != other.major) return major.compareTo(other.major)
        if (minor != other.minor) return minor.compareTo(other.minor)
        if (patch != other.patch) return patch.compareTo(other.patch)

        val thisPre = preRelease?.takeIf { it.isNotBlank() }
        val otherPre = other.preRelease?.takeIf { it.isNotBlank() }
        if (thisPre == null && otherPre == null) return 0
        if (thisPre == null) return 1 // Stable release > pre-release
        if (otherPre == null) return -1

        val aParts = thisPre.split('.')
        val bParts = otherPre.split('.')
        val minLen = minOf(aParts.size, bParts.size)
        for (i in 0 until minLen) {
            val aInt = aParts[i].toIntOrNull()
            val bInt = bParts[i].toIntOrNull()
            val cmp = when {
                aInt != null && bInt != null -> aInt.compareTo(bInt)
                aInt != null -> -1 // Numeric identifiers have lower precedence than non-numeric
                bInt != null -> 1
                else -> aParts[i].compareTo(bParts[i], ignoreCase = true)
            }
            if (cmp != 0) return cmp
        }
        return aParts.size.compareTo(bParts.size)
    }

    companion object {
        private val SEMVER_REGEX = Regex(
            pattern = "^[vV]?(\\d+)(?:\\.(\\d+))?(?:\\.(\\d+))?(?:-([0-9A-Za-z.-]+))?(?:\\+[0-9A-Za-z.-]+)?$"
        )

        fun parse(raw: String): SemanticVersion? {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return null
            val match = SEMVER_REGEX.matchEntire(trimmed) ?: return null
            val major = match.groupValues[1].toIntOrNull() ?: return null
            val minor = match.groupValues[2].ifEmpty { "0" }.toIntOrNull() ?: return null
            val patch = match.groupValues[3].ifEmpty { "0" }.toIntOrNull() ?: return null
            val pre = match.groupValues[4].takeIf { it.isNotBlank() }
            return SemanticVersion(major, minor, patch, pre)
        }
    }
}

/**
 * Validated GitHub repository slug (`owner/repo`).
 * Rejects non-GitHub hosts, path traversal, query parameters, fragments, and invalid characters.
 */
data class GitHubRepoSlug(
    val owner: String,
    val repo: String
) {
    val canonical: String get() = "$owner/$repo"

    companion object {
        private val OWNER_REGEX = Regex("^[A-Za-z0-9](?:[A-Za-z0-9-]{0,38})$")
        private val REPO_REGEX = Regex("^[A-Za-z0-9._-]{1,100}$")

        fun parse(input: String): GitHubRepoSlug? {
            val trimmed = input.trim()
            if (trimmed.isEmpty()) return null
            if (trimmed.any { it.isWhitespace() } || '?' in trimmed || '#' in trimmed || '\\' in trimmed) {
                return null
            }

            val pathPart = when {
                trimmed.startsWith("https://", ignoreCase = true) ||
                    trimmed.startsWith("http://", ignoreCase = true) -> {
                    val url = trimmed.toHttpUrlOrNull() ?: return null
                    if (!url.host.equals("github.com", ignoreCase = true) &&
                        !url.host.equals("www.github.com", ignoreCase = true)
                    ) {
                        return null
                    }
                    if (url.username.isNotEmpty() || url.password.isNotEmpty()) return null
                    if (url.query != null || url.fragment != null) return null
                    url.pathSegments.filter { it.isNotEmpty() }.joinToString("/")
                }
                trimmed.startsWith("github.com/", ignoreCase = true) -> {
                    trimmed.substring("github.com/".length)
                }
                trimmed.startsWith("www.github.com/", ignoreCase = true) -> {
                    trimmed.substring("www.github.com/".length)
                }
                "://" in trimmed -> return null
                else -> trimmed
            }.trim('/')

            val segments = pathPart.split('/')
            if (segments.size != 2) return null

            val owner = segments[0]
            val repo = segments[1].removeSuffix(".git")
            if (repo == "." || repo == ".." || owner == "." || owner == "..") return null
            if (!OWNER_REGEX.matches(owner)) return null
            if (!REPO_REGEX.matches(repo)) return null
            return GitHubRepoSlug(owner = owner, repo = repo)
        }
    }
}

/**
 * Validates that outbound release or APK download links use HTTPS and point exclusively
 * to official GitHub release hosts before opening them in the system browser.
 */
object ReleaseUrlValidator {
    private val ALLOWED_HOSTS = setOf(
        "github.com",
        "objects.githubusercontent.com",
        "release-assets.githubusercontent.com",
        "uploads.github.com"
    )

    fun isAllowedGitHubUrl(rawUrl: String?): Boolean {
        val trimmed = rawUrl?.trim().orEmpty()
        if (trimmed.isEmpty()) return false
        val parsed = trimmed.toHttpUrlOrNull() ?: return false
        if (!parsed.isHttps) return false
        if (parsed.username.isNotEmpty() || parsed.password.isNotEmpty()) return false
        return parsed.host.lowercase(Locale.ROOT) in ALLOWED_HOSTS
    }
}

data class GitHubReleaseAsset(
    val name: String,
    val downloadUrl: String,
    val sizeBytes: Long
)

data class GitHubReleaseInfo(
    val tagName: String,
    val versionName: String,
    val title: String,
    val releaseNotes: String,
    val publishedAt: String?,
    val htmlUrl: String,
    val apkAsset: GitHubReleaseAsset?
) {
    /** Verified HTTPS link to launch in the browser: prefers direct APK asset, falls back to release page. */
    val preferredOpenUrl: String
        get() = apkAsset?.downloadUrl ?: htmlUrl
}

enum class UpdateErrorType {
    NOT_FOUND,
    RATE_LIMITED,
    HTTP_ERROR,
    NETWORK_ERROR,
    PARSE_ERROR
}

sealed class UpdateCheckResult {
    data object Idle : UpdateCheckResult()
    data object Checking : UpdateCheckResult()
    data object RepositoryNotConfigured : UpdateCheckResult()
    data class InvalidRepository(val rawInput: String) : UpdateCheckResult()
    data class UpdateAvailable(
        val release: GitHubReleaseInfo,
        val currentVersion: String
    ) : UpdateCheckResult()

    data class UpToDate(
        val currentVersion: String,
        val latestVersion: String,
        val checkedAtMillis: Long
    ) : UpdateCheckResult()

    data class Error(
        val errorType: UpdateErrorType,
        val detail: String? = null
    ) : UpdateCheckResult()
}

private data class GitHubLatestReleaseDto(
    @Json(name = "tag_name") val tagName: String? = null,
    @Json(name = "name") val name: String? = null,
    @Json(name = "body") val body: String? = null,
    @Json(name = "html_url") val htmlUrl: String? = null,
    @Json(name = "published_at") val publishedAt: String? = null,
    @Json(name = "draft") val draft: Boolean = false,
    @Json(name = "prerelease") val prerelease: Boolean = false,
    @Json(name = "assets") val assets: List<GitHubReleaseAssetDto> = emptyList()
)

private data class GitHubReleaseAssetDto(
    @Json(name = "name") val name: String? = null,
    @Json(name = "browser_download_url") val browserDownloadUrl: String? = null,
    @Json(name = "size") val size: Long = 0L
)

/**
 * Queries the public GitHub Releases API (`GET /repos/{owner}/{repo}/releases/latest`)
 * and compares the published release tag against the installed application version.
 *
 * Updates are opened via Android's browser and system installer (`Intent.ACTION_VIEW`)
 * rather than downloading/installing APKs in-process, ensuring full Google Play policy compliance.
 */
class GitHubReleaseChecker(
    private val httpClient: OkHttpClient = defaultHttpClient()
) {
    private val moshi: Moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()

    private val releaseAdapter = moshi.adapter(GitHubLatestReleaseDto::class.java)

    suspend fun checkLatestRelease(
        repoInput: String,
        currentVersionName: String
    ): UpdateCheckResult = withContext(Dispatchers.IO) {
        if (repoInput.isBlank()) return@withContext UpdateCheckResult.RepositoryNotConfigured
        val slug = GitHubRepoSlug.parse(repoInput)
            ?: return@withContext UpdateCheckResult.InvalidRepository(repoInput)

        val apiUrl = buildLatestReleaseUrl(slug)
        val request = Request.Builder()
            .url(apiUrl)
            .get()
            .header("Accept", "application/vnd.github+json")
            .header("X-GitHub-Api-Version", "2022-11-28")
            .header("User-Agent", "DraftAR-Android/$currentVersionName")
            .build()

        try {
            httpClient.newCall(request).execute().use { response ->
                val code = response.code
                val bodyString = response.body?.string().orEmpty()
                when {
                    code == 404 -> UpdateCheckResult.Error(UpdateErrorType.NOT_FOUND)
                    code == 403 || code == 429 -> UpdateCheckResult.Error(UpdateErrorType.RATE_LIMITED)
                    !response.isSuccessful -> UpdateCheckResult.Error(
                        errorType = UpdateErrorType.HTTP_ERROR,
                        detail = "HTTP $code"
                    )
                    else -> parseReleaseJson(bodyString, currentVersionName)
                }
            }
        } catch (io: IOException) {
            UpdateCheckResult.Error(
                errorType = UpdateErrorType.NETWORK_ERROR,
                detail = io.message
            )
        } catch (ex: Exception) {
            UpdateCheckResult.Error(
                errorType = UpdateErrorType.PARSE_ERROR,
                detail = ex.message
            )
        }
    }

    fun parseReleaseJson(
        json: String,
        currentVersionName: String,
        nowMillis: Long = System.currentTimeMillis()
    ): UpdateCheckResult {
        val dto = runCatching { releaseAdapter.fromJson(json) }.getOrNull()
            ?: return UpdateCheckResult.Error(UpdateErrorType.PARSE_ERROR)

        if (dto.draft) {
            return UpdateCheckResult.Error(UpdateErrorType.NOT_FOUND)
        }

        val tagName = dto.tagName?.trim().orEmpty()
        val htmlUrl = dto.htmlUrl?.trim().orEmpty()
        if (tagName.isEmpty() || !ReleaseUrlValidator.isAllowedGitHubUrl(htmlUrl)) {
            return UpdateCheckResult.Error(UpdateErrorType.PARSE_ERROR)
        }

        val latestSemVer = SemanticVersion.parse(tagName)
            ?: SemanticVersion.parse(dto.name.orEmpty())
            ?: return UpdateCheckResult.Error(UpdateErrorType.PARSE_ERROR)

        val currentSemVer = SemanticVersion.parse(currentVersionName)

        val validApkAssets = dto.assets.mapNotNull { asset ->
            val assetName = asset.name?.trim().orEmpty()
            val url = asset.browserDownloadUrl?.trim().orEmpty()
            if (assetName.endsWith(".apk", ignoreCase = true) &&
                ReleaseUrlValidator.isAllowedGitHubUrl(url)
            ) {
                GitHubReleaseAsset(
                    name = assetName,
                    downloadUrl = url,
                    sizeBytes = asset.size.coerceAtLeast(0L)
                )
            } else {
                null
            }
        }

        // Prefer a release APK over a debug APK when multiple APK assets exist
        val preferredApk = validApkAssets.firstOrNull { !it.name.contains("debug", ignoreCase = true) }
            ?: validApkAssets.firstOrNull()

        val releaseInfo = GitHubReleaseInfo(
            tagName = tagName,
            versionName = latestSemVer.normalizedString,
            title = dto.name?.trim().takeUnless { it.isNullOrEmpty() } ?: tagName,
            releaseNotes = dto.body?.trim().orEmpty(),
            publishedAt = dto.publishedAt?.trim()?.takeIf { it.isNotEmpty() },
            htmlUrl = htmlUrl,
            apkAsset = preferredApk
        )

        val isNewer = currentSemVer == null || latestSemVer > currentSemVer
        return if (isNewer) {
            UpdateCheckResult.UpdateAvailable(
                release = releaseInfo,
                currentVersion = currentVersionName
            )
        } else {
            UpdateCheckResult.UpToDate(
                currentVersion = currentVersionName,
                latestVersion = releaseInfo.versionName,
                checkedAtMillis = nowMillis
            )
        }
    }

    companion object {
        fun buildLatestReleaseUrl(slug: GitHubRepoSlug): HttpUrl =
            HttpUrl.Builder()
                .scheme("https")
                .host("api.github.com")
                .addPathSegment("repos")
                .addPathSegment(slug.owner)
                .addPathSegment(slug.repo)
                .addPathSegment("releases")
                .addPathSegment("latest")
                .build()

        fun formatFileSize(bytes: Long): String {
            if (bytes <= 0L) return "0 B"
            val kb = bytes / 1024.0
            if (kb < 1024.0) return String.format(Locale.US, "%.0f KB", kb)
            val mb = kb / 1024.0
            return String.format(Locale.US, "%.1f MB", mb)
        }

        private fun defaultHttpClient(): OkHttpClient =
            OkHttpClient.Builder()
                .connectTimeout(10, TimeUnit.SECONDS)
                .readTimeout(15, TimeUnit.SECONDS)
                .followRedirects(false)
                .followSslRedirects(false)
                .build()
    }
}
