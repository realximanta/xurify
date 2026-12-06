package com.xurify.music.ui

import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import java.util.concurrent.TimeUnit

internal data class ReleaseVersion(val major: Int, val minor: Int, val patch: Int) : Comparable<ReleaseVersion> {
    override fun compareTo(other: ReleaseVersion): Int =
        compareValuesBy(this, other, ReleaseVersion::major, ReleaseVersion::minor, ReleaseVersion::patch)
}

internal fun releaseVersion(value: String): ReleaseVersion? {
    val match = Regex("""v?(0|[1-9]\d*)\.(0|[1-9]\d*)\.(0|[1-9]\d*)""").matchEntire(value) ?: return null
    val (major, minor, patch) = match.destructured
    return ReleaseVersion(major.toIntOrNull() ?: return null, minor.toIntOrNull() ?: return null, patch.toIntOrNull() ?: return null)
}

internal data class AvailableRelease(val tag: String, val version: ReleaseVersion) {
    val url get() = "https://github.com/realximanta/xurify/releases/tag/$tag"
}

internal fun newestApkRelease(data: JSONArray, current: String): AvailableRelease? {
    val installed = releaseVersion(current.substringBefore('-')) ?: return null
    return (0 until data.length()).mapNotNull { i ->
        val release = data.optJSONObject(i) ?: return@mapNotNull null
        if (release.optBoolean("draft", true) || release.optBoolean("prerelease", true)) return@mapNotNull null
        val tag = release.optString("tag_name")
        if (!tag.startsWith("v") || tag == "v1.0.0") return@mapNotNull null
        val version = releaseVersion(tag)?.takeIf { it > installed } ?: return@mapNotNull null
        val assets = release.optJSONArray("assets") ?: return@mapNotNull null
        val valid = (0 until assets.length()).any { j ->
            val a = assets.optJSONObject(j) ?: return@any false
            val name = a.optString("name")
            a.optString("state") == "uploaded" && a.optLong("size") > 0 &&
                name.matches(Regex("[A-Za-z0-9._-]+\\.apk", RegexOption.IGNORE_CASE)) &&
                a.optString("browser_download_url") == "https://github.com/realximanta/xurify/releases/download/$tag/$name"
        }
        if (valid) AvailableRelease(tag, version) else null
    }.maxByOrNull { it.version }
}

internal suspend fun checkRelease(current: String): AvailableRelease? = withContext(Dispatchers.IO) {
    val client = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
        .callTimeout(20, TimeUnit.SECONDS).build()
    val request = Request.Builder().url("https://api.github.com/repos/realximanta/xurify/releases?per_page=100")
        .header("Accept", "application/vnd.github+json").build()
    client.newCall(request).execute().use { response ->
        if (!response.isSuccessful) throw IOException("Update check unavailable")
        newestApkRelease(JSONArray(response.body?.string() ?: throw IOException("Empty response")), current)
    }
}
