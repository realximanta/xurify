package com.xurify.music.drive

import android.content.Context
import androidx.work.*
import androidx.room.withTransaction
import com.xurify.music.playback.AccountErasure
import java.util.UUID
import com.xurify.music.playback.OfflineDownloads
import com.xurify.music.playback.PlaybackBoundary
import com.xurify.music.playback.playbackKey
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

// The short cleanup must survive ViewModel cancellation. Read the committed account
// again; never restore an uncommitted folder or a superseded account generation.
internal suspend fun <T> withForegroundSyncSchedule(
    accountKey: String,
    stop: () -> Unit,
    active: suspend () -> DriveAccount?,
    canRestore: () -> Boolean,
    schedule: (DriveAccount) -> Unit,
    scan: suspend () -> T,
): T {
    try {
        stop()
        return scan()
    } finally {
        withContext(NonCancellable) {
            val committed = active()
            if (committed?.accountKey == accountKey && canRestore()) schedule(committed)
        }
    }
}

internal object AutoSync {
    private fun name(key: String) = "sync-" + playbackKey(key, "", null)
    private fun epochs(context: Context) = context.getSharedPreferences("sync-epochs", Context.MODE_PRIVATE)
    internal fun isCurrent(context: Context, key: String, epoch: String): Boolean =
        !AccountErasure.isPending(context, key) && epochs(context).getString(name(key), null) == epoch

    fun stop(context: Context, key: String): Operation {
        check(epochs(context).edit().remove(name(key)).commit())
        return WorkManager.getInstance(context).cancelUniqueWork(name(key))
    }
    fun schedule(context: Context, account: DriveAccount) {
        val root = account.rootId
        val prefs = OfflineDownloads.settings(context)
        if (root == null || !prefs.getBoolean("autoSync", false) || AccountErasure.isPending(context, account.accountKey)) {
            stop(context, account.accountKey)
            return
        }
        val epoch = UUID.randomUUID().toString()
        check(epochs(context).edit().putString(name(account.accountKey), epoch).commit())
        val job = PeriodicWorkRequestBuilder<LibrarySyncWorker>(12, TimeUnit.HOURS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(
                if (prefs.getBoolean("wifi", true)) NetworkType.UNMETERED else NetworkType.CONNECTED).build())
            .setInputData(workDataOf("account" to account.accountKey, "root" to root, "epoch" to epoch)).build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(name(account.accountKey), ExistingPeriodicWorkPolicy.UPDATE, job)
    }
}

class LibrarySyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val key = inputData.getString("account") ?: return Result.failure()
        val root = inputData.getString("root") ?: return Result.failure()
        val epoch = inputData.getString("epoch") ?: return Result.success()
        if (!AutoSync.isCurrent(applicationContext, key, epoch)) return Result.success()
        val db = DriveLibraryDb.open(applicationContext)
        val dao = db.drive()
        val account = dao.active()?.takeIf { it.accountKey == key && it.rootId == root } ?: return Result.success()
        if (!OfflineDownloads.settings(applicationContext).getBoolean("autoSync", false)) return Result.success()
        val generation = PlaybackBoundary.accountGeneration
        val auth = GoogleDriveAuthorization(applicationContext)
        val api = DriveApi()
        suspend fun verifyCurrent() {
            currentCoroutineContext().ensureActive()
            if (isStopped || PlaybackBoundary.accountBlocked || generation != PlaybackBoundary.accountGeneration ||
                !AutoSync.isCurrent(applicationContext, key, epoch) ||
                dao.active()?.let { it.accountKey == key && it.rootId == root } != true ||
                !OfflineDownloads.settings(applicationContext).getBoolean("autoSync", false)) throw CancellationException()
        }
        suspend fun token(): DriveToken {
            verifyCurrent()
            val grant = auth.request(account.email) as? GoogleGrant.Ready ?: throw DriveFailure(DriveIssue.Authorization)
            api.identity(grant.token).verifyAccount(account.email, key)
            return grant.token
        }
        return try {
            var access = token()
            suspend fun <T> request(block: suspend (DriveToken) -> T): T {
                verifyCurrent()
                return try { block(access) } catch (e: DriveFailure) {
                    if (e.issue != DriveIssue.Authorization) throw e
                    auth.clear(access)
                    access = token()
                    block(access)
                }
            }
            val folder = request { api.folder(it, root) }
            val tracks = DriveScanner(object : DriveDirectory {
                override suspend fun page(parent: String, next: String?, foldersOnly: Boolean) =
                    request { api.page(it, parent, next, foldersOnly) }
            }).scanTracks(key, folder)
            if (request { api.folder(it, folder.id) } != folder) throw DriveFailure(DriveIssue.InvalidResponse)
            db.withTransaction {
                verifyCurrent()
                dao.replaceIfRoot(key, root, folder, tracks, System.currentTimeMillis())
            }
            Result.success()
        } catch (e: CancellationException) { throw e }
        catch (e: DriveFailure) {
            if (e.issue in setOf(DriveIssue.Offline, DriveIssue.Server, DriveIssue.Throttled) && runAttemptCount < 2)
                Result.retry() else Result.failure()
        } catch (_: Exception) { Result.failure() }
    }
}
