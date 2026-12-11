package com.xurify.music.drive

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class FolderAlbumsTest {
    @Test
    fun folderIdentityIsAccountScopedAndNeverUsesEmbeddedTags() {
        val first = DriveTrack("a", "1", "One", "audio/mpeg", null, null,
            album = "Tag", folderId = "f1", folderName = "সুৰ", folderParentPath = "Root / A")
        val second = first.copy(fileId = "2", folderId = "f2", folderParentPath = "Root / B")
        val old = first.copy(fileId = "3", folderId = null, folderName = null)
        val other = first.copy(accountKey = "b", fileId = "4")
        val albums = folderAlbums("a", listOf(first, second, old, other))
        assertEquals(listOf("f1", "f2"), albums.map { it.folderId })
        assertEquals(listOf("সুৰ", "সুৰ"), albums.map { it.name })
        assertEquals(listOf("1", "2"), albums.flatMap { it.tracks }.map { it.fileId })
        assertEquals("Renamed", folderAlbums("a", listOf(first.copy(folderName = "Renamed"))).single().name)
        assertEquals("f2", folderAlbums("a", listOf(first.copy(folderId = "f2"))).single().folderId)
        assertTrue(folderAlbums("a", emptyList()).isEmpty())
    }

    @Test
    fun duplicatePathsUseStableOrdinalsInsteadOfVisibleIds() {
        val one = DriveTrack("a", "1", "One", "audio/mpeg", null, null,
            folderId = "private-id-z", folderName = "Mix", folderParentPath = "Root")
        val two = one.copy(fileId = "2", folderId = "private-id-a")
        val three = one.copy(fileId = "3", folderId = "private-id-b", folderParentPath = "Other")
        val albums = folderAlbums("a", listOf(one, two, three))
        val expected = mapOf("private-id-a" to 1, "private-id-z" to 2)
        assertEquals(expected, duplicateAlbumOrdinals(albums))
        assertEquals(expected, duplicateAlbumOrdinals(albums.reversed()))
        assertEquals(listOf("Mix", "Mix", "Mix"), albums.map { it.name })
    }

    @Test
    fun sharedScanUsesImmediateFolderAndOmitsEmptyFolders() = runBlocking {
        fun folder(id: String, name: String) = DriveFile(id, name, FOLDER_MIME, false, null, null, false)
        fun song(id: String) = DriveFile(id, "$id.mp3", "audio/mpeg", true, null, null, false)
        val pages = mapOf(
            "root" to listOf(song("rootSong"), folder("one", "संगीत"), folder("empty", "Empty")),
            "one" to listOf(song("oneSong"), folder("two", "संगीत")),
            "two" to listOf(song("twoSong")),
            "empty" to emptyList(),
        )
        val scanner = DriveScanner(object : DriveDirectory {
            override suspend fun page(parent: String, next: String?, foldersOnly: Boolean) =
                DrivePage(pages.getValue(parent), null)
        })
        val rows = scanner.scanTracks("a", DriveFolder("root", "Root"))
        val albums = folderAlbums("a", rows).associateBy { it.folderId }
        assertEquals(setOf("root", "one", "two"), albums.keys)
        assertEquals("Root", albums.getValue("root").name)
        assertEquals("Root / संगीत", albums.getValue("two").parentPath)
        assertEquals("twoSong", albums.getValue("two").tracks.single().fileId)
    }
}
