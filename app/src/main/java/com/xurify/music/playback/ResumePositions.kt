package com.xurify.music.playback

import android.content.Context
import android.net.Uri

// Prefixing by account allows deletion even for tracks removed/revised by a rescan.
// Previous versions stored a one-way hash of the entire media ID; those legacy
// entries cannot be attributed after a track disappears.
internal object ResumePositions {
    private fun prefs(context: Context) = context.getSharedPreferences("playback-resume", Context.MODE_PRIVATE)
    private fun prefix(account: String) = "account-" + playbackKey(account, "", null) + ":"
    private fun key(id: String): String? {
        val uri = Uri.parse(id)
        if (uri.scheme != "xurify" || uri.authority !in setOf("drive", "local") || uri.pathSegments.size != 2) return null
        val account = uri.pathSegments[0]
        if ((uri.authority == "local") != (account == LOCAL_ACCOUNT)) return null
        return prefix(account) + playbackKey(id, "", null)
    }
    fun read(context: Context, id: String): Long {
        val key = key(id) ?: return 0
        return prefs(context).getLong(key, prefs(context).getLong(playbackKey(id, "", null), 0)).coerceAtLeast(0)
    }
    fun write(context: Context, id: String, position: Long) {
        val key = key(id) ?: return
        prefs(context).edit().putLong(key, position.coerceAtLeast(0)).remove(playbackKey(id, "", null)).apply()
    }
    fun erase(context: Context, account: String) {
        val p = prefs(context)
        val edit = p.edit()
        val prefix = prefix(account)
        // Other accounts' newly namespaced resume positions are preserved.
        p.all.keys.filter { it.startsWith(prefix) || it.matches(Regex("[0-9a-f]{64}")) }.forEach { edit.remove(it) }
        check(edit.commit())
    }
}
