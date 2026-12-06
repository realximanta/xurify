@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.xurify.music.playback

import android.net.Uri
import android.content.Context
import androidx.media3.datasource.FileDataSource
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
import kotlinx.coroutines.TimeoutCancellationException
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

// All calls to block/allow originate on the main thread, before account mutation.
internal object PlaybackBoundary {
    @Volatile var blocked = false
        private set
    @Volatile var generation = 0L
        private set
    @Volatile var accountBlocked = false
        private set
    @Volatile var accountGeneration = 0L
        private set
    private val gate = Any()
    private var readers = 0
    var onBlock: (() -> Unit)? = null
    var onAllow: (() -> Unit)? = null
    var onSleep: ((Int, Boolean) -> Unit)? = null
    var onClearCache: (() -> Unit)? = null
    var onTrimCache: (() -> Unit)? = null
    var onCacheUsage: (() -> Long)? = null
    fun block(accountChange: Boolean = true) {
        synchronized(gate) {
            blocked = true
            generation++
            if (accountChange) { accountBlocked = true; accountGeneration++ }
        }
        onBlock?.invoke()
    }
    fun allow(expectedGeneration: Long? = null) {
        val changed = synchronized(gate) {
            if (expectedGeneration != null && expectedGeneration != generation) return@synchronized false
            val wasBlocked = blocked
            blocked = false
            accountBlocked = false
            wasBlocked
        }
        if (changed) onAllow?.invoke()
    }
    fun beginRead(): Long = synchronized(gate) {
        if (blocked) throw PlaybackAccessException()
        readers++
        generation
    }
    fun endRead() = synchronized(gate) { check(readers > 0); readers-- }
    fun idle(): Boolean = synchronized(gate) { readers == 0 }
}

internal fun playbackKey(account: String, file: String, revision: String?): String {
    val input = listOf(account, file, revision.orEmpty()).joinToString("") { "${it.length}:$it" }
    return MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }
}

internal fun driveMediaUrl(file: String): String {
    require(file.isNotBlank() && file != "." && file != "..") { "Invalid Drive file identifier" }
    return "https://www.googleapis.com/drive/v3/files/"
        .toHttpUrl().newBuilder().addPathSegment(file).addQueryParameter("alt", "media").build().toString()
}

internal fun DriveTrack.mediaItem(): MediaItem {
    val uri = Uri.Builder().scheme("xurify").authority(if (accountKey == LOCAL_ACCOUNT) "local" else "drive")
        .appendPath(accountKey).appendPath(fileId).appendQueryParameter("revision", revision.orEmpty()).build()
    return MediaItem.Builder().setMediaId(uri.toString()).setUri(uri)
        .setCustomCacheKey(playbackKey(accountKey, fileId, revision))
        .setMediaMetadata(MediaMetadata.Builder().setTitle(title).setArtist(artist).setAlbumTitle(album).build()).build()
}

internal class PlaybackAuthorizationException : IOException("Reconnect Google Drive to resume playback")
internal class PlaybackAccessException : IOException("Track is not available in the active library")
internal class PlaybackHttpException(val status: Int, val retryable: Boolean, val retryAfterMs: Long?) : IOException("Drive media HTTP $status")

@UnstableApi
private fun HttpDataSource.InvalidResponseCodeException.safeFailure(): IOException {
    val reason = if (responseCode == 403) responseBody.take(8192).toByteArray().toString(Charsets.UTF_8) else ""
    val retryable = responseCode == 429 || responseCode in 500..599 ||
        (responseCode == 403 && ("rateLimitExceeded" in reason || "userRateLimitExceeded" in reason))
    val retryAfter = headerFields.entries.firstOrNull { it.key.equals("Retry-After", true) }?.value?.firstOrNull()
        ?.toLongOrNull()?.coerceIn(0, 15)?.times(1000)
    return PlaybackHttpException(responseCode, retryable, retryAfter)
}

internal class DrivePlaybackAccess(
    private val dao: DriveDao,
    private val auth: GoogleDriveAuthorization,
    private val api: DriveApi,
    private val forDownload: Boolean = false,
    private val erasing: (String) -> Boolean = { false },
) {
    private val mutex = Mutex()
    @Volatile private var token: Pair<String, DriveToken>? = null
    private var generation = -1L
    private fun blocked() = if (forDownload) PlaybackBoundary.accountBlocked else PlaybackBoundary.blocked
    private fun currentGeneration() = if (forDownload) PlaybackBoundary.accountGeneration else PlaybackBoundary.generation
    fun clear() { token = null }

    suspend fun validate(spec: DataSpec): DriveAccount {
        if (blocked()) throw PlaybackAccessException()
        val openedGeneration = currentGeneration()
        val uri = spec.uri
        if (uri.scheme != "xurify" || uri.authority != "drive" || uri.pathSegments.size != 2)
            throw PlaybackAccessException()
        val (key, file) = uri.pathSegments
        if (file.isBlank() || file == "." || file == ".." || erasing(key)) throw PlaybackAccessException()
        val active = dao.active()?.takeIf { it.accountKey == key } ?: throw PlaybackAccessException()
        val track = dao.track(key, file) ?: throw PlaybackAccessException()
        if (uri.getQueryParameter("revision") != track.revision.orEmpty() ||
            spec.key != playbackKey(key, file, track.revision) || blocked() || erasing(key) ||
            openedGeneration != currentGeneration())
            throw PlaybackAccessException()
        return active
    }

    suspend fun trackFor(spec: DataSpec): DriveTrack {
        val account = validate(spec)
        return dao.track(account.accountKey, spec.uri.pathSegments[1]) ?: throw PlaybackAccessException()
    }

    suspend fun tokenFor(spec: DataSpec, rejected: DriveToken? = null): DriveToken = mutex.withLock {
        val account = validate(spec)
        val currentGeneration = currentGeneration()
        if (generation != currentGeneration) { token = null; generation = currentGeneration }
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
            if (currentGeneration != currentGeneration()) throw PlaybackAccessException()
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
internal fun driveSource(access: DrivePlaybackAccess, cache: SimpleCache, context: Context? = null): DataSource.Factory {
    val http = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
        .retryOnConnectionFailure(false).connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS).build()
    val upstream = DataSource.Factory {
        val delegate = OkHttpDataSource.Factory(http).createDataSource()
        object : DataSource by delegate {
            private var originalUri: Uri? = null
            override fun getUri(): Uri? = originalUri
            override fun read(buffer: ByteArray, offset: Int, length: Int): Int = try {
                delegate.read(buffer, offset, length)
            } catch (_: IOException) { throw IOException("Drive media read failed") }
            override fun open(dataSpec: DataSpec): Long {
                originalUri = dataSpec.uri
                fun openWith(token: DriveToken): Long {
                    val url = driveMediaUrl(dataSpec.uri.pathSegments[1])
                    val request = dataSpec.buildUpon().setUri(Uri.parse(url))
                        .setHttpRequestHeaders(mapOf("Authorization" to "Bearer ${token.value}"))
                        .build()
                    return delegate.open(request)
                }
                val token = blockingAccess(30_000) { access.tokenFor(dataSpec) }
                return try {
                    openWith(token)
                } catch (e: HttpDataSource.InvalidResponseCodeException) {
                    if (e.responseCode != 401) throw e.safeFailure()
                    delegate.close()
                    val fresh = blockingAccess(30_000) { access.tokenFor(dataSpec, token) }
                    try { openWith(fresh) } catch (second: HttpDataSource.InvalidResponseCodeException) {
                        if (second.responseCode == 401) throw PlaybackAuthorizationException()
                        throw second.safeFailure()
                    } catch (_: IOException) { throw IOException("Drive media connection failed") }
                } catch (_: IOException) {
                    throw IOException("Drive media connection failed")
                }
            }
        }
    }
    val cached = CacheDataSource.Factory().setCache(cache).setUpstreamDataSourceFactory(upstream)
    // Check account, current revision and membership even for a fully cached read.
    val guardedCache = ResolvingDataSource.Factory(cached) { spec ->
        blockingAccess(10_000) { access.validate(spec) }
        spec
    }
    if (context == null) return guardedCache
    return DataSource.Factory {
        val fallback = guardedCache.createDataSource()
        val local = FileDataSource()
        object : DataSource by fallback {
            private var delegate: DataSource = fallback
            override fun addTransferListener(transferListener: androidx.media3.datasource.TransferListener) {
                fallback.addTransferListener(transferListener)
                local.addTransferListener(transferListener)
            }
            private var lease: Long? = null
            override fun open(dataSpec: DataSpec): Long {
                lease = PlaybackBoundary.beginRead()
                try {
                val uri = dataSpec.uri
                val file = if (uri.scheme == "xurify" && uri.authority == "local") {
                    if (uri.pathSegments.size != 2 || uri.pathSegments[0] != LOCAL_ACCOUNT ||
                        uri.pathSegments[1] != uri.getQueryParameter("revision") ||
                        dataSpec.key != playbackKey(LOCAL_ACCOUNT, uri.pathSegments[1], uri.pathSegments[1]))
                        throw PlaybackAccessException()
                    LocalMusic.file(context, uri.pathSegments[1]) ?: throw PlaybackAccessException()
                } else {
                    val track = blockingAccess(10_000) { access.trackFor(dataSpec) }
                    OfflineDownloads.verifiedForPlayback(context, track)
                }
                if (PlaybackBoundary.blocked || lease != PlaybackBoundary.generation) throw PlaybackAccessException()
                delegate = if (file != null) local else fallback
                return delegate.open(if (file != null) dataSpec.buildUpon().setUri(Uri.fromFile(file)).build() else dataSpec)
                } catch (e: Throwable) {
                    try { close() } catch (_: Exception) { /* preserve original failure */ }
                    throw e
                }
            }
            override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                if (PlaybackBoundary.blocked || lease != PlaybackBoundary.generation) throw PlaybackAccessException()
                return delegate.read(buffer, offset, length)
            }
            override fun getUri(): Uri? = delegate.uri
            override fun getResponseHeaders(): Map<String, List<String>> = delegate.responseHeaders
            override fun close() {
                if (lease == null) return
                try { delegate.close() } finally { lease = null; PlaybackBoundary.endRead() }
            }
        }
    }
}

private fun <T> blockingAccess(timeout: Long, block: suspend () -> T): T = try {
    runBlocking { withTimeout(timeout) { block() } }
} catch (_: TimeoutCancellationException) {
    throw IOException("Drive authorization timed out")
} catch (_: InterruptedException) {
    Thread.currentThread().interrupt()
    throw IOException("Drive request interrupted")
}
