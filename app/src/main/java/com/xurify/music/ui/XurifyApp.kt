package com.xurify.music.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.xurify.music.R
import com.xurify.music.drive.DriveTrack
import com.xurify.music.drive.DriveUiState
import com.xurify.music.drive.DriveViewModel
import com.xurify.music.ui.home.Collection
import com.xurify.music.ui.home.CollectionTile
import com.xurify.music.ui.home.HomeScreen
import com.xurify.music.ui.home.HomeState
import com.xurify.music.ui.player.MiniPlayer
import com.xurify.music.ui.player.PlayerAction
import com.xurify.music.ui.player.PlayerScreen
import com.xurify.music.ui.player.PlayerState
import com.xurify.music.ui.player.TrackSummary
import com.xurify.music.ui.theme.XurifyColors
import android.net.Uri
import androidx.compose.ui.platform.LocalContext
import com.xurify.music.playback.OfflineDownloads
import com.xurify.music.drive.LibrarySnapshot
import com.xurify.music.drive.libraryKey
import com.xurify.music.ui.player.TrackSource

private const val DRIVE = "drive"
private const val ABOUT = "about"
private const val PLAYER = "player"
private const val HISTORY = "history"
private const val ARTISTS = "artists"
private const val ALBUMS = "albums"
private const val LOCAL = "local"

internal enum class MainDestination(
    val route: String,
    @get:StringRes val label: Int,
    val icon: ImageVector,
) {
    Home("home", R.string.home, Icons.Outlined.Home),
    Search("search", R.string.search, Icons.Outlined.Search),
    Library("library", R.string.library, Icons.Outlined.LibraryMusic),
    Settings("settings", R.string.settings, Icons.Outlined.Settings),
}

@Composable
internal fun XurifyApp(
    home: HomeState = HomeState(),
    player: PlayerState? = null,
    onTrack: (TrackSummary) -> Unit = {},
    onTrackOptions: (TrackSummary) -> Unit = {},
    onPlayerAction: (PlayerAction) -> Unit = {},
    drive: DriveUiState = DriveUiState(),
    driveActions: DriveViewModel? = null,
    onChooseAccount: () -> Unit = {},
    onDriveTrack: ((DriveTrack) -> Unit)? = null,
    onQueueTrack: (Int) -> Unit = {},
    library: LibrarySnapshot = LibrarySnapshot(),
    onPlayTracks: PlayTracks? = null,
    onPlayLocal: PlayTracks? = null,
) {
    val context = LocalContext.current
    var showQueue by rememberSaveable(library.accountKey) { mutableStateOf(false) }
    var optionsKey by remember { mutableStateOf<Pair<String, String>?>(null) }
    val effective = if (driveActions == null && library.accountKey == null) library.copy(tracks = drive.tracks) else library
    val edit: LibraryEdit? = if (driveActions != null && library.accountKey != null && library.accountKey == drive.libraryKey()) {
        val key = library.accountKey
        { operation -> driveActions.editLibrary(key, operation) }
    } else null
    val play: PlayTracks? = onPlayTracks ?: onDriveTrack?.let { legacy -> { _, track -> legacy(track) } }
    val currentTrack = player?.let { value ->
        val uri = Uri.parse(value.track.key)
        if (uri.scheme == "xurify" && uri.authority == "drive" && uri.pathSegments.size == 2 &&
            uri.pathSegments[0] == library.accountKey) library.tracks.firstOrNull {
                it.fileId == uri.pathSegments[1] && it.revision.orEmpty() == uri.getQueryParameter("revision").orEmpty()
            } else null
    }
    val playerAction: (PlayerAction) -> Unit = { action ->
        when {
            currentTrack != null && edit != null && action == PlayerAction.ToggleFavourite ->
                edit { toggleFavourite(currentTrack.accountKey, currentTrack.fileId) }
            currentTrack != null && edit != null && action == PlayerAction.Options -> optionsKey = currentTrack.accountKey to currentTrack.fileId
            currentTrack != null && action == PlayerAction.Download -> OfflineDownloads.enqueue(context, currentTrack)
            else -> onPlayerAction(action)
        }
    }
    val optionsTrack = library.tracks.firstOrNull { (it.accountKey to it.fileId) == optionsKey }
    if (optionsTrack != null && edit != null) TrackOptionsDialog(optionsTrack, library, edit) { optionsKey = null }
    val latestDrive by rememberUpdatedState(drive)
    val latestActions by rememberUpdatedState(driveActions)
    val latestLibrary by rememberUpdatedState(effective)
    val latestEdit by rememberUpdatedState(edit)
    val latestPlay by rememberUpdatedState(play)
    val latestLocal by rememberUpdatedState(onPlayLocal)
    val latestPlayer by rememberUpdatedState(player)
    val latestPlayerAction by rememberUpdatedState(playerAction)
    val latestHome by rememberUpdatedState(home)
    val latestTrack by rememberUpdatedState(onTrack)
    val latestTrackOptions by rememberUpdatedState(onTrackOptions)
    val latestChoose by rememberUpdatedState(onChooseAccount)
    val latestShowQueue by rememberUpdatedState<() -> Unit>({ showQueue = true })
    val openOptions: (DriveTrack) -> Unit = { track -> optionsKey = track.accountKey to track.fileId }
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val currentRoute = entry?.destination?.route
    val mainDestination = MainDestination.entries.firstOrNull { it.route == currentRoute }
        ?: MainDestination.entries.firstOrNull { it.route == nav.previousBackStackEntry?.destination?.route }
        ?: MainDestination.Home

    if (showQueue && player != null) {
        AlertDialog(onDismissRequest = { showQueue = false },
            title = { Text(stringResource(R.string.queue)) },
            text = { LazyColumn(Modifier.heightIn(max = 360.dp)) {
                itemsIndexed(player.queue) { index, track ->
                    TextButton(onClick = { onQueueTrack(index); showQueue = false }) {
                        Text(track.title, color = if (index == player.queueIndex) XurifyColors.Lime else XurifyColors.Text)
                    }
                }
            } },
            confirmButton = { TextButton(onClick = { showQueue = false }) { Text(stringResource(R.string.back)) } })
    }
    Surface(Modifier.fillMaxSize(), color = XurifyColors.Surface) {
        Column(Modifier.windowInsetsPadding(WindowInsets.safeDrawing)) {
            NavHost(
                navController = nav,
                startDestination = MainDestination.Home.route,
                modifier = Modifier.weight(1f),
            ) {
                composable(MainDestination.Home.route) {
                    HomeScreen(
                        state = if (latestActions == null) latestHome else latestHome.copy(driveStatus = latestDrive.statusLabel(),
                            recentlyPlayed = latestLibrary.recent().map { TrackSummary(it.fileId, it.title, it.artist.orEmpty(), TrackSource.GoogleDrive) }),
                        onSettings = { nav.selectTab(MainDestination.Settings) },
                        onDrive = { nav.open(DRIVE) },
                        onCollection = { nav.open(it.route) },
                        onTrack = { summary ->
                            val queue = latestLibrary.recent()
                            if (latestActions == null) latestTrack(summary)
                            else queue.firstOrNull { it.fileId == summary.key }?.let { latestPlay?.invoke(queue, it) }
                        },
                        onTrackOptions = { summary ->
                            if (latestActions == null) latestTrackOptions(summary)
                            else if (latestEdit != null) latestLibrary.tracks.firstOrNull { it.fileId == summary.key }?.let(openOptions)
                        },
                        onHistory = if (latestActions != null) ({ nav.open(HISTORY) }) else null,
                        trackActionsEnabled = latestActions == null || latestPlay != null,
                        optionsEnabled = latestActions == null || latestEdit != null,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                composable(MainDestination.Search.route) {
                    LibraryBrowser(LibraryPage.Search, latestLibrary, latestDrive, latestEdit, latestPlay, openOptions, null, { nav.open(DRIVE) })
                }
                composable(MainDestination.Library.route) {
                    TextScreen(R.string.library) {
                        if (latestActions != null) LibraryStatus(latestDrive, { nav.open(DRIVE) })
                        Collection.entries.forEach { collection ->
                            CollectionTile(collection, { nav.open(collection.route) }, Modifier.fillMaxWidth())
                        }
                        Surface(onClick = { nav.open(LOCAL) }, shape = RoundedCornerShape(12.dp), color = XurifyColors.Tile) {
                            Text("Local music", Modifier.fillMaxWidth().padding(16.dp))
                        }
                        SettingsRow(R.string.library_artists) { nav.open(ARTISTS) }
                        SettingsRow(R.string.library_albums) { nav.open(ALBUMS) }
                        SettingsRow(R.string.library_history) { nav.open(HISTORY) }
                    }
                }
                composable(MainDestination.Settings.route) {
                    TextScreen(R.string.settings) {
                        SettingsRow(R.string.my_google_drive, { nav.open(DRIVE) })
                        SettingsRow(R.string.about, { nav.open(ABOUT) })
                        SettingsRow(R.string.library_history) { nav.open(HISTORY) }
                        OfflineSettings(latestLibrary.accountKey, latestActions?.let { { it.sync() } })
                    }
                }
                composable(DRIVE) {
                    DriveScreen(latestDrive, latestActions, latestChoose, onBack = { nav.popBackStack() })
                }
                composable(LOCAL) {
                    TextScreen(R.string.local, onBack = { nav.popBackStack() }) { LocalMusicContent(latestLocal) }
                }
                composable(ABOUT) {
                    TextScreen(R.string.about, onBack = { nav.popBackStack() }) {
                        Text(stringResource(R.string.tagline), color = XurifyColors.Lime)
                        MutedText(R.string.brother_credit)
                        AboutDetails()
                    }
                }
                Collection.entries.forEach { collection ->
                    composable(collection.route) {
                        val page = when (collection) {
                            Collection.AllSongs -> LibraryPage.Songs
                            Collection.Favourites -> LibraryPage.Favourites
                            Collection.Playlists -> LibraryPage.Playlists
                            Collection.Downloads -> null
                        }
                        if (page != null) LibraryBrowser(page, latestLibrary, latestDrive, latestEdit, latestPlay, openOptions,
                            { nav.popBackStack() }, { nav.open(DRIVE) })
                        else TextScreen(collection.title, onBack = { nav.popBackStack() }) { DownloadsContent(latestLibrary, latestPlay) }
                    }
                }
                mapOf(ARTISTS to LibraryPage.Artists, ALBUMS to LibraryPage.Albums, HISTORY to LibraryPage.History).forEach { (route, page) ->
                    composable(route) {
                        LibraryBrowser(page, latestLibrary, latestDrive, latestEdit, latestPlay, openOptions,
                            { nav.popBackStack() }, { nav.open(DRIVE) })
                    }
                }
                composable(PLAYER) {
                    PlayerScreen(latestPlayer, { nav.popBackStack() }, { action ->
                        if (action == PlayerAction.Queue && latestPlayer?.queue?.isNotEmpty() == true) latestShowQueue()
                        else latestPlayerAction(action)
                    }, Modifier.fillMaxSize(), onReconnect = latestActions?.let { { it.reauthorize() } })
                }
            }

            if (currentRoute != PLAYER) {
                if (player != null) {
                    MiniPlayer(
                        player,
                        onExpand = { nav.open(PLAYER) },
                        onTogglePlayback = { playerAction(PlayerAction.TogglePlayback) },
                        onToggleFavourite = if (currentTrack != null && edit != null) ({ playerAction(PlayerAction.ToggleFavourite) }) else null,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                    )
                }
                BottomTabs(mainDestination, onSelect = { destination ->
                    if (destination == mainDestination && currentRoute != destination.route) {
                        nav.popBackStack(destination.route, inclusive = false)
                    } else {
                        nav.selectTab(destination)
                    }
                })
            }
        }
    }
}

private fun NavController.open(route: String) = navigate(route) { launchSingleTop = true }

private fun NavController.selectTab(destination: MainDestination) {
    if (currentDestination?.route == destination.route) return
    navigate(destination.route) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

@Composable
internal fun BottomTabs(
    selected: MainDestination,
    onSelect: (MainDestination) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxWidth()) {
        HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = XurifyColors.Divider)
        Row(Modifier.fillMaxWidth().selectableGroup()) {
            MainDestination.entries.forEach { item ->
                val active = item == selected
                Box(
                    modifier = Modifier.weight(1f).heightIn(min = 56.dp)
                        .selectable(selected = active, role = Role.Tab, onClick = { onSelect(item) }),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        item.icon,
                        stringResource(item.label),
                        Modifier.size(26.dp),
                        tint = if (active) XurifyColors.Lime else XurifyColors.Inactive,
                    )
                }
            }
        }
    }
}

@Composable
private fun TextScreen(
    @StringRes title: Int,
    onBack: (() -> Unit)? = null,
    body: @Composable ColumnScope.() -> Unit,
) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(Modifier.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            if (onBack != null) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.back))
                }
            }
            Text(
                stringResource(title),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.semantics { heading() },
            )
        }
        body()
    }
}

@Composable
private fun SettingsRow(@StringRes title: Int, onClick: () -> Unit) {
    Surface(onClick, shape = RoundedCornerShape(12.dp), color = XurifyColors.Tile) {
        Box(
            Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 8.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            Text(stringResource(title))
        }
    }
}

@Composable
private fun MutedText(@StringRes message: Int) {
    Text(
        stringResource(message),
        style = MaterialTheme.typography.bodyMedium,
        color = XurifyColors.Muted,
    )
}
