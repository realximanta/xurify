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
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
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

private const val DRIVE = "drive"
private const val ABOUT = "about"
private const val PLAYER = "player"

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
) {
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val currentRoute = entry?.destination?.route
    val mainDestination = MainDestination.entries.firstOrNull { it.route == currentRoute }
        ?: MainDestination.entries.firstOrNull { it.route == nav.previousBackStackEntry?.destination?.route }
        ?: MainDestination.Home

    Surface(Modifier.fillMaxSize(), color = XurifyColors.Surface) {
        Column(Modifier.windowInsetsPadding(WindowInsets.safeDrawing)) {
            NavHost(
                navController = nav,
                startDestination = MainDestination.Home.route,
                modifier = Modifier.weight(1f),
            ) {
                composable(MainDestination.Home.route) {
                    HomeScreen(
                        state = home,
                        onSettings = { nav.selectTab(MainDestination.Settings) },
                        onDrive = { nav.open(DRIVE) },
                        onCollection = { nav.open(it.route) },
                        onTrack = onTrack,
                        onTrackOptions = onTrackOptions,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                composable(MainDestination.Search.route) { SearchScreen() }
                composable(MainDestination.Library.route) {
                    TextScreen(R.string.library) {
                        Collection.entries.forEach { collection ->
                            CollectionTile(collection, { nav.open(collection.route) }, Modifier.fillMaxWidth())
                        }
                    }
                }
                composable(MainDestination.Settings.route) {
                    TextScreen(R.string.settings) {
                        SettingsRow(R.string.my_google_drive, { nav.open(DRIVE) })
                        SettingsRow(R.string.about, { nav.open(ABOUT) })
                    }
                }
                composable(DRIVE) {
                    TextScreen(R.string.my_google_drive, onBack = { nav.popBackStack() }) {
                        MutedText(R.string.connect_explanation)
                        Text(stringResource(R.string.connection_unavailable), style = MaterialTheme.typography.bodyMedium)
                    }
                }
                composable(ABOUT) {
                    TextScreen(R.string.about, onBack = { nav.popBackStack() }) {
                        Text(stringResource(R.string.tagline), color = XurifyColors.Lime)
                        MutedText(R.string.brother_credit)
                    }
                }
                Collection.entries.forEach { collection ->
                    composable(collection.route) {
                        TextScreen(collection.title, onBack = { nav.popBackStack() }) {
                            MutedText(collection.empty)
                        }
                    }
                }
                composable(PLAYER) {
                    PlayerScreen(player, { nav.popBackStack() }, onPlayerAction, Modifier.fillMaxSize())
                }
            }

            if (currentRoute != PLAYER) {
                if (player != null) {
                    MiniPlayer(
                        player,
                        onExpand = { nav.open(PLAYER) },
                        onTogglePlayback = { onPlayerAction(PlayerAction.TogglePlayback) },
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
private fun SearchScreen() {
    var query by rememberSaveable { mutableStateOf("") }
    TextScreen(R.string.search) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            label = { Text(stringResource(R.string.search_hint)) },
            leadingIcon = { Icon(Icons.Outlined.Search, null) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
        )
        MutedText(R.string.no_songs)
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
