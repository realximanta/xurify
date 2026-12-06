@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
package com.xurify.music.playback

import android.content.Context
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheEvictor
import androidx.media3.datasource.cache.CacheSpan
import androidx.media3.datasource.cache.SimpleCache
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

internal fun cacheLimit(context: Context): Long =
    OfflineDownloads.settings(context).getLong("cacheBytes", STREAM_CACHE_BYTES).coerceIn(16L * 1024 * 1024, 2048L * 1024 * 1024)

internal class ConfigurableCacheEvictor(private val limit: () -> Long) : CacheEvictor {
    override fun requiresCacheSpanTouches() = true
    override fun onCacheInitialized() = Unit
    override fun onStartFile(cache: Cache, key: String, position: Long, length: Long) = trim(cache, length.coerceAtLeast(0))
    override fun onSpanAdded(cache: Cache, span: CacheSpan) = trim(cache)
    override fun onSpanRemoved(cache: Cache, span: CacheSpan) = Unit
    override fun onSpanTouched(cache: Cache, oldSpan: CacheSpan, newSpan: CacheSpan) = Unit

    fun trim(cache: Cache, incoming: Long = 0) {
        val maximum = (limit() - incoming).coerceAtLeast(0)
        if (cache.cacheSpace <= maximum) return
        val oldest = cache.keys.flatMap { cache.getCachedSpans(it) }
            .sortedWith(compareBy<CacheSpan> { it.lastTouchTimestamp }.thenBy { it.key }.thenBy { it.position })
        for (span in oldest) {
            if (cache.cacheSpace <= maximum) break
            cache.removeSpan(span)
        }
    }
}

internal fun streamDirectory(context: Context) = File(context.cacheDir, "drive-stream-v1")

internal fun streamUsage(context: Context): Long =
    PlaybackBoundary.onCacheUsage?.invoke() ?: streamDirectory(context).walkTopDown()
        .filter { it.isFile && it.name.endsWith(".exo") }.sumOf { it.length() }

// Called with the main-thread account boundary closed. Never allow new sources
// until Media3 has closed every previous read/cache writer.
internal suspend fun clearStreamingCache(context: Context) {
    check(PlaybackBoundary.blocked)
    withTimeout(40_000) { while (!PlaybackBoundary.idle()) delay(50) }
    val live = PlaybackBoundary.onClearCache
    if (live != null) {
        // Service owns the cache; removal is synchronous and no readers are active.
        withContext(Dispatchers.IO) { live() }
    } else {
        withContext(Dispatchers.IO) {
            val dir = streamDirectory(context)
            SimpleCache.delete(dir, StandaloneDatabaseProvider(context))
            check(!dir.exists() || dir.walkTopDown().none { it.isFile && it.name.endsWith(".exo") })
        }
    }
    check(withContext(Dispatchers.IO) { streamUsage(context) } == 0L)
}
