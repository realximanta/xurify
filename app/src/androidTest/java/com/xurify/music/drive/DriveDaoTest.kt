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
