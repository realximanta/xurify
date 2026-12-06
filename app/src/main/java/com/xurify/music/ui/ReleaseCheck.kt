package com.xurify.music.ui

import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import java.util.concurrent.TimeUnit

internal data class ReleaseVersion(val major: Int, val minor: Int, val patch: Int) : Comparable<ReleaseVersion> {
    val code: Int get() = major * 10000 + minor * 100 + patch
    override fun compareTo(other: ReleaseVersion): Int =
        compareValuesBy(this, other, ReleaseVersion::major, ReleaseVersion::minor, ReleaseVersion::patch)
}

internal fun releaseVersion(value: String): ReleaseVersion? {
    val match = Regex("""v?(0|[1-9]\d*)\.(0|[1-9]\d*)\.(0|[1-9]\d*)""").matchEntire(value) ?: return null
    val (major, minor, patch) = match.destructured
    val version = ReleaseVersion(major.toIntOrNull() ?: return null, minor.toIntOrNull() ?: return null, patch.toIntOrNull() ?: return null)
    return version.takeIf { it.major in 0..209999 && it.minor in 0..99 && it.patch in 0..99 }
}

internal data class AvailableRelease(val tag: String, val version: ReleaseVersion) {
    val url get() = "https://github.com/realximanta/xurify/releases/tag/$tag"
}

internal fun newestApkRelease(data: JSONArray, current: String, installedCode: Long = 0): AvailableRelease? {
    val installed = releaseVersion(current.substringBefore('-')) ?: return null
    return (0 until data.length()).mapNotNull { i ->
        val release = data.optJSONObject(i) ?: return@mapNotNull null
        if (release.optBoolean("draft", true) || release.optBoolean("prerelease", true)) return@mapNotNull null
        val tag = release.optString("tag_name")
        if (!tag.startsWith("v") || tag == "v1.0.0") return@mapNotNull null
        val version = releaseVersion(tag)?.takeIf { it.major >= 1 && it > installed && it.code.toLong() > installedCode } ?: return@mapNotNull null
        val assets = release.optJSONArray("assets") ?: return@mapNotNull null
        fun uploaded(name: String): Boolean = (0 until assets.length()).count { j ->
            val asset = assets.optJSONObject(j) ?: return@count false
            asset.optString("state") == "uploaded" && asset.optLong("size") > 0 &&
                asset.optString("name") == name &&
                asset.optString("browser_download_url") == "https://github.com/realximanta/xurify/releases/download/$tag/$name"
        } == 1
        val name = "Xurify-$tag.apk"
        if (uploaded(name) && uploaded("$name.sha256")) AvailableRelease(tag, version) else null
    }.maxByOrNull { it.version }
}

internal suspend fun checkRelease(current: String, installedCode: Long): AvailableRelease? = withContext(Dispatchers.IO) {
    val client = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
        .callTimeout(20, TimeUnit.SECONDS).build()
    val request = Request.Builder().url("https://api.github.com/repos/realximanta/xurify/releases?per_page=100")
        .header("Accept", "application/vnd.github+json").build()
    client.newCall(request).execute().use { response ->
        if (!response.isSuccessful) throw IOException("Update check unavailable")
        val source = response.body?.source() ?: throw IOException("Empty response")
        if (source.request(4L * 1024 * 1024 + 1)) throw IOException("Update response too large")
        newestApkRelease(JSONArray(source.readUtf8()), current, installedCode)
    }
}
