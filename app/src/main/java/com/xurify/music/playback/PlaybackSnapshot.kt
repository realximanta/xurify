package com.xurify.music.playback

import org.json.JSONArray
import org.json.JSONObject

internal data class PlaybackSnapshot(
    val items: List<String>,
    val current: String,
    val position: Long,
    val shuffle: Boolean,
    val repeat: Int,
) {
    fun encode(): String = JSONObject().put("items", JSONArray(items)).put("current", current)
        .put("position", position).put("shuffle", shuffle).put("repeat", repeat).toString()
    fun <T> resolve(available: Map<String, T>): Pair<List<T>, Int>? {
        val ids = items.distinct().filter(available::containsKey)
        val index = ids.indexOf(current)
        if (index < 0) return null
        return ids.map { available.getValue(it) } to index
    }
    companion object {
        fun decode(raw: String): PlaybackSnapshot? = runCatching {
            val json = JSONObject(raw)
            val ids = json.getJSONArray("items")
            val items = List(ids.length()) { ids.getString(it) }
            val current = json.getString("current")
            require(current in items)
            PlaybackSnapshot(items, current, json.optLong("position").coerceAtLeast(0),
                json.optBoolean("shuffle"), json.optInt("repeat").coerceIn(0, 2))
        }.getOrNull()
    }
}

internal fun computeSleepDeadline(now: Long, minutes: Int): Long =
    if (minutes in 1..720) now + minutes * 60_000L else 0

internal fun sleepExpired(deadline: Long, now: Long): Boolean = deadline > 0 && now >= deadline
