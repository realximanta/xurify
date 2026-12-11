package com.xurify.music.drive

import com.xurify.music.playback.PlaybackBoundary
import com.xurify.music.playback.OfflineDownloads
import com.xurify.music.playback.AccountErasure
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.google.android.gms.common.api.ApiException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import androidx.room.withTransaction

internal enum class DriveStatus { Disconnected, Cached, Connected, Reauthorize }
internal enum class DriveWork { Loading, Picking, Authorizing, WaitingConsent, Browsing, Syncing, Disconnecting }

internal data class DriveUiState(
    val account: DriveAccount? = null,
    val status: DriveStatus = DriveStatus.Disconnected,
    val work: DriveWork? = null,
    val error: DriveIssue? = null,
    val cancelled: Boolean = false,
    val path: List<DriveFolder> = emptyList(),
    val folders: List<DriveFolder> = emptyList(),
    val folderLoaded: Boolean = false,
    val tracks: List<DriveTrack> = emptyList(),
)

internal class DriveViewModel(
    private val auth: GoogleDriveAuthorization,
    private val api: DriveApi,
    private val dao: DriveDao,
    private val libraryDao: LibraryDao,
    private val context: Context,
) : ViewModel() {
    private val mutableState = MutableStateFlow(DriveUiState())
    val state = mutableState.asStateFlow()
    @OptIn(ExperimentalCoroutinesApi::class)
    val library = state.map { it.libraryKey() }.distinctUntilChanged().flatMapLatest { key ->
        if (key == null) flowOf(LibrarySnapshot()) else libraryDao.observe(key)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LibrarySnapshot())

    fun editLibrary(key: String, edit: suspend LibraryDao.() -> Unit) {
        if (state.value.libraryKey() != key) return
        viewModelScope.launch {
            try {
                if (state.value.libraryKey() == key) libraryDao.edit()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (state.value.libraryKey() == key) mutableState.update { it.copy(error = DriveIssue.Local) }
            }
        }
    }
    private val consent = MutableStateFlow<PendingIntent?>(null)
    val consentRequest = consent.asStateFlow()

    // Only a verified token may be bound to the active Room account. Tokens never enter saved state.
    private var session: Pair<String, DriveToken>? = null
    private var attempt: Attempt? = null

    init {
        run(DriveWork.Loading) {
            AccountErasure.pending(context)?.let { finishErasure(it) }
            val saved = dao.active() ?: return@run
            load(saved, DriveStatus.Cached)
            AutoSync.schedule(context, saved)
            acquire(saved)
        }
    }

    fun chooseAccount(): Intent? {
        if (state.value.work != null) return null
        AccountErasure.pending(context)?.let { pending ->
            run(DriveWork.Disconnecting) { finishErasure(pending) }
            return null
        }
        PlaybackBoundary.block()
        try {
            state.value.account?.let { OfflineDownloads.stopAccount(context, it.accountKey, false); AutoSync.stop(context, it.accountKey) }
        } catch (_: Exception) {
            PlaybackBoundary.allow()
            mutableState.update { it.copy(error = DriveIssue.Local) }
            return null
        }
        session = null
        mutableState.update {
            it.copy(work = DriveWork.Picking, error = null, cancelled = false, tracks = emptyList(), path = emptyList(),
                folders = emptyList(), folderLoaded = false)
        }
        return try {
            auth.accountPicker()
        } catch (_: RuntimeException) {
            recoverInteractive(DriveIssue.Authorization)
            null
        }
    }

    fun pickerResult(data: Intent?) {
        if (state.value.work != DriveWork.Picking) return
        val email = auth.selectedEmail(data)
        if (email == null) recoverInteractive(null)
        else authorize(Attempt(email, null), DriveWork.Picking)
    }

    fun reauthorize() {
        if (AccountErasure.pending(context) != null) return
        val account = state.value.account ?: return
        authorize(Attempt(account.email, account.accountKey))
    }

    private fun authorize(selection: Attempt, previous: DriveWork? = null) {
        run(DriveWork.Authorizing, previous) {
            try {
                when (val grant = auth.request(selection.email)) {
                    is GoogleGrant.Ready -> accept(selection, grant.token)
                    is GoogleGrant.Consent -> {
                        attempt = selection
                        mutableState.update { it.copy(work = DriveWork.WaitingConsent) }
                        consent.value = grant.pendingIntent
                    }
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                restoreAfterAttempt(e.asIssue())
            }
        }
    }

    fun consumeConsent(request: PendingIntent): Boolean = consent.compareAndSet(request, null)

    fun consentResult(data: Intent?) {
        val selection = attempt ?: return
        if (state.value.work != DriveWork.WaitingConsent) return
        attempt = null
        consent.value = null
        run(DriveWork.Authorizing, DriveWork.WaitingConsent) {
            try {
                if (data == null) restoreAfterAttempt(null) else accept(selection, auth.consentResult(data))
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                restoreAfterAttempt(e.asIssue())
            }
        }
    }

    fun pickerUnavailable() {
        if (state.value.work == DriveWork.Picking) recoverInteractive(DriveIssue.Authorization)
    }

    private suspend fun accept(selection: Attempt, token: DriveToken) {
        val identity = try {
            verify(selection, token)
        } catch (e: DriveFailure) {
            if (e.issue == DriveIssue.Authorization) auth.clear(token)
            throw e
        }
        val account = dao.activate(identity)
        load(account, DriveStatus.Connected)
        AutoSync.schedule(context, account)
        session = account.accountKey to token
        PlaybackBoundary.allow()
    }

    private suspend fun verify(selection: Attempt, token: DriveToken): DriveIdentity =
        api.identity(token).verifyAccount(selection.email, selection.key)

    private suspend fun acquire(account: DriveAccount): DriveToken {
        val selection = Attempt(account.email, account.accountKey)
        var token = requestSilent(account.email)
        try {
            verify(selection, token)
        } catch (e: DriveFailure) {
            if (e.issue != DriveIssue.Authorization) throw e
            auth.clear(token)
            token = requestSilent(account.email)
            verify(selection, token)
        }
        session = account.accountKey to token
        PlaybackBoundary.allow()
        mutableState.update { it.copy(status = DriveStatus.Connected) }
        return token
    }

    private suspend fun requestSilent(email: String): DriveToken = when (val grant = auth.request(email)) {
        is GoogleGrant.Ready -> grant.token
        is GoogleGrant.Consent -> throw DriveFailure(DriveIssue.Authorization)
    }

    private suspend fun <T> usingToken(account: DriveAccount, task: suspend (DriveToken) -> T): T {
        val token = session?.takeIf { it.first == account.accountKey }?.second ?: acquire(account)
        try {
            return task(token).also { mutableState.update { it.copy(status = DriveStatus.Connected) } }
        } catch (e: DriveFailure) {
            if (e.issue != DriveIssue.Authorization) throw e
            session = null
            auth.clear(token)
            return task(acquire(account))
        }
    }

    fun browse(root: DriveFolder) = browsePath(listOf(root))

    fun openFolder(folder: DriveFolder) {
        val current = state.value
        if (current.folderLoaded && folder in current.folders) browsePath(current.path + folder)
    }

    fun upFolder() {
        val current = state.value
        if (current.work != null) return
        if (current.path.size > 1) browsePath(current.path.dropLast(1)) else closeBrowser()
    }

    fun closeBrowser() {
        if (state.value.work != null) return
        mutableState.update { it.copy(path = emptyList(), folders = emptyList(), folderLoaded = false, error = null) }
    }

    fun reloadFolder() {
        val path = state.value.path
        if (path.isNotEmpty()) browsePath(path)
    }

    private fun browsePath(path: List<DriveFolder>) {
        val account = state.value.account ?: return
        run(DriveWork.Browsing) {
            mutableState.update { it.copy(path = path, folders = emptyList(), folderLoaded = false) }
            val folders = scanner(account).folders(path.last().id)
            mutableState.update { it.copy(folders = folders, folderLoaded = true) }
        }
    }

    fun useFolder() {
        val state = state.value
        if (state.folderLoaded) state.path.lastOrNull()?.let { sync(it.id) }
    }

    fun sync() = state.value.account?.rootId?.let(::sync)

    private fun sync(root: String) {
        val account = state.value.account ?: return
        run(DriveWork.Syncing) {
            // Invalidate older periodic work before taking a new snapshot, including same-root refreshes.
            AutoSync.stop(context, account.accountKey)
            try {
                val verifiedRoot = usingToken(account) { api.folder(it, root) }
                val tracks = scanner(account).scanTracks(account.accountKey, verifiedRoot)
                val finalRoot = usingToken(account) { api.folder(it, verifiedRoot.id) }
                if (finalRoot != verifiedRoot) throw DriveFailure(DriveIssue.InvalidResponse)
                val updated = DriveLibraryDb.open(context).withTransaction {
                    currentCoroutineContext().ensureActive()
                    if (AccountErasure.isPending(context, account.accountKey))
                        throw DriveFailure(DriveIssue.WrongAccount)
                    dao.replaceIfRoot(account.accountKey, account.rootId, verifiedRoot, tracks, System.currentTimeMillis())
                }
                load(updated, DriveStatus.Connected)
            } finally {
                // Resume the opt-in schedule for the committed root, never an uncommitted selection.
                currentCoroutineContext().ensureActive()
                val current = dao.active()
                if (current?.accountKey == account.accountKey && !AccountErasure.isPending(context, account.accountKey))
                    AutoSync.schedule(context, current)
            }
        }
    }

    private fun scanner(account: DriveAccount) = DriveScanner(object : DriveDirectory {
        override suspend fun page(parent: String, next: String?, foldersOnly: Boolean) =
            usingToken(account) { api.page(it, parent, next, foldersOnly) }
    })

    fun disconnect() {
        val account = state.value.account ?: return
        run(DriveWork.Disconnecting) {
            PlaybackBoundary.block()
            session = null
            AccountErasure.begin(context, account.accountKey, account.email)
            finishErasure(checkNotNull(AccountErasure.pending(context)))
        }
    }

    private suspend fun finishErasure(pending: AccountErasure.Pending) {
        if (!PlaybackBoundary.accountBlocked) PlaybackBoundary.block()
        session = null
        mutableState.update { DriveUiState(work = it.work) }
        AccountErasure.eraseLocal(context, dao, pending.key)
        var revocationFailed = false
        try {
            val email = pending.email ?: throw DriveFailure(DriveIssue.Revocation)
            auth.revoke(email)
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            revocationFailed = true
        }
        AccountErasure.complete(context, pending.key)
        PlaybackBoundary.allow()
        if (revocationFailed) mutableState.update { it.copy(error = DriveIssue.Revocation) }
    }

    private fun recoverInteractive(issue: DriveIssue?) {
        run(DriveWork.Authorizing, DriveWork.Picking) { restoreAfterAttempt(issue) }
    }

    private suspend fun restoreAfterAttempt(issue: DriveIssue?) {
        session = null
        val saved = dao.active()
        if (saved != null) {
            val status = if (issue == DriveIssue.Authorization || issue == DriveIssue.WrongAccount) {
                DriveStatus.Reauthorize
            } else DriveStatus.Cached
            load(saved, status, showTracks = issue != DriveIssue.WrongAccount)
            if (issue != DriveIssue.WrongAccount) AutoSync.schedule(context, saved)
            if (issue != DriveIssue.WrongAccount) PlaybackBoundary.allow()
        } else {
            mutableState.update { DriveUiState(work = it.work) }
            PlaybackBoundary.allow()
        }
        mutableState.update { it.copy(error = issue, cancelled = issue == null) }
    }

    private suspend fun load(account: DriveAccount, status: DriveStatus, showTracks: Boolean = true) {
        val tracks = if (showTracks) dao.tracks(account.accountKey) else emptyList()
        mutableState.update { DriveUiState(account = account, status = status, work = it.work, tracks = tracks) }
        if (showTracks && !PlaybackBoundary.accountBlocked) viewModelScope.launch {
            try { OfflineDownloads.reconcile(context, tracks) }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { /* pending jobs can be retried from Downloads */ }
        }
    }

    private fun run(work: DriveWork, previous: DriveWork? = null, operation: suspend () -> Unit) {
        if (state.value.work != previous) return
        mutableState.update { it.copy(work = work, error = null, cancelled = false) }
        viewModelScope.launch {
            try {
                operation()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val issue = e.asIssue()
                if (issue == DriveIssue.Authorization || issue == DriveIssue.WrongAccount) session = null
                if (issue == DriveIssue.WrongAccount) PlaybackBoundary.block()
                mutableState.update {
                    it.copy(
                        error = issue,
                        status = when {
                            it.account == null -> it.status
                            issue == DriveIssue.Authorization || issue == DriveIssue.WrongAccount -> DriveStatus.Reauthorize
                            issue == DriveIssue.Offline -> DriveStatus.Cached
                            else -> it.status
                        },
                        tracks = if (issue == DriveIssue.WrongAccount) emptyList() else it.tracks,
                        folders = if (issue == DriveIssue.WrongAccount) emptyList() else it.folders,
                        folderLoaded = issue != DriveIssue.WrongAccount && it.folderLoaded,
                    )
                }
            } finally {
                mutableState.update { if (it.work == work) it.copy(work = null) else it }
            }
        }
    }

    private class Attempt(val email: String, val key: String?)

    companion object {
        fun factory(context: Context): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val db = DriveLibraryDb.open(context)
                DriveViewModel(GoogleDriveAuthorization(context), DriveApi(), db.drive(), db.library(), context.applicationContext)
            }
        }
    }
}

private fun Exception.asIssue(): DriveIssue = when (this) {
    is DriveFailure -> issue
    is ApiException -> DriveIssue.Authorization
    else -> DriveIssue.Local
}

internal fun DriveUiState.libraryKey(): String? =
    if (error == DriveIssue.WrongAccount || work in setOf(DriveWork.Picking, DriveWork.Authorizing,
            DriveWork.WaitingConsent, DriveWork.Disconnecting)) null
    else account?.accountKey
