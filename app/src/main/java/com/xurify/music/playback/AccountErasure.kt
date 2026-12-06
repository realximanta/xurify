package com.xurify.music.playback

import android.content.Context
import com.xurify.music.drive.AutoSync
import com.xurify.music.drive.DriveDao
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// Private deletion journal survives a killed process. Access is denied while
// any step is incomplete; repeated cleanup is idempotent.
internal object AccountErasure {
    data class Pending(val key: String, val email: String?)
    private fun prefs(context: Context) = context.getSharedPreferences("pending-account-erasure", Context.MODE_PRIVATE)
    fun pending(context: Context): Pending? {
        val p = prefs(context)
        return p.getString("key", null)?.let { Pending(it, p.getString("email", null)) }
    }
    fun isPending(context: Context, key: String): Boolean = pending(context)?.key == key

    fun begin(context: Context, key: String, email: String) {
        check(pending(context)?.key.let { it == null || it == key })
        check(prefs(context).edit().putString("key", key).putString("email", email).commit())
    }

    suspend fun eraseLocal(context: Context, dao: DriveDao, key: String) {
        check(isPending(context, key) && PlaybackBoundary.blocked)
        // Remove the active partition before any suspension that could leave
        // old jobs eligible after process restart. The journal also gates reads.
        dao.removeAccount(key)
        withContext(Dispatchers.IO) {
            AutoSync.stop(context, key).result.get()
            OfflineDownloads.stopAccount(context, key, true).result.get()
            check(context.getSharedPreferences("playback-queue", Context.MODE_PRIVATE).edit()
                .remove(playbackKey(key, "queue", null)).commit())
            ResumePositions.erase(context, key)
        }
        clearStreamingCache(context)
    }

    fun complete(context: Context, key: String) {
        check(isPending(context, key))
        check(prefs(context).edit().clear().commit())
    }
}
