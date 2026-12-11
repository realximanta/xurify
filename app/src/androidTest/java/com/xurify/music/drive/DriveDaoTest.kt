package com.xurify.music.drive

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DriveDaoTest {
    @Test
    fun folderSnapshotsSurviveFailedScanAndRejectOldRootOrAccount() = runBlocking {
        val storage = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext<Context>(), DriveLibraryDb::class.java,
        ).build()
        try {
            val dao = storage.drive()
            val root = DriveFolder("root", "Root")
            dao.activate(DriveIdentity("a", "a@example.test"))
            val track = DriveTrack("a", "track", "Fixture song", "audio/mpeg", null, "r",
                folderId = "f1", folderName = "Old")
            dao.replace("a", root, listOf(track), 1L)
            val scanner = DriveScanner(object : DriveDirectory {
                override suspend fun page(parent: String, next: String?, foldersOnly: Boolean): DrivePage {
                    if (next != null) throw DriveFailure(DriveIssue.Offline)
                    return DrivePage(listOf(DriveFile("new", "New.mp3", "audio/mpeg", true, "r", null, false)), "next")
                }
            })
            val failed = runCatching {
                dao.replaceIfRoot("a", root.id, root, scanner.scanTracks("a", root), 2L)
            }.exceptionOrNull()
            assertEquals(DriveIssue.Offline, (failed as DriveFailure).issue)
            assertEquals("Old", folderAlbums("a", dao.tracks("a")).single().name)
            dao.replaceIfRoot("a", root.id, root, listOf(track.copy(folderName = "Renamed")), 3L)
            assertEquals("Renamed", folderAlbums("a", dao.tracks("a")).single().name)
            dao.replaceIfRoot("a", root.id, root, listOf(track.copy(folderId = "f2", folderName = "Moved")), 4L)
            assertEquals("f2", folderAlbums("a", dao.tracks("a")).single().folderId)
            val newRoot = DriveFolder("new-root", "New root")
            dao.replaceIfRoot("a", root.id, newRoot, emptyList(), 5L)
            assertTrue(folderAlbums("a", dao.tracks("a")).isEmpty())
            assertTrue(runCatching { dao.replaceIfRoot("a", root.id, root, listOf(track), 6L) }.exceptionOrNull() is DriveFailure)
            dao.removeAccount("a")
            assertTrue(runCatching { dao.replaceIfRoot("a", newRoot.id, newRoot, listOf(track), 7L) }.exceptionOrNull() is DriveFailure)
            assertTrue(dao.tracks("a").isEmpty())
        } finally { storage.close() }
    }

    @Test
    fun switchingAndDisconnectingNeverMixAccountPartitions() = runBlocking {
        val storage = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext<Context>(), DriveLibraryDb::class.java,
        ).build()
        try {
            val dao = storage.drive()
            val root = DriveFolder("root-id", "Folder fixture")
            val first = DriveIdentity("a", "a@example.test")
            val second = DriveIdentity("b", "b@example.test")
            val firstTrack = DriveTrack("a", "same-id", "সুৰ", "audio/mpeg", null, null)
            val secondTrack = firstTrack.copy(accountKey = "b", title = "संगीत")
            dao.activate(first)
            dao.replace("a", root, listOf(firstTrack), 1L)
            dao.activate(second)
            assertTrue(dao.tracks("b").isEmpty())
            dao.replace("b", root, listOf(secondTrack), 2L)
            val rejected = runCatching { dao.replace("a", root, emptyList(), 3L) }.exceptionOrNull()
            assertEquals(DriveIssue.WrongAccount, (rejected as DriveFailure).issue)
            assertEquals(listOf(firstTrack), dao.tracks("a"))
            assertEquals(listOf(secondTrack), dao.tracks("b"))
            dao.removeAccount("b")
            assertNull(dao.active())
            assertTrue(dao.tracks("b").isEmpty())
            assertEquals(first.key, dao.activate(first).accountKey)
            assertEquals(listOf(firstTrack), dao.tracks("a"))
        } finally {
            storage.close()
        }
    }
}
