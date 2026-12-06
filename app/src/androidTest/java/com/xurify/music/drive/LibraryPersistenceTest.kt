package com.xurify.music.drive

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class LibraryPersistenceTest {
    @Test
    fun migrationAndPersistentCollectionsRemainAccountScoped() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "m4-test-${UUID.randomUUID()}.db"
        context.openOrCreateDatabase(name, Context.MODE_PRIVATE, null).use { v1 ->
            v1.execSQL("CREATE TABLE drive_accounts (accountKey TEXT NOT NULL PRIMARY KEY, email TEXT NOT NULL, rootId TEXT, rootName TEXT, lastSyncMillis INTEGER)")
            v1.execSQL("CREATE TABLE drive_tracks (accountKey TEXT NOT NULL, fileId TEXT NOT NULL, title TEXT NOT NULL, mime TEXT NOT NULL, bytes INTEGER, revision TEXT, PRIMARY KEY(accountKey,fileId), FOREIGN KEY(accountKey) REFERENCES drive_accounts(accountKey) ON DELETE CASCADE)")
            v1.execSQL("CREATE INDEX index_drive_tracks_accountKey_title ON drive_tracks(accountKey,title)")
            v1.execSQL("CREATE TABLE drive_active (slot INTEGER NOT NULL PRIMARY KEY, accountKey TEXT NOT NULL, FOREIGN KEY(accountKey) REFERENCES drive_accounts(accountKey) ON DELETE CASCADE)")
            v1.execSQL("CREATE INDEX index_drive_active_accountKey ON drive_active(accountKey)")
            v1.execSQL("INSERT INTO drive_accounts(accountKey,email,rootId,rootName,lastSyncMillis) VALUES('a','a@example.test','root','Fixture',123)")
            v1.execSQL("INSERT INTO drive_active VALUES(0,'a')")
            v1.execSQL("INSERT INTO drive_tracks(accountKey,fileId,title,mime,bytes,revision) VALUES('a','1','সুৰ','audio/mpeg',4096,'r')")
            v1.version = 1
        }
        fun open() = Room.databaseBuilder(context, DriveLibraryDb::class.java, name)
            .addMigrations(DriveLibraryDb.MIGRATION_1_2).build()
        try {
            val firstDb = open()
            try {
                val db = firstDb
                val drive = db.drive()
                val library = db.library()
                val original = drive.tracks("a").single()
                assertEquals("সুৰ", original.title)
                assertEquals("a", original.accountKey)
                assertEquals("1", original.fileId)
                assertEquals("audio/mpeg", original.mime)
                assertEquals(4096L, original.bytes)
                assertEquals("r", original.revision)
                assertNull(original.artist)
                assertNull(original.album)
                assertEquals(DriveAccount("a", "a@example.test", "root", "Fixture", 123L), drive.active())
                assertEquals(2, db.openHelper.readableDatabase.version)
                val second = original.copy(fileId = "2", title = "संगीत")
                drive.replace("a", DriveFolder("root", "Fixture"), listOf(original, second), 2)
                library.createWithTrack("a", "p", "Mix", "1")
                library.add("a", "p", "2")
                library.add("a", "p", "2")
                library.move("a", "p", "2", -1)
                library.rename("a", "p", "Renamed")
                library.toggleFavourite("a", "1")
                library.played("a", "1", "r", 10)
                library.metadata("a", "1", "r", "Artist", "Album")
                drive.replace("a", DriveFolder("root", "Fixture"), listOf(original, second), 3)
                assertEquals("Artist", drive.track("a", "1")?.artist)
                drive.activate(DriveIdentity("b", "b@example.test"))
                drive.replace("b", DriveFolder("root", "Other"), listOf(original.copy(accountKey = "b")), 4)
                val other = library.observe("b").first()
                assertTrue(other.playlists.isEmpty() && other.favourites.isEmpty() && other.history.isEmpty())
                assertTrue(runCatching { library.toggleFavourite("a", "1") }.exceptionOrNull() is DriveFailure)
                library.played("a", "1", "r", 20)
                library.createWithTrack("b", "p", "Other mix", "1")
                library.toggleFavourite("b", "1")
                drive.activate(DriveIdentity("a", "a@example.test"))
            } finally { firstDb.close() }
            val secondDb = open()
            try {
                val db = secondDb
                val library = db.library()
                val snapshot = library.observe("a").first()
                assertEquals("Renamed", snapshot.playlists.single().name)
                assertEquals(listOf("2", "1"), snapshot.playlistTracks("p").map { it.fileId })
                assertEquals(setOf("1"), snapshot.favourites)
                assertEquals(1, snapshot.history.size)
                library.clearHistory("a")
                library.remove("a", "p", "2")
                assertEquals(listOf("1"), library.observe("a").first().playlistTracks("p").map { it.fileId })
                library.delete("a", "p")
                assertTrue(library.observe("a").first().entries.isEmpty())
                assertTrue(library.observe("a").first().history.isEmpty())
                assertEquals("Other mix", library.observe("b").first().playlists.single().name)
                db.drive().removeAccount("a")
                assertTrue(library.observe("a").first().favourites.isEmpty())
                assertEquals(setOf("1"), library.observe("b").first().favourites)
            } finally { secondDb.close() }
        } finally {
            context.deleteDatabase(name)
        }
    }
}
