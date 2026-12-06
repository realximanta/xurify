package com.xurify.music.playback

import android.content.Context
import android.net.Uri
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.cache.SimpleCache
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xurify.music.drive.*
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
@androidx.annotation.OptIn(UnstableApi::class)
class OfflinePersistenceTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private fun register(track: DriveTrack): UUID {
        val job = UUID.randomUUID()
        val key = playbackKey(track.accountKey, track.fileId, track.revision)
        assertTrue(context.getSharedPreferences("offline-jobs", Context.MODE_PRIVATE).edit()
            .putString("$key.job", job.toString())
            .putString("$key.owner", "offline-" + playbackKey(track.accountKey, "", null))
            .putString("$key.state", "Queued").commit())
        return job
    }

    @Test fun atomicPublicationCancellationAndOfflineReadsAreAccountScoped() = runBlocking {
        val accountA = "test-" + UUID.randomUUID()
        val accountB = "test-" + UUID.randomUUID()
        val bytes = byteArrayOf(1, 2, 3, 4)
        val a = DriveTrack(accountA, "same", "Fixture", "audio/mpeg", 4, "v1")
        val b = a.copy(accountKey = accountB)
        val db = Room.inMemoryDatabaseBuilder(context, DriveLibraryDb::class.java).build()
        val cacheDir = File(context.cacheDir, "offline-test-" + UUID.randomUUID())
        val cache = SimpleCache(cacheDir, ConfigurableCacheEvictor { 1024L }, StandaloneDatabaseProvider(context))
        try {
            db.drive().activate(DriveIdentity(accountA, "a@example.test"))
            db.drive().replace(accountA, DriveFolder("root", "Fixture"), listOf(a), 1)
            val cancelled = register(a)
            val partial = OfflineDownloads.openPartial(context, a, cancelled)
            partial.second.use { it.write(bytes.copyOf(2)) }
            assertNull(OfflineDownloads.valid(context, a))
            assertFalse(OfflineDownloads.publish(context, a, cancelled, partial.first))
            OfflineDownloads.cancel(context, a)
            assertFalse(OfflineDownloads.current(context, a, cancelled))
            assertFalse(OfflineDownloads.publish(context, a, cancelled, partial.first))
            val job = register(a)
            val complete = OfflineDownloads.openPartial(context, a, job)
            complete.second.use { it.write(bytes); it.fd.sync() }
            assertTrue(OfflineDownloads.publish(context, a, job, complete.first))
            assertArrayEquals(bytes, OfflineDownloads.valid(context, a)!!.readBytes())
            assertNull(OfflineDownloads.valid(context, b))
            val api = DriveApi(OkHttpClient.Builder().addInterceptor { error("Network must not be used for downloaded playback") }.build())
            val source = driveSource(DrivePlaybackAccess(db.drive(), GoogleDriveAuthorization(context), api), cache, context).createDataSource()
            val spec = DataSpec.Builder().setUri(Uri.parse(a.mediaItem().mediaId))
                .setKey(playbackKey(a.accountKey, a.fileId, a.revision)).build()
            try {
                assertEquals(4L, source.open(spec))
                val received = ByteArray(4)
                assertEquals(4, source.read(received, 0, 4))
                assertArrayEquals(bytes, received)
            } finally { source.close() }
            db.drive().activate(DriveIdentity(accountB, "b@example.test"))
            db.drive().replace(accountB, DriveFolder("root", "Other"), listOf(b), 2)
            assertTrue(runCatching { source.open(spec) }.exceptionOrNull() is PlaybackAccessException)
            source.close()
            val other = register(b)
            val otherPartial = OfflineDownloads.openPartial(context, b, other)
            otherPartial.second.use { it.write(bytes); it.fd.sync() }
            assertTrue(OfflineDownloads.publish(context, b, other, otherPartial.first))
            OfflineDownloads.stopAccount(context, accountA, true)
            assertNull(OfflineDownloads.valid(context, a))
            assertEquals(0L, OfflineDownloads.usage(context, accountA))
            assertNotNull(OfflineDownloads.valid(context, b))
            assertFalse(OfflineDownloads.publish(context, a, job, complete.first))
        } finally {
            OfflineDownloads.stopAccount(context, accountA, true)
            OfflineDownloads.stopAccount(context, accountB, true)
            cache.release()
            cacheDir.deleteRecursively()
            db.close()
        }
    }

    @Test fun resumeDeletionCoversRemovedRevisionsAndPreservesOtherAccounts() {
        val accountA = "resume-" + UUID.randomUUID()
        val accountB = "resume-" + UUID.randomUUID()
        val a = DriveTrack(accountA, "removed", "Fixture", "audio/mpeg", 4, "old").mediaItem().mediaId
        val b = DriveTrack(accountB, "same", "Other", "audio/mpeg", 4, "new").mediaItem().mediaId
        val prefs = context.getSharedPreferences("playback-resume", Context.MODE_PRIVATE)
        val legacy = playbackKey(a, "", null)
        try {
            ResumePositions.write(context, a, 123)
            ResumePositions.write(context, b, 456)
            assertTrue(prefs.edit().putLong(legacy, 789).commit())
            assertEquals(123L, ResumePositions.read(context, a))
            ResumePositions.erase(context, accountA)
            assertEquals(0L, ResumePositions.read(context, a))
            assertFalse(prefs.contains(legacy))
            assertEquals(456L, ResumePositions.read(context, b))
        } finally {
            ResumePositions.erase(context, accountA)
            ResumePositions.erase(context, accountB)
        }
    }

    @Test fun deletionJournalInvalidatesWorkerBeforeAndAfterCleanup() {
        val key = "erase-" + UUID.randomUUID()
        val track = DriveTrack(key, "same", "Fixture", "audio/mpeg", 4, "v1")
        val job = register(track)
        val partial = OfflineDownloads.openPartial(context, track, job)
        partial.second.use { it.write(byteArrayOf(1, 2, 3, 4)) }
        try {
            assertTrue(OfflineDownloads.current(context, track, job))
            AccountErasure.begin(context, key, "fixture@example.test")
            assertEquals(key, AccountErasure.pending(context)?.key)
            assertFalse(OfflineDownloads.current(context, track, job))
            assertFalse(OfflineDownloads.publish(context, track, job, partial.first))
            OfflineDownloads.stopAccount(context, key, true)
            assertFalse(partial.first.exists())
            AccountErasure.complete(context, key)
            assertNull(AccountErasure.pending(context))
            assertFalse(OfflineDownloads.current(context, track, job))
        } finally {
            OfflineDownloads.stopAccount(context, key, true)
            if (AccountErasure.isPending(context, key)) AccountErasure.complete(context, key)
        }
    }

    @Test fun sameSizeCorruptDownloadIsNotOpened() {
        val key = "corrupt-" + UUID.randomUUID()
        val track = DriveTrack(key, "same", "Fixture", "audio/mpeg", 4, "v1")
        val job = register(track)
        try {
            val part = OfflineDownloads.openPartial(context, track, job)
            part.second.use { it.write(byteArrayOf(1, 2, 3, 4)) }
            assertTrue(OfflineDownloads.publish(context, track, job, part.first))
            val file = checkNotNull(OfflineDownloads.verifiedForPlayback(context, track))
            file.writeBytes(byteArrayOf(5, 6, 7, 8))
            assertNotNull(OfflineDownloads.valid(context, track)) // length alone is insufficient
            assertNull(OfflineDownloads.verifiedForPlayback(context, track))
            assertEquals("Failed", OfflineDownloads.status(context, track).state)
            assertFalse(file.exists())
        } finally { OfflineDownloads.stopAccount(context, key, true) }
    }

    @Test fun cacheEvictsSpansWhenConfiguredLimitShrinks() {
        var limit = 16L
        val evictor = ConfigurableCacheEvictor { limit }
        val folder = File(context.cacheDir, "cache-test-" + UUID.randomUUID())
        val cache = SimpleCache(folder, evictor, StandaloneDatabaseProvider(context))
        try {
            fun write(key: String) {
                val hole = cache.startReadWrite(key, 0, 8)
                try {
                    val file = cache.startFile(key, 0, 8)
                    file.writeBytes(ByteArray(8) { 1 })
                    cache.commitFile(file, 8)
                } finally { cache.releaseHoleSpan(hole) }
            }
            write("first"); write("second")
            assertEquals(16L, cache.cacheSpace)
            limit = 8
            evictor.trim(cache)
            assertEquals(8L, cache.cacheSpace)
            write("third")
            assertTrue(cache.cacheSpace <= limit)
        } finally { cache.release(); folder.deleteRecursively() }
    }
}
