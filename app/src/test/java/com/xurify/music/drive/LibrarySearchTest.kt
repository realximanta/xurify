package com.xurify.music.drive

import org.junit.Assert.assertEquals
import org.junit.Test

class LibrarySearchTest {
    private val assamese = DriveTrack("a", "1", "সুৰৰ সন্ধান", "audio/mpeg", 200, "1", "জুবিন", "সুৰ")
    private val hindi = DriveTrack("a", "2", "संगीत की रात", "audio/mpeg", 100, "1", "कलाकार")
    private val english = DriveTrack("a", "3", "Café Night", "audio/mpeg", 300, "1", "Artist", "Album")
    private val tracks = listOf(assamese, hindi, english)

    @Test fun unicodeSearchMatchesNativeScriptsAndCanonicalForms() {
        assertEquals(listOf(assamese), selectTracks(tracks, "সুৰৰ"))
        assertEquals(listOf(hindi), selectTracks(tracks, "संगीत"))
        assertEquals(listOf(english), selectTracks(tracks, "CAFE\u0301"))
        assertEquals(listOf(english), selectTracks(tracks, "night album"))
        assertEquals(listOf(hindi), selectTracks(tracks, "कलाकार"))
    }

    @Test fun sortAndFilterUseActualData() {
        assertEquals(listOf(english, assamese, hindi), selectTracks(tracks, sort = LibrarySort.Size))
        assertEquals(listOf(hindi), selectTracks(tracks, filter = LibraryFilter.Favourites, favourites = setOf("2")))
        val history = listOf(LibraryHistory("a", "2", 5), LibraryHistory("a", "1", 8))
        assertEquals(listOf(assamese, hindi, english), selectTracks(tracks, sort = LibrarySort.RecentlyPlayed, history = history))
    }

    @Test fun playlistAndRecentKeepStoredOrderAndSkipUnavailableFiles() {
        val snapshot = LibrarySnapshot("a", tracks, entries = listOf(
            PlaylistTrack("a", "p", "2", 2), PlaylistTrack("a", "p", "missing", 1), PlaylistTrack("a", "p", "1", 0)
        ), history = listOf(LibraryHistory("a", "2", 4), LibraryHistory("a", "2", 3), LibraryHistory("a", "1", 2)))
        assertEquals(listOf(assamese, hindi), snapshot.playlistTracks("p"))
        assertEquals(listOf(hindi, assamese), snapshot.recent())
    }
}
