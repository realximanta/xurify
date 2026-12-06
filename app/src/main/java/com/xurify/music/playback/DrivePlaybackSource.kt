package com.xurify.music.playback

import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import com.xurify.music.drive.*
import java.io.IOException
import java.security.MessageDigest
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

// All calls to block/allow originate on the main thread, before account mutation.
internal object PlaybackBoundary {
    @Volatile var blocked = false
        private set
    var onBlock: (() -> Unit)? = null
    fun block() { blocked = true; onBlock?.invoke() }
    fun allow() { blocked = false }
}

internal fun playbackKey(account: String, file: String, revision: String?): String {
    val input = listOf(account, file, revision.orEmpty()).joinToString("") { "${it.length}:$it" }
    return MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }
}

internal fun driveMediaUrl(file: String): String = "https://www.googleapis.com/drive/v3/files/"
    .toHttpUrl().newBuilder().addPathSegment(file).addQueryParameter("alt", "media").build().toString()

internal fun DriveTrack.mediaItem(): MediaItem {
    val uri = Uri.Builder().scheme("xurify").authority("drive")
        .appendPath(accountKey).appendPath(fileId).appendQueryParameter("revision", revision.orEmpty()).build()
    return MediaItem.Builder().setMediaId(uri.toString()).setUri(uri)
        .setCustomCacheKey(playbackKey(accountKey, fileId, revision))
        .setMediaMetadata(MediaMetadata.Builder().setTitle(title).build()).build()
}

internal class PlaybackAuthorizationException : IOException("Reconnect Google Drive to resume playback")
internal class PlaybackAccessException : IOException("Track is not available in the active library")

internal class DrivePlaybackAccess(
    private val dao: DriveDao,
    private val auth: GoogleDriveAuthorization,
    private val api: DriveApi,
) {
    private val mutex = Mutex()
    private var token: Pair<String, DriveToken>? = null

    suspend fun validate(spec: DataSpec): DriveAccount {
        if (PlaybackBoundary.blocked) throw PlaybackAccessException()
        val uri = spec.uri
        if (uri.scheme != "xurify" || uri.authority != "drive" || uri.pathSegments.size != 2)
            throw PlaybackAccessException()
        val (key, file) = uri.pathSegments
        val active = dao.active()?.takeIf { it.accountKey == key } ?: throw PlaybackAccessException()
        val track = dao.tracks(key).firstOrNull { it.fileId == file } ?: throw PlaybackAccessException()
        if (uri.getQueryParameter("revision") != track.revision.orEmpty() ||
            spec.key != playbackKey(key, file, track.revision) || PlaybackBoundary.blocked)
            throw PlaybackAccessException()
        return active
    }

    suspend fun tokenFor(spec: DataSpec, rejected: DriveToken? = null): DriveToken = mutex.withLock {
        val account = validate(spec)
        val cached = token?.takeIf { it.first == account.accountKey }?.second
        if (cached != null && cached !== rejected) return@withLock cached
        try {
            if (rejected != null) {
                token = null
                auth.clear(rejected)
            }
            val fresh = when (val grant = auth.request(account.email)) {
                is GoogleGrant.Ready -> grant.token
                is GoogleGrant.Consent -> throw PlaybackAuthorizationException()
            }
            api.identity(fresh).verifyAccount(account.email, account.accountKey)
            validate(spec)
            token = account.accountKey to fresh
            fresh
        } catch (e: DriveFailure) {
            if (e.issue == DriveIssue.Offline || e.issue == DriveIssue.Server || e.issue == DriveIssue.Throttled)
                throw IOException("Drive temporarily unavailable")
            throw PlaybackAuthorizationException()
        } catch (e: com.google.android.gms.common.api.ApiException) {
            throw PlaybackAuthorizationException()
        }
    }
}

@UnstableApi
internal fun driveSource(access: DrivePlaybackAccess, cache: SimpleCache): DataSource.Factory {
    val http = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
        .retryOnConnectionFailure(false).connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS).build()
    val upstream = DataSource.Factory {
        val delegate = OkHttpDataSource.Factory(http).createDataSource()
        object : DataSource by delegate {
            private var originalUri: Uri? = null
            override fun getUri(): Uri? = originalUri
            override fun open(dataSpec: DataSpec): Long {
                originalUri = dataSpec.uri
                fun openWith(token: DriveToken): Long {
                    val url = driveMediaUrl(dataSpec.uri.pathSegments[1])
                    val request = dataSpec.buildUpon().setUri(Uri.parse(url))
                        .setHttpRequestHeaders(mapOf("Authorization" to "Bearer ${token.value}"))
                        .build()
                    return delegate.open(request)
                }
                val token = runBlocking { withTimeout(30_000) { access.tokenFor(dataSpec) } }
                return try {
                    openWith(token)
                } catch (e: HttpDataSource.InvalidResponseCodeException) {
                    if (e.responseCode != 401) throw IOException("Drive media HTTP ${e.responseCode}")
                    delegate.close()
                    val fresh = runBlocking { withTimeout(30_000) { access.tokenFor(dataSpec, token) } }
                    try { openWith(fresh) } catch (second: HttpDataSource.InvalidResponseCodeException) {
                        if (second.responseCode == 401) throw PlaybackAuthorizationException()
                        throw IOException("Drive media HTTP ${second.responseCode}")
                    }
                } catch (_: IOException) {
                    throw IOException("Drive media connection failed")
                }
            }
        }
    }
    val cached = CacheDataSource.Factory().setCache(cache).setUpstreamDataSourceFactory(upstream)
    // Check account, current revision and membership even for a fully cached read.
    return ResolvingDataSource.Factory(cached) { spec ->
        runBlocking { withTimeout(10_000) { access.validate(spec) } }
        spec
    }
}
