package com.xurify.music.ui

import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import com.xurify.music.playback.LocalMusic
import com.xurify.music.playback.clearStreamingCache
import com.xurify.music.playback.streamUsage
import kotlinx.coroutines.CancellationException
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.xurify.music.drive.DriveTrack
import com.xurify.music.drive.AutoSync
import com.xurify.music.drive.DriveLibraryDb
import com.xurify.music.drive.LibrarySnapshot
import com.xurify.music.playback.OfflineDownloads
import com.xurify.music.playback.PlaybackBoundary
import com.xurify.music.playback.STREAM_CACHE_BYTES
import com.xurify.music.ui.theme.XurifyColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch

@Composable
internal fun DownloadControls(track: DriveTrack) {
    val context = LocalContext.current
    var status by remember(track) { mutableStateOf(OfflineDownloads.status(context, track)) }
    LaunchedEffect(track) {
        while (true) {
            status = withContext(Dispatchers.IO) { OfflineDownloads.status(context, track) }
            delay(750)
        }
    }
    Column {
        Text(status.state, color = XurifyColors.Muted)
        if (status.state == "Downloading" && status.total > 0) {
            LinearProgressIndicator(progress = { (status.bytes.toDouble() / status.total).toFloat().coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth())
        }
        Row {
            when (status.state) {
                "Queued", "Downloading" -> TextButton(onClick = { OfflineDownloads.cancel(context, track) }) { Text("Cancel") }
                "Complete" -> TextButton(onClick = { OfflineDownloads.remove(context, track) }) { Text("Remove download") }
                else -> TextButton(onClick = { OfflineDownloads.enqueue(context, track) }, enabled = (track.bytes ?: 0) > 0) {
                    Text(if (status.state == "Available") "Download" else "Retry download")
                }
            }
        }
    }
}

@Composable
internal fun DownloadsContent(library: LibrarySnapshot, play: PlayTracks?) {
    val context = LocalContext.current
    var downloaded by remember(library) { mutableStateOf(emptyList<DriveTrack>()) }
    var jobs by remember(library) { mutableStateOf(emptyList<DriveTrack>()) }
    LaunchedEffect(library) {
        while (true) {
            val pair = withContext(Dispatchers.IO) {
                library.tracks.filter { OfflineDownloads.valid(context, it) != null } to
                    library.tracks.filter { OfflineDownloads.status(context, it).state !in setOf("Available", "Complete") }
            }
            downloaded = pair.first
            jobs = pair.second
            delay(750)
        }
    }
    if (library.accountKey == null) Text("Connect your music account to manage Drive downloads.")
    if (downloaded.isEmpty()) Text("No completed downloads.", color = XurifyColors.Muted)
    downloaded.forEach { track ->
        TextButton(onClick = { play?.invoke(downloaded, track) }, enabled = play != null) { Text(track.title) }
        DownloadControls(track)
        HorizontalDivider()
    }
    if (jobs.isNotEmpty()) Text("Download queue", style = MaterialTheme.typography.titleMedium)
    jobs.forEach { track ->
        Text(track.title)
        DownloadControls(track)
        HorizontalDivider()
    }
    if (library.playlists.isNotEmpty()) Text("Download playlists", style = MaterialTheme.typography.titleMedium)
    library.playlists.forEach { playlist ->
        val tracks = library.playlistTracks(playlist.id)
        TextButton(onClick = { tracks.forEach { OfflineDownloads.enqueue(context, it) } }, enabled = tracks.isNotEmpty()) {
            Text("Download ${playlist.name} (${tracks.size})")
        }
    }
    if (library.tracks.isNotEmpty()) Text("Available songs", style = MaterialTheme.typography.titleMedium)
    library.tracks.filter { it !in downloaded && it !in jobs }.forEach { track ->
        Text(track.title)
        DownloadControls(track)
    }
}

@Composable
internal fun OfflineSettings(account: String?, sync: (() -> Unit)?) {
    val context = LocalContext.current
    val settings = OfflineDownloads.settings(context)
    val scope = rememberCoroutineScope()
    var autoSync by remember { mutableStateOf(settings.getBoolean("autoSync", false)) }
    fun refreshSync() { scope.launch { DriveLibraryDb.open(context).drive().active()?.let { AutoSync.schedule(context, it) } } }
    var wifi by remember { mutableStateOf(settings.getBoolean("wifi", true)) }
    var cacheMb by remember { mutableStateOf((settings.getLong("cacheBytes", STREAM_CACHE_BYTES) / (1024 * 1024)).toString()) }
    var minutes by remember { mutableStateOf("30") }
    var message by remember { mutableStateOf("") }
    var usage by remember { mutableLongStateOf(0) }
    var streamBytes by remember { mutableLongStateOf(0) }
    var clearing by remember { mutableStateOf(false) }
    var clear by remember { mutableStateOf(false) }
    LaunchedEffect(account) {
        while (true) {
            usage = withContext(Dispatchers.IO) { OfflineDownloads.usage(context, account) }
            streamBytes = withContext(Dispatchers.IO) { runCatching { streamUsage(context) }.getOrDefault(0) }
            delay(1500)
        }
    }
    Text("Downloads and storage", style = MaterialTheme.typography.titleMedium)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text("Wi-Fi / unmetered downloads only", Modifier.weight(1f))
        Switch(wifi, onCheckedChange = { wifi = it; settings.edit().putBoolean("wifi", it).apply(); refreshSync()
            scope.launch { withContext(Dispatchers.IO) {
                val dao = DriveLibraryDb.open(context).drive()
                dao.active()?.let { current -> OfflineDownloads.reconfigure(context, dao.tracks(current.accountKey)) }
            } } })
    }
    Text("Changing this preference requeues pending downloads under the new network constraint.")
    Text("Downloaded audio: ${usage / (1024 * 1024)} MiB")
    Text("Streaming cache: ${streamBytes / (1024 * 1024)} MiB")
    OutlinedTextField(cacheMb, { cacheMb = it.filter(Char::isDigit).take(4) }, label = { Text("Streaming cache limit (MiB)") }, singleLine = true)
    TextButton(onClick = {
        val limit = cacheMb.toLongOrNull() ?: return@TextButton
        settings.edit().putLong("cacheBytes", limit * 1024 * 1024).apply()
        scope.launch {
            try { withContext(Dispatchers.IO) { PlaybackBoundary.onTrimCache?.invoke() }; message = "Cache limit saved." }
            catch (_: Exception) { message = "Limit saved; cache trim failed." }
        }
    }, enabled = cacheMb.toIntOrNull()?.let { it in 16..2048 } == true) { Text("Save cache limit") }
    TextButton(onClick = { clear = true }, enabled = !clearing && !PlaybackBoundary.blocked) { Text("Clear streaming cache") }
    if (clear) AlertDialog(onDismissRequest = { clear = false }, title = { Text("Clear streaming cache?") },
        text = { Text("Playback stops while the streaming cache is cleared. Explicit downloads are retained.") },
        confirmButton = { TextButton(onClick = {
            clear = false
            scope.launch {
                if (PlaybackBoundary.blocked) return@launch
                clearing = true
                PlaybackBoundary.block(accountChange = false)
                val generation = PlaybackBoundary.generation
                try { clearStreamingCache(context); message = "Streaming cache cleared." }
                catch (e: CancellationException) { throw e }
                catch (_: Exception) { message = "Cache could not be cleared. Try again." }
                finally { PlaybackBoundary.allow(generation); clearing = false }
            }
        }) { Text("Clear") } },
        dismissButton = { TextButton(onClick = { clear = false }) { Text("Cancel") } })
    TextButton(onClick = { sync?.invoke() }, enabled = sync != null) { Text("Synchronize library now") }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text("Automatic library sync (every 12 hours)", Modifier.weight(1f))
        Switch(autoSync, onCheckedChange = { autoSync = it; settings.edit().putBoolean("autoSync", it).apply(); refreshSync() })
    }
    Text("Sleep timer", style = MaterialTheme.typography.titleMedium)
    OutlinedTextField(minutes, { minutes = it.filter(Char::isDigit).take(3) }, label = { Text("Minutes") }, singleLine = true)
    TextButton(onClick = { PlaybackBoundary.onSleep?.invoke(minutes.toInt(), false); message = "Sleep timer requested." },
        enabled = minutes.toIntOrNull()?.let { it in 1..720 } == true && PlaybackBoundary.onSleep != null) { Text("Start timer") }
    TextButton(onClick = { PlaybackBoundary.onSleep?.invoke(0, true); message = "Pause at end of track requested." },
        enabled = PlaybackBoundary.onSleep != null) { Text("End of track") }
    TextButton(onClick = { PlaybackBoundary.onSleep?.invoke(0, false); message = "Timer cancelled." },
        enabled = PlaybackBoundary.onSleep != null) { Text("Cancel timer") }
    if (message.isNotBlank()) Text(message, color = XurifyColors.Muted)
}

@Composable
internal fun AboutDetails() {
    val context = LocalContext.current
    val packageInfo = remember { context.packageManager.getPackageInfo(context.packageName, 0) }
    val version = packageInfo.versionName.orEmpty()
    val installedCode = androidx.core.content.pm.PackageInfoCompat.getLongVersionCode(packageInfo)
    val settings = OfflineDownloads.settings(context)
    val scope = rememberCoroutineScope()
    var optedIn by remember { mutableStateOf(settings.getBoolean("updates", false)) }
    var checking by remember { mutableStateOf(false) }
    var update by remember { mutableStateOf<AvailableRelease?>(null) }
    var result by remember { mutableStateOf("") }
    Text("Version $version")
    Text("Private, read-only Google Drive access. No backend, advertisements or analytics. Library, history and requested audio stay on this device.")
    TextButton(onClick = { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/realximanta/xurify"))) }) { Text("GitHub repository") }
    TextButton(onClick = { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/realximanta/xurify/blob/main/docs/PRIVACY_POLICY.md"))) }) { Text("Privacy notice") }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text("Allow GitHub update checks", Modifier.weight(1f))
        Switch(optedIn, onCheckedChange = { optedIn = it; settings.edit().putBoolean("updates", it).apply(); update = null; result = "" }, enabled = !checking)
    }
    TextButton(onClick = { scope.launch {
        checking = true
        update = null
        try { update = checkRelease(version, installedCode); result = if (update == null) "No newer release with matching APK and checksum assets." else "Newer release listed: " + update?.tag + ". Verify its checksum and signing certificate before installing." }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { result = "Update check failed. Try again later." }
        finally { checking = false }
    } }, enabled = optedIn && !checking) { Text("Check for updates") }
    if (checking) CircularProgressIndicator()
    if (result.isNotBlank()) Text(result)
    update?.let { available -> TextButton(onClick = { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(available.url))) }) { Text("View release on GitHub") } }
}

@Composable
internal fun LocalMusicContent(play: PlayTracks?) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var tracks by remember { mutableStateOf(emptyList<DriveTrack>()) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    suspend fun refresh() { tracks = withContext(Dispatchers.IO) { LocalMusic.tracks(context) } }
    LaunchedEffect(Unit) { refresh() }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) scope.launch {
            busy = true
            var success = 0
            var failed = 0
            try {
                for (uri in uris) {
                    try {
                        withContext(Dispatchers.IO) { LocalMusic.importAudio(context, uri) }
                        success++
                    } catch (e: CancellationException) { throw e }
                    catch (_: Exception) { failed++ }
                }
                refresh()
                message = "$success imported, $failed failed."
            } finally { busy = false }
        }
    }
    Text("Import audio from your device. Xurify keeps a private copy; the original is unchanged.")
    Button(onClick = { picker.launch(arrayOf("audio/*")) }, enabled = !busy) { Text("Import local audio") }
    if (busy) CircularProgressIndicator()
    if (message.isNotBlank()) Text(message)
    if (tracks.isEmpty()) Text("No imported tracks.", color = XurifyColors.Muted)
    tracks.forEach { track ->
        TextButton(onClick = { play?.invoke(tracks, track) }, enabled = play != null) { Text(track.title) }
        TextButton(onClick = {
            scope.launch {
                withContext(Dispatchers.IO) { LocalMusic.remove(context, track.fileId) }
                refresh()
            }
        }, enabled = !busy) { Text("Remove local copy") }
        HorizontalDivider()
    }
}
