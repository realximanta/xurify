@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.xurify.music.playback

import android.content.Context
import android.net.Uri
import androidx.media3.datasource.DataSpec
import androidx.work.*
import com.xurify.music.drive.*
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.UUID
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request

internal data class DownloadStatus(val state: String, val bytes: Long = 0, val total: Long = 0)

internal object OfflineDownloads {
    private val lock = Any()
    private data class Transfer(val owner: String, val job: UUID, val call: Call)
    private val transfers = mutableMapOf<String, Transfer>()
    private fun prefs(context: Context) = context.getSharedPreferences("offline-jobs", Context.MODE_PRIVATE)
    fun settings(context: Context) = context.getSharedPreferences("offline-settings", Context.MODE_PRIVATE)
    private fun accountTag(key: String) = "offline-" + playbackKey(key, "", null)
    private fun id(track: DriveTrack) = playbackKey(track.accountKey, track.fileId, track.revision)
    private fun dir(context: Context, key: String) = File(context.noBackupFilesDir, accountTag(key))
    private fun target(context: Context, track: DriveTrack) = File(dir(context, track.accountKey), id(track) + ".audio")

    fun valid(context: Context, track: DriveTrack): File? = synchronized(lock) {
        if (AccountErasure.isPending(context, track.accountKey)) return@synchronized null
        val file = target(context, track)
        val size = track.bytes ?: return@synchronized null
        file.takeIf { size > 0 && it.isFile && it.length() == size &&
            prefs(context).getString(id(track) + ".state", null) == "Complete" }
    }

    // The list UI uses cheap structural validation; only a playback opening
    // hashes the actual bytes, on Media3's loading thread, outside the lock.
    fun verifiedForPlayback(context: Context, track: DriveTrack): File? {
        val key = id(track)
        val snapshot = synchronized(lock) {
            val file = valid(context, track) ?: return null
            Triple(file, prefs(context).getString(key + ".sha256", null), file.lastModified())
        }
        val (file, expected, modified) = snapshot
        val actual = try { sha256File(file) }
        catch (e: java.io.InterruptedIOException) { Thread.currentThread().interrupt(); throw e }
        catch (_: IOException) { null }
        return synchronized(lock) {
            val p = prefs(context)
            if (valid(context, track) != file || file.lastModified() != modified ||
                p.getString(key + ".sha256", null) != expected) return@synchronized null
            if (actual == null || (expected != null && expected != actual)) {
                // Do not hand corrupt data to the decoder. Online callers can
                // stream; offline callers receive the existing unavailable error.
                if (!p.edit().remove(key + ".job").remove(key + ".sha256")
                    .putString(key + ".state", "Failed").putLong(key + ".bytes", 0).commit()) return@synchronized null
                file.delete()
                return@synchronized null
            }
            // Legacy M5 downloads already passed publication checks but had no
            // persisted SHA-256; establish their baseline on first opening.
            if (expected == null && !p.edit().putString(key + ".sha256", actual).commit()) return@synchronized null
            file
        }
    }

    fun status(context: Context, track: DriveTrack): DownloadStatus = synchronized(lock) {
        val key = id(track)
        val state = prefs(context).getString(key + ".state", "Available").orEmpty()
        DownloadStatus(if (valid(context, track) != null) "Complete" else if (state == "Complete") "Failed" else state,
            prefs(context).getLong(key + ".bytes", 0), track.bytes ?: 0)
    }

    fun enqueue(context: Context, track: DriveTrack, replace: Boolean = false) = synchronized(lock) {
        if (PlaybackBoundary.accountBlocked || AccountErasure.isPending(context, track.accountKey) || track.bytes == null || track.bytes <= 0 || valid(context, track) != null) return@synchronized
        val key = id(track)
        if (!replace && prefs(context).getString(key + ".state", "") in setOf("Queued", "Downloading")) return@synchronized
        transfers.remove(key)?.call?.cancel()
        val request = OneTimeWorkRequestBuilder<OfflineDownloadWorker>()
            .setInputData(workDataOf("account" to track.accountKey, "file" to track.fileId, "revision" to track.revision.orEmpty()))
            .setConstraints(Constraints.Builder().setRequiredNetworkType(
                if (settings(context).getBoolean("wifi", true)) NetworkType.UNMETERED else NetworkType.CONNECTED).build())
            .addTag(accountTag(track.accountKey)).setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS).build()
        if (!prefs(context).edit().putString(key + ".job", request.id.toString()).putString(key + ".owner", accountTag(track.accountKey))
                .putString(key + ".state", "Queued").putLong(key + ".bytes", 0).remove(key + ".sha256").commit()) return@synchronized
        WorkManager.getInstance(context).enqueueUniqueWork(key, ExistingWorkPolicy.REPLACE, request)
    }

    fun cancel(context: Context, track: DriveTrack) = synchronized(lock) {
        val key = id(track)
        if (valid(context, track) != null) return@synchronized
        transfers.remove(key)?.call?.cancel()
        prefs(context).edit().remove(key + ".job").putString(key + ".state", "Cancelled").putLong(key + ".bytes", 0).commit()
        WorkManager.getInstance(context).cancelUniqueWork(key)
        dir(context, track.accountKey).listFiles()?.filter { it.name.startsWith(key + ".") && it.name.endsWith(".part") }?.forEach { it.delete() }
    }

    fun remove(context: Context, track: DriveTrack) = synchronized(lock) {
        val key = id(track)
        transfers.remove(key)?.call?.cancel()
        if (!prefs(context).edit().remove(key + ".job").remove(key + ".state").remove(key + ".bytes").remove(key + ".owner").remove(key + ".sha256").commit()) return@synchronized
        WorkManager.getInstance(context).cancelUniqueWork(key)
        dir(context, track.accountKey).listFiles()?.filter { it.name.startsWith(key + ".") }?.forEach { it.delete() }
    }

    fun stopAccount(context: Context, account: String, erase: Boolean): Operation = synchronized(lock) {
        val tag = accountTag(account)
        transfers.values.filter { it.owner == tag }.forEach { it.call.cancel() }
        transfers.entries.removeAll { it.value.owner == tag }
        val p = prefs(context)
        val edit = p.edit()
        p.all.filter { it.key.endsWith(".owner") && it.value == tag }.keys.forEach { owner ->
            val key = owner.removeSuffix(".owner")
            edit.remove(key + ".job")
            if (erase) edit.remove(owner).remove(key + ".state").remove(key + ".bytes").remove(key + ".sha256")
            else if (p.getString(key + ".state", "") != "Complete") edit.putString(key + ".state", "Cancelled").putLong(key + ".bytes", 0)
        }
        check(edit.commit())
        val cancellation = WorkManager.getInstance(context).cancelAllWorkByTag(tag)
        if (erase) {
            val folder = dir(context, account)
            check(!folder.exists() || folder.deleteRecursively())
        } else dir(context, account).listFiles()?.filter { it.name.endsWith(".part") }?.forEach { it.delete() }
        cancellation
    }

    // Reconcile the tiny process-death gap between metadata commit and WorkManager enqueue.
    // Do not recreate terminal failures or cancelled work.
    suspend fun reconcile(context: Context, tracks: List<DriveTrack>) = withContext(Dispatchers.IO) {
        for (track in tracks) {
            currentCoroutineContext().ensureActive()
            val key = id(track)
            val job = synchronized(lock) {
                if (prefs(context).getString(key + ".state", "") !in setOf("Queued", "Downloading")) null
                else prefs(context).getString(key + ".job", null)?.let { runCatching { UUID.fromString(it) }.getOrNull() }
            } ?: continue
            val info = WorkManager.getInstance(context).getWorkInfoById(job).get()
            synchronized(lock) {
                if (!current(context, track, job) || PlaybackBoundary.accountBlocked) return@synchronized
                when {
                    info == null -> enqueue(context, track, replace = true)
                    info.state.isFinished && valid(context, track) == null ->
                        progress(context, track, job, if (info.state == WorkInfo.State.CANCELLED) "Cancelled" else "Failed", 0)
                }
            }
        }
    }

    fun reconfigure(context: Context, tracks: List<DriveTrack>) = synchronized(lock) {
        for (track in tracks) {
            if (status(context, track).state in setOf("Queued", "Downloading")) enqueue(context, track, replace = true)
        }
    }

    internal fun attach(context: Context, track: DriveTrack, job: UUID, call: Call) = synchronized(lock) {
        if (!current(context, track, job)) {
            call.cancel()
            throw CancellationException()
        }
        transfers.put(id(track), Transfer(accountTag(track.accountKey), job, call))?.call?.cancel()
        Unit
    }

    internal fun detach(track: DriveTrack, job: UUID) = synchronized(lock) {
        if (transfers[id(track)]?.job == job) transfers.remove(id(track))
        Unit
    }

    fun usage(context: Context, account: String?): Long = synchronized(lock) {
        account?.let { dir(context, it).listFiles()?.filter { file -> file.name.endsWith(".audio") }?.sumOf { file -> file.length() } } ?: 0
    }

    internal fun current(context: Context, track: DriveTrack, job: UUID): Boolean = synchronized(lock) {
        !AccountErasure.isPending(context, track.accountKey) &&
            prefs(context).getString(id(track) + ".job", null) == job.toString()
    }

    internal fun progress(context: Context, track: DriveTrack, job: UUID, state: String, bytes: Long): Boolean = synchronized(lock) {
        if (!current(context, track, job)) return@synchronized false
        prefs(context).edit().putString(id(track) + ".state", state).putLong(id(track) + ".bytes", bytes).commit()
    }

    internal fun openPartial(context: Context, track: DriveTrack, job: UUID): Pair<File, FileOutputStream> = synchronized(lock) {
        check(current(context, track, job))
        val folder = dir(context, track.accountKey)
        check(folder.isDirectory || folder.mkdirs())
        val partial = File(folder, id(track) + "." + job + ".part")
        if (folder.usableSpace < (track.bytes ?: Long.MAX_VALUE)) throw IOException("Insufficient storage")
        partial to FileOutputStream(partial)
    }

    internal fun publish(context: Context, track: DriveTrack, job: UUID, partial: File, digest: String? = null): Boolean = synchronized(lock) {
        if (!current(context, track, job) || !completeDownload(partial.length(), track.bytes) ||
            partial != File(dir(context, track.accountKey), id(track) + "." + job + ".part")) return@synchronized false
        val checksum = digest ?: sha256File(partial)
        if (!checksum.matches(Regex("[0-9a-f]{64}"))) return@synchronized false
        val file = target(context, track)
        if (!partial.renameTo(file)) return@synchronized false
        val key = id(track)
        val saved = prefs(context).edit().putString(key + ".state", "Complete")
            .putLong(key + ".bytes", file.length()).putString(key + ".sha256", checksum).commit()
        if (!saved) file.delete()
        saved
    }
}

private fun sha256File(file: File): String {
    val digest = MessageDigest.getInstance("SHA-256")
    file.inputStream().use { input ->
        val buffer = ByteArray(64 * 1024)
        while (true) {
            if (Thread.currentThread().isInterrupted) throw java.io.InterruptedIOException()
            val count = input.read(buffer)
            if (count < 0) break
            digest.update(buffer, 0, count)
        }
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}

internal fun completeDownload(actual: Long, expected: Long?): Boolean = expected != null && expected > 0 && actual == expected

class OfflineDownloadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val key = inputData.getString("account") ?: return@withContext Result.failure()
        val file = inputData.getString("file") ?: return@withContext Result.failure()
        val revision = inputData.getString("revision") ?: return@withContext Result.failure()
        val dao = DriveLibraryDb.open(applicationContext).drive()
        val track = dao.track(key, file)?.takeIf { it.revision.orEmpty() == revision } ?: return@withContext Result.failure()
        val store = OfflineDownloads
        suspend fun allowed(): Boolean = dao.active()?.accountKey == key && !PlaybackBoundary.accountBlocked &&
            dao.track(key, file)?.let { it.revision.orEmpty() == revision } == true && store.current(applicationContext, track, id)
        if (!allowed()) return@withContext Result.failure()
        val api = DriveApi()
        val access = DrivePlaybackAccess(dao, GoogleDriveAuthorization(applicationContext), api, forDownload = true,
            erasing = { AccountErasure.isPending(applicationContext, it) })
        val spec = DataSpec.Builder().setUri(Uri.parse(track.mediaItem().mediaId))
            .setKey(playbackKey(key, file, track.revision)).build()
        val client = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
            .retryOnConnectionFailure(false).connectTimeout(15, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).build()
        var partial: File? = null
        try {
            if (!store.progress(applicationContext, track, id, "Downloading", 0)) return@withContext Result.failure()
            var token = access.tokenFor(spec)
            val remote = api.mediaRevision(token, file)
            if (remote.revision.orEmpty() != revision || remote.bytes != track.bytes) throw IOException("Remote revision changed")
            val digest = MessageDigest.getInstance("MD5")
            val sha256 = MessageDigest.getInstance("SHA-256")
            fun request(): okhttp3.Response {
                val call = client.newCall(Request.Builder().url(driveMediaUrl(file))
                    .header("Authorization", "Bearer ${token.value}").header("Accept-Encoding", "identity").build())
                store.attach(applicationContext, track, id, call)
                return call.execute()
            }
            var response = request()
            if (response.code == 401) {
                response.close()
                token = access.tokenFor(spec, token)
                response = request()
            }
            response.use { result ->
                if (result.code == 401 || result.code == 403 || result.code == 404) throw PlaybackAuthorizationException()
                if (result.code != 200) throw IOException("Download failed")
                val body = result.body ?: throw IOException("Missing audio")
                val expected = track.bytes ?: throw IOException("Unknown size")
                if (body.contentLength() >= 0 && body.contentLength() != expected) throw IOException("Size mismatch")
                val opened = store.openPartial(applicationContext, track, id)
                partial = opened.first
                opened.second.use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var count = 0L
                    var last = 0L
                    body.byteStream().use { input ->
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            if (isStopped || !allowed()) throw CancellationException()
                            val n = input.read(buffer)
                            if (n < 0) break
                            count += n
                            if (count > expected) throw IOException("Size mismatch")
                            output.write(buffer, 0, n)
                            digest.update(buffer, 0, n)
                            sha256.update(buffer, 0, n)
                            if (count - last >= 256 * 1024) {
                                if (!store.progress(applicationContext, track, id, "Downloading", count)) throw CancellationException()
                                last = count
                            }
                        }
                    }
                    if (!completeDownload(count, expected)) throw IOException("Incomplete download")
                    output.fd.sync()
                }
            }
            val md5 = digest.digest().joinToString("") { "%02x".format(it) }
            if (remote.md5 != null && !remote.md5.equals(md5, ignoreCase = true)) throw IOException("Checksum mismatch")
            if (api.mediaRevision(token, file) != remote) throw IOException("Remote revision changed")
            val checksum = sha256.digest().joinToString("") { "%02x".format(it) }
            if (!allowed() || !store.publish(applicationContext, track, id, checkNotNull(partial), checksum)) throw CancellationException()
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (_: PlaybackAuthorizationException) {
            store.progress(applicationContext, track, id, "Reconnect", 0)
            Result.failure()
        } catch (e: DriveFailure) {
            val retry = runAttemptCount < 2 && allowed() &&
                e.issue in setOf(DriveIssue.Offline, DriveIssue.Server, DriveIssue.Throttled)
            store.progress(applicationContext, track, id,
                if (e.issue == DriveIssue.Authorization) "Reconnect" else if (retry) "Queued" else "Failed", 0)
            if (retry) Result.retry() else Result.failure()
        } catch (_: Exception) {
            val retry = runAttemptCount < 2 && allowed()
            store.progress(applicationContext, track, id, if (retry) "Queued" else "Failed", 0)
            if (retry) Result.retry() else Result.failure()
        } finally {
            store.detach(track, id)
            partial?.delete()
        }
    }
}
