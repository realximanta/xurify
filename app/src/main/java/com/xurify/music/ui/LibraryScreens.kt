package com.xurify.music.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Album
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.xurify.music.R
import com.xurify.music.drive.*
import com.xurify.music.ui.theme.XurifyColors
import java.text.DateFormat
import java.util.Date
import java.util.UUID

internal enum class LibraryPage(val title: Int, val empty: Int) {
    Songs(R.string.all_songs, R.string.no_songs),
    Search(R.string.search, R.string.drive_no_match),
    Favourites(R.string.favourites, R.string.no_favourites),
    Playlists(R.string.playlists, R.string.no_playlists),
    Artists(R.string.library_artists, R.string.library_no_artists),
    Albums(R.string.library_albums, R.string.library_no_albums),
    History(R.string.library_history, R.string.recently_played_empty),
}

internal typealias LibraryEdit = (suspend LibraryDao.() -> Unit) -> Unit
internal typealias PlayTracks = (List<DriveTrack>, DriveTrack) -> Unit

@Composable
internal fun LibraryBrowser(
    page: LibraryPage,
    library: LibrarySnapshot,
    drive: DriveUiState,
    edit: LibraryEdit?,
    play: PlayTracks?,
    onOptions: (DriveTrack) -> Unit,
    onBack: (() -> Unit)?,
    onDrive: () -> Unit,
) {
    // Namespace saved text and selected collection by the account, including restored navigation state.
    key(library.accountKey) {
        LibraryBrowserContent(page, library, drive, edit, play, onOptions, onBack, onDrive)
    }
}

@Composable
private fun LibraryBrowserContent(
    page: LibraryPage, library: LibrarySnapshot, drive: DriveUiState, edit: LibraryEdit?,
    play: PlayTracks?, onOptions: (DriveTrack) -> Unit, onBack: (() -> Unit)?, onDrive: () -> Unit,
) {
    var query by rememberSaveable(library.accountKey) { mutableStateOf("") }
    var sort by rememberSaveable(library.accountKey) { mutableStateOf(LibrarySort.Title) }
    var filter by rememberSaveable(library.accountKey) { mutableStateOf(LibraryFilter.All) }
    var selected by rememberSaveable(library.accountKey, page) { mutableStateOf<String?>(null) }
    var nameDialog by remember(library.accountKey) { mutableStateOf(false) }
    var renameId by remember(library.accountKey) { mutableStateOf<String?>(null) }
    var deleteConfirm by remember(library.accountKey) { mutableStateOf(false) }
    var clearConfirm by remember(library.accountKey) { mutableStateOf(false) }
    BackHandler(enabled = selected != null) { selected = null }
    val playlist = library.playlists.firstOrNull { it.id == selected }
    val groupPage = page == LibraryPage.Artists || page == LibraryPage.Albums
    val albums = remember(library.accountKey, library.tracks) { folderAlbums(library.accountKey, library.tracks) }
    val albumOrdinals = remember(albums) { duplicateAlbumOrdinals(albums) }
    val grouping = remember(library.tracks, page, albums) {
        when (page) {
            LibraryPage.Albums -> albums.associate { it.folderId to it.tracks }
            LibraryPage.Artists -> library.tracks.mapNotNull { track ->
                track.artist?.takeIf { it.isNotBlank() }?.let { it to track }
            }.groupBy({ it.first }, { it.second }).toSortedMap(compareBy<String> { searchKey(it) }.thenBy { it })
            else -> emptyMap()
        }
    }
    LaunchedEffect(page, grouping, selected) {
        if (groupPage && selected != null && selected !in grouping) selected = null
    }
    val trackList = remember(library.tracks, library.favourites, library.history, library.entries, selected, query, sort, filter, page, grouping) {
        when (page) {
            LibraryPage.Playlists -> playlist?.let { library.playlistTracks(it.id) }.orEmpty()
            LibraryPage.History -> library.recent()
            else -> {
                val source = when (page) {
                    LibraryPage.Favourites -> library.tracks.filter { it.fileId in library.favourites }
                    LibraryPage.Artists, LibraryPage.Albums -> grouping[selected].orEmpty()
                    else -> library.tracks
                }
                selectTracks(source, if (page == LibraryPage.Search) query else "", sort, filter, library.favourites, library.history)
            }
        }
    }
    val title = when {
        playlist != null -> playlist.name
        page == LibraryPage.Albums && selected != null -> albums.firstOrNull { it.folderId == selected }?.name ?: stringResource(page.title)
        groupPage && selected != null -> selected.orEmpty()
        else -> stringResource(page.title)
    }
    val back = if (selected != null) ({ selected = null }) else onBack
    val trackOptions: (DriveTrack) -> Unit = { onOptions(it) }
    val favourite: (DriveTrack) -> Unit = { track -> edit?.invoke { toggleFavourite(track.accountKey, track.fileId) } }
    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        item {
            Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
                if (back != null) IconButton(onClick = back) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.back))
                }
                Text(title, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
            }
            LibraryStatus(drive, onDrive)
            if (play == null && library.tracks.isNotEmpty()) LibraryHint(stringResource(R.string.playback_unavailable))
        }
        if (page == LibraryPage.Search) item {
            OutlinedTextField(query, { query = it }, modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.search_hint)) }, singleLine = true,
                shape = RoundedCornerShape(14.dp))
        }
        when {
            page == LibraryPage.Playlists && playlist == null -> {
                item {
                    Button(onClick = { renameId = null; nameDialog = true }, enabled = edit != null) {
                        Text(stringResource(R.string.library_create_playlist))
                    }
                    if (library.playlists.isEmpty()) LibraryHint(stringResource(page.empty))
                }
                items(library.playlists, key = { it.id }) { value ->
                    Surface(onClick = { selected = value.id }, color = XurifyColors.Tile, shape = RoundedCornerShape(12.dp)) {
                        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(value.name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                            Text(library.playlistTracks(value.id).size.toString(), color = XurifyColors.Muted)
                        }
                    }
                }
            }
            page == LibraryPage.Playlists && playlist != null -> {
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = { renameId = playlist.id; nameDialog = true }, enabled = edit != null) {
                            Text(stringResource(R.string.library_rename))
                        }
                        TextButton(onClick = { deleteConfirm = true }, enabled = edit != null) {
                            Text(stringResource(R.string.library_delete_playlist))
                        }
                    }
                    TextButton(onClick = { play?.invoke(trackList, trackList.first()) }, enabled = play != null && trackList.isNotEmpty()) {
                        Text(stringResource(R.string.library_play_all))
                    }
                    if (library.entries.none { it.playlistId == playlist.id }) LibraryHint(stringResource(R.string.library_playlist_empty))
                }
                val entries = library.entries.filter { it.playlistId == playlist.id }.sortedBy { it.position }
                items(entries, key = { it.fileId }) { entry ->
                    val track = trackList.firstOrNull { it.fileId == entry.fileId }
                    if (track != null) LibrarySongRow(track, track.fileId in library.favourites,
                        play?.let { { it(trackList, track) } }, edit?.let { { favourite(track) } }, { trackOptions(track) })
                    else LibraryHint(stringResource(R.string.library_unavailable_track))
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.End) {
                        val label = track?.title ?: stringResource(R.string.library_unavailable_track)
                        IconButton(onClick = { edit?.invoke { move(entry.accountKey, playlist.id, entry.fileId, -1) } },
                            enabled = edit != null && entry != entries.first()) {
                            Icon(Icons.Outlined.KeyboardArrowUp, stringResource(R.string.library_move_up, label))
                        }
                        IconButton(onClick = { edit?.invoke { move(entry.accountKey, playlist.id, entry.fileId, 1) } },
                            enabled = edit != null && entry != entries.last()) {
                            Icon(Icons.Outlined.KeyboardArrowDown, stringResource(R.string.library_move_down, label))
                        }
                        IconButton(onClick = { edit?.invoke { remove(entry.accountKey, playlist.id, entry.fileId) } }, enabled = edit != null) {
                            Icon(Icons.Outlined.Close, stringResource(R.string.library_remove_track, label))
                        }
                    }
                }
            }
            page == LibraryPage.Albums && selected == null -> {
                if (library.tracks.any { it.folderId == null || it.folderName == null }) item {
                    LibraryHint(stringResource(R.string.library_albums_sync))
                    TextButton(onClick = onDrive) { Text(stringResource(R.string.my_google_drive)) }
                } else if (albums.isEmpty()) item { LibraryHint(stringResource(page.empty)) }
                items(albums, key = { it.folderId }) { album ->
                    Surface(onClick = { selected = album.folderId }, shape = RoundedCornerShape(12.dp), color = XurifyColors.Tile) {
                        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Icon(Icons.Outlined.Album, null, tint = XurifyColors.Lime)
                            Column(Modifier.weight(1f)) {
                                Text(album.name)
                                if (albums.count { it.name == album.name } > 1) {
                                    Text(album.parentPath.orEmpty().ifBlank { stringResource(R.string.library_album_root) } +
                                        (albumOrdinals[album.folderId]?.let {
                                            " · " + stringResource(R.string.library_album_duplicate, it)
                                        } ?: ""),
                                        color = XurifyColors.Muted, style = MaterialTheme.typography.bodySmall)
                                }
                            }
                            Text(album.tracks.size.toString(), color = XurifyColors.Muted)
                        }
                    }
                }
            }
            groupPage && selected == null -> {
                if (grouping.isEmpty()) item { LibraryHint(stringResource(page.empty)) }
                items(grouping.keys.toList(), key = { it }) { group ->
                    Surface(onClick = { selected = group }, shape = RoundedCornerShape(12.dp), color = XurifyColors.Tile) {
                        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(group, Modifier.weight(1f))
                            Text(grouping[group].orEmpty().size.toString(), color = XurifyColors.Muted)
                        }
                    }
                }
            }
            page == LibraryPage.History -> {
                item {
                    LibraryHint(stringResource(R.string.library_history_privacy))
                    TextButton(onClick = { clearConfirm = true }, enabled = edit != null && library.history.isNotEmpty()) {
                        Text(stringResource(R.string.library_clear_history))
                    }
                    if (library.history.isEmpty()) LibraryHint(stringResource(page.empty))
                }
                items(library.history, key = { it.id }) { event ->
                    val track = library.tracks.firstOrNull { it.fileId == event.fileId }
                    if (track != null) LibrarySongRow(track, track.fileId in library.favourites,
                        play?.let { { it(trackList, track) } }, edit?.let { { favourite(track) } }, { trackOptions(track) },
                        DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(event.playedAt)))
                    else LibraryHint(stringResource(R.string.library_unavailable_track))
                }
            }
            else -> {
                item {
                    LibrarySortControls(sort, { sort = it }, filter, { filter = it })
                    if (trackList.isEmpty()) LibraryHint(stringResource(when {
                        page == LibraryPage.Search && library.tracks.isEmpty() -> R.string.no_songs
                        filter != LibraryFilter.All -> R.string.drive_no_match
                        else -> page.empty
                    }))
                    if (trackList.isNotEmpty()) TextButton(
                        onClick = { play?.invoke(trackList, trackList.first()) }, enabled = play != null,
                    ) { Text(stringResource(R.string.library_play_all)) }
                }
                items(trackList, key = { it.fileId }) { track ->
                    LibrarySongRow(track, track.fileId in library.favourites,
                        play?.let { { it(trackList, track) } }, edit?.let { { favourite(track) } }, { trackOptions(track) })
                }
            }
        }
        item { Spacer(Modifier.height(12.dp)) }
    }
    val key = library.accountKey
    if (nameDialog && key != null && edit != null) {
        val current = library.playlists.firstOrNull { it.id == renameId }
        var name by remember(renameId) { mutableStateOf(current?.name.orEmpty()) }
        AlertDialog(onDismissRequest = { nameDialog = false },
            title = { Text(stringResource(if (current == null) R.string.library_create_playlist else R.string.library_rename)) },
            text = {
                OutlinedTextField(name, { if (it.length <= 100) name = it }, label = { Text(stringResource(R.string.library_playlist_name)) }, singleLine = true)
            },
            confirmButton = {
                TextButton(onClick = {
                    val value = name.trim()
                    if (current == null) {
                        val id = UUID.randomUUID().toString()
                        edit { create(key, id, value) }
                    } else edit { rename(key, current.id, value) }
                    nameDialog = false
                }, enabled = name.isNotBlank()) { Text(stringResource(R.string.library_save)) }
            },
            dismissButton = { TextButton(onClick = { nameDialog = false }) { Text(stringResource(R.string.drive_cancel)) } })
    }
    if (deleteConfirm && playlist != null && key != null && edit != null) {
        ConfirmLibraryAction(R.string.library_delete_playlist, R.string.library_delete_confirm, { deleteConfirm = false }) {
            edit { delete(key, playlist.id) }; selected = null; deleteConfirm = false
        }
    }
    if (clearConfirm && key != null && edit != null) {
        ConfirmLibraryAction(R.string.library_clear_history, R.string.library_clear_confirm, { clearConfirm = false }) {
            edit { clearHistory(key) }; clearConfirm = false
        }
    }
}

@Composable
internal fun LibraryStatus(drive: DriveUiState, onDrive: () -> Unit) {
    if (drive.work != null) {
        Row(Modifier.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            Text(stringResource(drive.statusLabel()), color = XurifyColors.Muted)
        }
    } else if (drive.status != DriveStatus.Connected) {
        Text(stringResource(drive.statusLabel()), color = XurifyColors.Muted)
        TextButton(onClick = onDrive) { Text(stringResource(if (drive.status == DriveStatus.Reauthorize) R.string.drive_reauthorize else R.string.my_google_drive)) }
    }
    if (drive.error != null) LibraryHint(stringResource(drive.error.label()))
}

@Composable
private fun LibrarySortControls(sort: LibrarySort, onSort: (LibrarySort) -> Unit, filter: LibraryFilter, onFilter: (LibraryFilter) -> Unit) {
    var sortOpen by remember { mutableStateOf(false) }
    var filterOpen by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.weight(1f)) {
            OutlinedButton(onClick = { sortOpen = true }) { Text(stringResource(sort.label())) }
            DropdownMenu(sortOpen, { sortOpen = false }) {
                LibrarySort.entries.forEach { item ->
                    DropdownMenuItem(text = { Text(stringResource(item.label())) }, onClick = { onSort(item); sortOpen = false })
                }
            }
        }
        Box(Modifier.weight(1f)) {
            OutlinedButton(onClick = { filterOpen = true }) { Text(stringResource(filter.label())) }
            DropdownMenu(filterOpen, { filterOpen = false }) {
                LibraryFilter.entries.forEach { item ->
                    DropdownMenuItem(text = { Text(stringResource(item.label())) }, onClick = { onFilter(item); filterOpen = false })
                }
            }
        }
    }
}

private fun LibrarySort.label() = when (this) {
    LibrarySort.Title -> R.string.library_sort_title
    LibrarySort.Artist -> R.string.library_sort_artist
    LibrarySort.Album -> R.string.library_sort_album
    LibrarySort.RecentlyPlayed -> R.string.library_sort_recent
    LibrarySort.Size -> R.string.library_sort_size
}
private fun LibraryFilter.label() = when (this) {
    LibraryFilter.All -> R.string.library_filter_all
    LibraryFilter.Favourites -> R.string.favourites
    LibraryFilter.HasMetadata -> R.string.library_filter_metadata
}

@Composable
private fun LibrarySongRow(
    track: DriveTrack, favourite: Boolean, play: (() -> Unit)?, toggle: (() -> Unit)?,
    options: () -> Unit, detail: String? = null,
) {
    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).heightIn(min = 56.dp).then(if (play != null) Modifier.clickable(onClick = play) else Modifier),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Surface(shape = RoundedCornerShape(8.dp), color = XurifyColors.Tile) {
                Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.MusicNote, null, tint = XurifyColors.Lime)
                }
            }
            Column(Modifier.weight(1f)) {
                Text(track.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(detail ?: listOfNotNull(track.artist, track.album).joinToString(" · ").ifBlank { stringResource(R.string.unknown_artist) },
                    color = XurifyColors.Muted, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        IconToggleButton(favourite, { toggle?.invoke() }, enabled = toggle != null) {
            Icon(if (favourite) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                stringResource(R.string.library_favourite_track, track.title), tint = if (favourite) XurifyColors.Lime else XurifyColors.Muted)
        }
        IconButton(onClick = options, enabled = toggle != null) {
            Icon(Icons.Outlined.MoreVert, stringResource(R.string.track_options, track.title))
        }
    }
}

@Composable
internal fun TrackOptionsDialog(track: DriveTrack, library: LibrarySnapshot, edit: LibraryEdit, close: () -> Unit) {
    val key = track.accountKey
    var creating by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    AlertDialog(onDismissRequest = close, title = { Text(track.title) },
        text = {
            LazyColumn(Modifier.heightIn(max = 360.dp)) {
                item {
                    TextButton(onClick = { edit { toggleFavourite(key, track.fileId) }; close() }) {
                        Text(stringResource(if (track.fileId in library.favourites) R.string.library_unfavourite else R.string.favourite))
                    }
                    DownloadControls(track)
                    Text(stringResource(R.string.library_add_to_playlist), style = MaterialTheme.typography.titleMedium)
                }
                items(library.playlists, key = { it.id }) { playlist ->
                    val added = library.entries.any { it.playlistId == playlist.id && it.fileId == track.fileId }
                    TextButton(onClick = { edit { add(key, playlist.id, track.fileId) }; close() }, enabled = !added) {
                        Text(if (added) stringResource(R.string.library_already_added, playlist.name) else playlist.name)
                    }
                }
                item {
                    TextButton(onClick = { creating = true }) { Text(stringResource(R.string.library_create_playlist)) }
                    if (creating) {
                        OutlinedTextField(name, { if (it.length <= 100) name = it }, label = { Text(stringResource(R.string.library_playlist_name)) }, singleLine = true)
                        TextButton(onClick = {
                            val id = UUID.randomUUID().toString()
                            val value = name.trim()
                            edit { createWithTrack(key, id, value, track.fileId) }
                            close()
                        }, enabled = name.isNotBlank()) { Text(stringResource(R.string.library_save)) }
                    }
                }
            }
        }, confirmButton = { TextButton(onClick = close) { Text(stringResource(R.string.back)) } })
}

@Composable
private fun ConfirmLibraryAction(title: Int, message: Int, close: () -> Unit, confirm: () -> Unit) {
    AlertDialog(onDismissRequest = close, title = { Text(stringResource(title)) },
        text = { Text(stringResource(message)) },
        confirmButton = { TextButton(onClick = confirm) { Text(stringResource(title)) } },
        dismissButton = { TextButton(onClick = close) { Text(stringResource(R.string.drive_cancel)) } })
}

@Composable
private fun LibraryHint(message: String) {
    Text(message, Modifier.padding(vertical = 8.dp), color = XurifyColors.Muted, style = MaterialTheme.typography.bodyMedium)
}
