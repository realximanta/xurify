package com.xurify.music.ui.home

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.QueueMusic
import androidx.compose.material.icons.outlined.CloudQueue
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.xurify.music.R
import com.xurify.music.ui.components.ArtworkThumbnail
import com.xurify.music.ui.components.SectionTitle
import com.xurify.music.ui.components.Waveform
import com.xurify.music.ui.player.TrackSummary
import com.xurify.music.ui.theme.XurifyColors

internal data class HomeState(
    val driveConnected: Boolean = false,
    val recentlyPlayed: List<TrackSummary> = emptyList(),
    @get:StringRes val driveStatus: Int? = null,
)

internal enum class Collection(
    val route: String,
    @get:StringRes val title: Int,
    @get:StringRes val empty: Int,
    val icon: ImageVector,
) {
    AllSongs("songs", R.string.all_songs, R.string.no_songs, Icons.Outlined.MusicNote),
    Favourites("favourites", R.string.favourites, R.string.no_favourites, Icons.Outlined.FavoriteBorder),
    Playlists("playlists", R.string.playlists, R.string.no_playlists, Icons.AutoMirrored.Outlined.QueueMusic),
    Downloads("downloads", R.string.downloads, R.string.no_downloads, Icons.Outlined.FileDownload),
}

@Composable
internal fun HomeScreen(
    state: HomeState,
    onSettings: () -> Unit,
    onDrive: () -> Unit,
    onCollection: (Collection) -> Unit,
    onTrack: (TrackSummary) -> Unit,
    onTrackOptions: (TrackSummary) -> Unit,
    modifier: Modifier = Modifier,
    onHistory: (() -> Unit)? = null,
    trackActionsEnabled: Boolean = true,
    optionsEnabled: Boolean = true,
) {
    LazyColumn(modifier.padding(horizontal = 16.dp)) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Waveform(Modifier.size(24.dp))
                Text(
                    text = stringResource(R.string.app_name),
                    style = MaterialTheme.typography.titleMedium,
                    color = XurifyColors.Lime,
                    modifier = Modifier.padding(start = 6.dp).weight(1f),
                )
                IconButton(onClick = onSettings) {
                    Icon(Icons.Outlined.Settings, stringResource(R.string.open_settings))
                }
            }
            Text(
                text = stringResource(R.string.your_library),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(top = 4.dp, bottom = 8.dp).semantics { heading() },
            )
            DriveCard(
                state.driveStatus ?: if (state.driveConnected) R.string.connected else R.string.not_connected,
                onDrive,
            )
            Spacer(Modifier.height(12.dp))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Collection.entries.chunked(2).forEach { pair ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        pair.forEach { collection ->
                            CollectionTile(collection, { onCollection(collection) }, Modifier.weight(1f))
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                SectionTitle(stringResource(R.string.recently_played), Modifier.weight(1f))
                if (onHistory != null) TextButton(onClick = onHistory) { Text(stringResource(R.string.library_history)) }
            }
        }
        if (state.recentlyPlayed.isEmpty()) {
            item {
                Text(
                    text = stringResource(R.string.recently_played_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = XurifyColors.Muted,
                    modifier = Modifier.padding(vertical = 8.dp),
                )
            }
        } else {
            items(state.recentlyPlayed, key = { it.key }) { track ->
                TrackRow(track, { onTrack(track) }, { onTrackOptions(track) }, trackActionsEnabled, optionsEnabled)
            }
        }
    }
}

@Composable
private fun DriveCard(@StringRes status: Int, onClick: () -> Unit) {
    Surface(onClick = onClick, shape = RoundedCornerShape(14.dp), color = XurifyColors.Tile) {
        Row(
            modifier = Modifier.fillMaxWidth().heightIn(min = 66.dp).padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(Icons.Outlined.CloudQueue, null, Modifier.size(32.dp), tint = XurifyColors.Lime)
            Column {
                Text(stringResource(R.string.my_google_drive), style = MaterialTheme.typography.titleMedium)
                Text(
                    stringResource(status),
                    style = MaterialTheme.typography.bodySmall,
                    color = XurifyColors.Muted,
                )
            }
        }
    }
}

@Composable
internal fun CollectionTile(collection: Collection, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Surface(onClick = onClick, modifier = modifier, shape = RoundedCornerShape(12.dp), color = XurifyColors.Tile) {
        Column(
            Modifier.heightIn(min = 68.dp).padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Icon(collection.icon, null, Modifier.size(22.dp), tint = XurifyColors.Lime)
            Text(stringResource(collection.title), style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun TrackRow(track: TrackSummary, onTrack: () -> Unit, onOptions: () -> Unit, playEnabled: Boolean, optionsEnabled: Boolean) {
    Row(Modifier.fillMaxWidth().heightIn(min = 57.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(
            modifier = Modifier.weight(1f).heightIn(min = 48.dp).clickable(enabled = playEnabled, role = Role.Button, onClick = onTrack),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(11.dp),
        ) {
            ArtworkThumbnail(Modifier.size(40.dp)) {
                Icon(Icons.Outlined.MusicNote, null, Modifier.size(20.dp), tint = XurifyColors.Muted)
            }
            Text(
                text = track.title,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Box(contentAlignment = Alignment.CenterEnd) {
            IconButton(onClick = onOptions, enabled = optionsEnabled) {
                Icon(Icons.Outlined.MoreVert, stringResource(R.string.track_options, track.title))
            }
        }
    }
}
