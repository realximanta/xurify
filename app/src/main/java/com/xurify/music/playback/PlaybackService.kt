package com.xurify.music.playback

import android.app.PendingIntent
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.xurify.music.MainActivity
import com.xurify.music.drive.DriveApi
import com.xurify.music.drive.DriveLibraryDb
import com.xurify.music.drive.GoogleDriveAuthorization
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import android.os.SystemClock

internal const val STREAM_CACHE_BYTES = 128L * 1024 * 1024

@UnstableApi
class PlaybackService : MediaSessionService() {
    private lateinit var player: ExoPlayer
    private lateinit var cache: SimpleCache
    private var session: MediaSession? = null
    private val libraryScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var recordedMediaId: String? = null
    private var restoring = false
    private var sleepDeadline = 0L
    private var sleepAtEnd = false
    private val sleepCheck = object : Runnable {
        override fun run() {
            if (sleepDeadline > 0 && SystemClock.elapsedRealtime() >= sleepDeadline) {
                player.pause(); sleepDeadline = 0
            }
            handler.postDelayed(this, 500)
        }
    }
    private val handler = Handler(Looper.getMainLooper())
    private val save = object : Runnable {
        override fun run() {
            savePosition()
            saveQueue()
            handler.postDelayed(this, 5_000)
        }
    }

    override fun onCreate() {
        super.onCreate()
        val evictor = ConfigurableCacheEvictor { cacheLimit(this) }
        cache = SimpleCache(streamDirectory(this), evictor, StandaloneDatabaseProvider(this))
        val db = DriveLibraryDb.open(this)
        val library = db.library()
        val access = DrivePlaybackAccess(db.drive(), GoogleDriveAuthorization(this), DriveApi())
        player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(driveSource(access, cache, this))
                .setLoadErrorHandlingPolicy(object : DefaultLoadErrorHandlingPolicy(3) {
                    override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
                        val error = loadErrorInfo.exception
                        if (error is PlaybackAuthorizationException || error is PlaybackAccessException ||
                            (error is PlaybackHttpException && !error.retryable)) return C.TIME_UNSET
                        if (loadErrorInfo.errorCount > 3) return C.TIME_UNSET
                        return (error as? PlaybackHttpException)?.retryAfterMs ?: super.getRetryDelayMsFor(loadErrorInfo)
                    }
                }))
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true)
            .setHandleAudioBecomingNoisy(true)
            .build()
        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) { if (!isPlaying) savePosition() }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                if (!playWhenReady && sleepAtEnd && reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM) {
                    sleepAtEnd = false
                    player.setPauseAtEndOfMediaItems(false)
                }
            }

            override fun onEvents(player: Player, events: Player.Events) {
                if (PlaybackBoundary.blocked || restoring) return
                if (sleepAtEnd && player.playbackState == Player.STATE_ENDED) {
                    sleepAtEnd = false
                    this@PlaybackService.player.setPauseAtEndOfMediaItems(false)
                }
                if (events.contains(Player.EVENT_TIMELINE_CHANGED) ||
                    events.contains(Player.EVENT_MEDIA_ITEM_TRANSITION) ||
                    events.contains(Player.EVENT_PLAY_WHEN_READY_CHANGED) ||
                    events.contains(Player.EVENT_REPEAT_MODE_CHANGED) ||
                    events.contains(Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED)) saveQueue()
                val id = player.currentMediaItem?.mediaId ?: run { recordedMediaId = null; return }
                if (events.contains(Player.EVENT_MEDIA_ITEM_TRANSITION)) recordedMediaId = null
                val record = player.isPlaying && recordedMediaId != id
                val metadataChanged = events.contains(Player.EVENT_MEDIA_METADATA_CHANGED) || record
                if (!record && !metadataChanged) return
                val uri = Uri.parse(id)
                if (uri.scheme != "xurify" || uri.authority != "drive" || uri.pathSegments.size != 2) return
                val (key, file) = uri.pathSegments
                val revision = uri.getQueryParameter("revision").orEmpty()
                val metadata = player.mediaMetadata
                val artist = metadata.artist?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.take(512)
                val album = metadata.albumTitle?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.take(512)
                val generation = PlaybackBoundary.generation
                val time = System.currentTimeMillis()
                if (record) recordedMediaId = id
                libraryScope.launch {
                    if (PlaybackBoundary.blocked || generation != PlaybackBoundary.generation) return@launch
                    try {
                        if (record) library.played(key, file, revision, time)
                        if (metadataChanged) library.metadata(key, file, revision, artist, album)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        // Local history failure must not interrupt audio; never log private metadata.
                    }
                }
            }
            override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
                val id = oldPosition.mediaItem?.mediaId ?: return
                storePosition(id, if (reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION) 0 else oldPosition.positionMs)
            }
        })
        val activity = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        session = MediaSession.Builder(this, player).setSessionActivity(activity)
            .setCallback(object : MediaSession.Callback {
                override fun onAddMediaItems(session: MediaSession, controller: MediaSession.ControllerInfo,
                    mediaItems: List<MediaItem>): ListenableFuture<List<MediaItem>> {
                    if (controller.uid != Process.myUid() || PlaybackBoundary.blocked)
                        return Futures.immediateFuture(emptyList())
                    // MediaController can send items without LocalConfiguration across the session boundary.
                    val items = mediaItems.mapNotNull { item ->
                        val uri = Uri.parse(item.mediaId)
                        if (uri.scheme != "xurify" || uri.authority !in setOf("drive", "local") || uri.pathSegments.size != 2 ||
                            (uri.authority == "local" && uri.pathSegments[0] != LOCAL_ACCOUNT))
                            null
                        else item.buildUpon().setUri(uri).setCustomCacheKey(
                            playbackKey(uri.pathSegments[0], uri.pathSegments[1], uri.getQueryParameter("revision"))
                        ).build()
                    }
                    return Futures.immediateFuture(items)
                }

                override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult {
                    if (controller.uid == Process.myUid()) return super.onConnect(session, controller)
                    if (!controller.isTrusted) return MediaSession.ConnectionResult.reject()
                    // System controls can operate the existing queue, but cannot supply media URLs.
                    val commands = MediaSession.ConnectionResult.DEFAULT_PLAYER_COMMANDS.buildUpon()
                        .remove(Player.COMMAND_CHANGE_MEDIA_ITEMS).remove(Player.COMMAND_SET_MEDIA_ITEM).build()
                    return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                        .setAvailablePlayerCommands(commands).build()
                }
            }).build()
        PlaybackBoundary.onBlock = {
            access.clear()
            recordedMediaId = null
            savePosition()
            sleepAtEnd = false
            sleepDeadline = 0
            player.setPauseAtEndOfMediaItems(false)
            player.stop()
            player.clearMediaItems()
        }
        PlaybackBoundary.onAllow = { restoreQueue(db) }
        PlaybackBoundary.onClearCache = {
            cache.keys.toList().forEach { cache.removeResource(it) }
            check(cache.cacheSpace == 0L)
        }
        PlaybackBoundary.onTrimCache = { evictor.trim(cache) }
        PlaybackBoundary.onCacheUsage = { cache.cacheSpace }
        PlaybackBoundary.onSleep = { minutes, end ->
            sleepAtEnd = end
            player.setPauseAtEndOfMediaItems(end)
            sleepDeadline = if (minutes > 0) SystemClock.elapsedRealtime() + minutes * 60_000L else 0
        }
        handler.post(save)
        handler.post(sleepCheck)
        restoreQueue(db)
    }

    private fun queuePrefs() = getSharedPreferences("playback-queue", MODE_PRIVATE)

    private fun saveQueue() {
        if (PlaybackBoundary.blocked || restoring || player.mediaItemCount == 0) return
        val current = player.currentMediaItem ?: return
        val uri = Uri.parse(current.mediaId)
        val key = uri.pathSegments.firstOrNull() ?: return
        val ids = JSONArray()
        for (i in 0 until player.mediaItemCount) ids.put(player.getMediaItemAt(i).mediaId)
        val snapshot = JSONObject().put("items", ids).put("current", current.mediaId)
            .put("position", player.currentPosition.coerceAtLeast(0))
            .put("shuffle", player.shuffleModeEnabled).put("repeat", player.repeatMode)
        queuePrefs().edit().putString("last-source", if (key == LOCAL_ACCOUNT) "local" else "drive")
            .putString(playbackKey(key, "queue", null), snapshot.toString()).apply()
    }

    private fun restoreQueue(db: DriveLibraryDb) {
        val generation = PlaybackBoundary.generation
        libraryScope.launch {
            try {
                val local = queuePrefs().getString("last-source", "drive") == "local"
                val key = if (local) LOCAL_ACCOUNT else db.drive().active()?.accountKey ?: return@launch
                val raw = queuePrefs().getString(playbackKey(key, "queue", null), null) ?: return@launch
                val snapshot = JSONObject(raw)
                val tracks = if (local) kotlinx.coroutines.withContext(Dispatchers.IO) { LocalMusic.tracks(this@PlaybackService) }
                    else db.drive().tracks(key)
                val available = tracks.map { it.mediaItem() }.associateBy { it.mediaId }
                val ids = snapshot.getJSONArray("items")
                val items = (0 until ids.length()).mapNotNull { available[ids.getString(it)] }
                val index = items.indexOfFirst { it.mediaId == snapshot.getString("current") }
                if (index < 0 || player.mediaItemCount != 0 || PlaybackBoundary.blocked ||
                    generation != PlaybackBoundary.generation || (!local && db.drive().active()?.accountKey != key)) return@launch
                restoring = true
                try {
                    player.playWhenReady = false
                    player.setMediaItems(items, index, snapshot.optLong("position").coerceAtLeast(0))
                    player.shuffleModeEnabled = snapshot.optBoolean("shuffle")
                    player.repeatMode = snapshot.optInt("repeat").coerceIn(Player.REPEAT_MODE_OFF, Player.REPEAT_MODE_ALL)
                    // Do not prepare or contact Drive until a deliberate play request.
                } finally { restoring = false }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { /* corrupt snapshot is ignored */ }
        }
    }

    private fun storePosition(id: String, position: Long) {
        getSharedPreferences("playback-resume", MODE_PRIVATE).edit()
            .putLong(playbackKey(id, "", null), position.coerceAtLeast(0)).apply()
    }

    private fun savePosition() {
        val item = player.currentMediaItem ?: return
        storePosition(item.mediaId, if (player.playbackState == Player.STATE_ENDED) 0 else player.currentPosition)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onDestroy() {
        PlaybackBoundary.onBlock = null
        PlaybackBoundary.onAllow = null
        PlaybackBoundary.onSleep = null
        PlaybackBoundary.onClearCache = null
        PlaybackBoundary.onTrimCache = null
        PlaybackBoundary.onCacheUsage = null
        handler.removeCallbacks(sleepCheck)
        saveQueue()
        libraryScope.cancel()
        handler.removeCallbacks(save)
        savePosition()
        session?.release()
        player.release()
        cache.release()
        super.onDestroy()
    }
}
