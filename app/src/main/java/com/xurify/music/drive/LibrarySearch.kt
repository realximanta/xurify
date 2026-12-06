package com.xurify.music.drive

import java.text.Normalizer
import java.util.Locale

internal fun searchKey(value: String): String =
    Normalizer.normalize(value, Normalizer.Form.NFC).lowercase(Locale.ROOT)

internal enum class LibrarySort { Title, Artist, Album, RecentlyPlayed, Size }
internal enum class LibraryFilter { All, Favourites, HasMetadata }

internal fun selectTracks(
    tracks: List<DriveTrack>, query: String = "", sort: LibrarySort = LibrarySort.Title,
    filter: LibraryFilter = LibraryFilter.All, favourites: Set<String> = emptySet(),
    history: List<LibraryHistory> = emptyList(),
): List<DriveTrack> {
    val terms = searchKey(query.trim()).split(Regex("\\s+")).filter { it.isNotEmpty() }
    val recent = history.groupBy { it.fileId }.mapValues { (_, values) -> values.maxOf { it.playedAt } }
    val matches = tracks.filter { track ->
        val searchable = searchKey(listOfNotNull(track.title, track.artist, track.album).joinToString(" "))
        terms.all { it in searchable } && when (filter) {
            LibraryFilter.All -> true
            LibraryFilter.Favourites -> track.fileId in favourites
            LibraryFilter.HasMetadata -> track.artist != null || track.album != null
        }
    }
    val title = compareBy<DriveTrack> { searchKey(it.title) }.thenBy { it.fileId }
    val comparator = when (sort) {
        LibrarySort.Title -> title
        LibrarySort.Artist -> compareBy<DriveTrack> { it.artist == null }.thenBy { searchKey(it.artist.orEmpty()) }.then(title)
        LibrarySort.Album -> compareBy<DriveTrack> { it.album == null }.thenBy { searchKey(it.album.orEmpty()) }.then(title)
        LibrarySort.RecentlyPlayed -> compareByDescending<DriveTrack> { recent[it.fileId] ?: Long.MIN_VALUE }.then(title)
        LibrarySort.Size -> compareByDescending<DriveTrack> { it.bytes ?: -1 }.then(title)
    }
    return matches.sortedWith(comparator)
}
