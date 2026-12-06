package com.xurify.music.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.xurify.music.R
import com.xurify.music.drive.DRIVE_ROOT
import com.xurify.music.drive.DriveFolder
import com.xurify.music.drive.DriveIssue
import com.xurify.music.drive.DriveStatus
import com.xurify.music.drive.DriveTrack
import com.xurify.music.drive.DriveUiState
import com.xurify.music.drive.DriveViewModel
import com.xurify.music.drive.DriveWork
import com.xurify.music.ui.theme.XurifyColors

@StringRes
internal fun DriveUiState.statusLabel(): Int = when (work) {
    DriveWork.Loading, DriveWork.Picking, DriveWork.Authorizing, DriveWork.WaitingConsent -> R.string.drive_loading
    DriveWork.Browsing -> R.string.drive_browsing
    DriveWork.Syncing -> R.string.drive_syncing
    DriveWork.Disconnecting -> R.string.drive_disconnecting
    null -> when (status) {
        DriveStatus.Cached -> R.string.drive_saved
        DriveStatus.Connected -> R.string.connected
        DriveStatus.Reauthorize -> R.string.drive_reauthorize
        DriveStatus.Disconnected -> R.string.not_connected
    }
}

@StringRes
internal fun DriveIssue.label(): Int = when (this) {
    DriveIssue.Authorization -> R.string.drive_authorization_error
    DriveIssue.WrongAccount -> R.string.drive_wrong_account
    DriveIssue.Denied -> R.string.drive_denied
    DriveIssue.Missing -> R.string.drive_missing
    DriveIssue.Throttled -> R.string.drive_throttled
    DriveIssue.Offline -> R.string.drive_offline
    DriveIssue.Server -> R.string.drive_server
    DriveIssue.InvalidResponse -> R.string.drive_invalid_response
    DriveIssue.Local -> R.string.drive_local_error
    DriveIssue.Revocation -> R.string.drive_revocation_error
}

@Composable
internal fun DriveScreen(
    state: DriveUiState,
    actions: DriveViewModel?,
    chooseAccount: () -> Unit,
    onBack: () -> Unit,
) {
    var confirmDisconnect by rememberSaveable(state.account?.accountKey) { mutableStateOf(false) }
    val busy = state.work != null
    val rootName = stringResource(R.string.drive_my_drive)
    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            LibraryHeading(R.string.my_google_drive, onBack)
            DriveMessage(R.string.connect_explanation)
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (busy) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                Text(
                    stringResource(state.statusLabel()),
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    color = XurifyColors.Lime,
                )
            }
        }
        state.error?.let { issue ->
            item {
                Text(
                    stringResource(issue.label()),
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
        }
        if (state.cancelled) item { DriveMessage(R.string.drive_consent_cancelled) }
        val account = state.account
        if (account == null) {
            item {
                DriveButton(R.string.drive_connect, chooseAccount, !busy)
            }
        } else {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(account.email, style = MaterialTheme.typography.titleMedium)
                    account.rootName?.let { Text(stringResource(R.string.drive_current_folder, it)) }
                    if (account.lastSyncMillis != null) {
                        Text(
                            pluralStringResource(R.plurals.drive_track_count, state.tracks.size, state.tracks.size),
                            color = XurifyColors.Muted,
                        )
                    }
                    if (state.status == DriveStatus.Reauthorize) {
                        DriveButton(R.string.drive_reauthorize, { actions?.reauthorize() }, !busy)
                    }
                }
            }
            if (state.path.isEmpty()) {
                item {
                    Column {
                        DriveButton(R.string.drive_choose_folder, { actions?.browse(DriveFolder(DRIVE_ROOT, rootName)) }, !busy)
                        if (account.rootId != null) DriveButton(R.string.drive_sync_now, { actions?.sync() }, !busy)
                    }
                }
            } else {
                item {
                    Column {
                        Text(state.path.joinToString(" / ") { it.name }, style = MaterialTheme.typography.titleMedium)
                        if (state.path.size > 1) DriveButton(R.string.drive_up_folder, { actions?.upFolder() }, !busy)
                        DriveButton(R.string.drive_close_browser, { actions?.closeBrowser() }, !busy)
                        when {
                            state.folderLoaded -> DriveButton(R.string.drive_use_folder, { actions?.useFolder() }, !busy)
                            !busy -> DriveButton(R.string.retry, { actions?.reloadFolder() }, true)
                        }
                        if (state.folderLoaded && state.folders.isEmpty()) DriveMessage(R.string.drive_no_folders)
                    }
                }
                items(state.folders, key = { it.id }) { folder ->
                    Surface(
                        onClick = { actions?.openFolder(folder) },
                        enabled = !busy,
                        color = XurifyColors.Tile,
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Icon(Icons.Outlined.Folder, null, tint = XurifyColors.Lime)
                            Text(folder.name)
                        }
                    }
                }
            }
            item {
                Column(Modifier.padding(bottom = 12.dp)) {
                    DriveButton(R.string.drive_switch, chooseAccount, !busy)
                    TextButton(onClick = { confirmDisconnect = true }, enabled = !busy) {
                        Text(stringResource(R.string.drive_disconnect))
                    }
                }
            }
        }
    }
    if (confirmDisconnect && state.account != null) {
        AlertDialog(
            onDismissRequest = { confirmDisconnect = false },
            text = { Text(stringResource(R.string.drive_confirm_disconnect)) },
            confirmButton = {
                TextButton(onClick = { confirmDisconnect = false; actions?.disconnect() }) {
                    Text(stringResource(R.string.drive_disconnect))
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDisconnect = false }) { Text(stringResource(R.string.drive_cancel)) }
            },
        )
    }
}

@Composable
private fun DriveButton(@StringRes label: Int, onClick: () -> Unit, enabled: Boolean) {
    if (label == R.string.drive_connect || label == R.string.drive_use_folder) {
        Button(onClick = onClick, enabled = enabled) { Text(stringResource(label)) }
    } else {
        OutlinedButton(onClick = onClick, enabled = enabled) { Text(stringResource(label)) }
    }
}

@Composable
internal fun TrackListScreen(
    @StringRes title: Int,
    tracks: List<DriveTrack>,
    @StringRes empty: Int,
    onBack: (() -> Unit)? = null,
    onTrack: ((DriveTrack) -> Unit)? = null,
    content: @Composable () -> Unit = {},
) {
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        item {
            LibraryHeading(title, onBack)
            content()
            Column(Modifier.padding(vertical = 12.dp)) {
                if (tracks.isEmpty()) DriveMessage(empty)
                else if (onTrack == null) DriveMessage(R.string.playback_unavailable)
            }
        }
        items(tracks, key = { it.fileId }) { track ->
            Row(
                Modifier.fillMaxWidth().heightIn(min = 56.dp)
                    .then(if (onTrack != null) Modifier.clickable { onTrack(track) } else Modifier)
                    .padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(Icons.Outlined.MusicNote, null, tint = XurifyColors.Lime)
                Column {
                    Text(track.title, style = MaterialTheme.typography.bodyLarge)
                    DriveMessage(R.string.google_drive)
                }
            }
        }
    }
}

@Composable
private fun LibraryHeading(@StringRes title: Int, onBack: (() -> Unit)?) {
    Row(Modifier.heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.back))
        }
        Text(
            stringResource(title),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.semantics { heading() },
        )
    }
}

@Composable
private fun DriveMessage(@StringRes label: Int) {
    Text(stringResource(label), color = XurifyColors.Muted, style = MaterialTheme.typography.bodyMedium)
}
