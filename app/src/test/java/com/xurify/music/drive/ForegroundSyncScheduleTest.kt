package com.xurify.music.drive

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.*
import org.junit.Test

class ForegroundSyncScheduleTest {
    private val old = DriveAccount("a", "fixture@example.test", "old", "Old")
    private val updated = old.copy(rootId = "new", rootName = "New")

    @Test
    fun cancellationRestoresCommittedRootDespiteSuspendingRead() = runBlocking {
        val entered = CompletableDeferred<Unit>()
        var stopped = false
        var restored: DriveAccount? = null
        val job = launch {
            withForegroundSyncSchedule("a", { stopped = true }, { yield(); old }, { true },
                { restored = it }) {
                entered.complete(Unit)
                awaitCancellation()
            }
        }
        entered.await()
        job.cancelAndJoin()
        assertTrue(job.isCancelled)
        assertTrue(stopped)
        assertEquals(old, restored)
    }

    @Test
    fun failureAndSuccessRestoreOnlyCommittedRoot() = runBlocking {
        var committed = old
        val restored = mutableListOf<DriveAccount>()
        val failure = runCatching {
            withForegroundSyncSchedule("a", {}, { committed }, { true }, { restored.add(it) }) {
                throw DriveFailure(DriveIssue.Offline)
            }
        }.exceptionOrNull()
        assertEquals(DriveIssue.Offline, (failure as DriveFailure).issue)
        withForegroundSyncSchedule("a", {}, { committed }, { true }, { restored.add(it) }) {
            committed = updated
        }
        assertEquals(listOf(old, updated), restored)
    }

    @Test
    fun cancellationDoesNotResurrectRemovedSwitchedOrSupersededAccount() = runBlocking {
        for ((active, allowed) in listOf(null to true, old.copy(accountKey = "b") to true, old to false)) {
            val entered = CompletableDeferred<Unit>()
            var restored = false
            val job = launch {
                withForegroundSyncSchedule("a", {}, { yield(); active }, { allowed }, { restored = true }) {
                    entered.complete(Unit)
                    awaitCancellation()
                }
            }
            entered.await()
            job.cancelAndJoin()
            assertFalse(restored)
        }
    }
}
