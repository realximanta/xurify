package com.xurify.music.playback

import com.xurify.music.ui.newestApkRelease
import com.xurify.music.ui.releaseVersion
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class M5ContractsTest {
    @Test fun onlyCompleteNonEmptyDownloadsAreAccepted() {
        assertTrue(completeDownload(8, 8))
        assertFalse(completeDownload(7, 8))
        assertFalse(completeDownload(9, 8))
        assertFalse(completeDownload(0, 0))
        assertFalse(completeDownload(8, null))
    }
    @Test fun queueRoundTripPreservesOrderAndFlagsAndFiltersMissingTracks() {
        val initial = PlaybackSnapshot(listOf("a", "removed", "b"), "b", 4200, true, 2)
        val restored = PlaybackSnapshot.decode(initial.encode())!!
        assertEquals(initial, restored)
        assertEquals(listOf(1, 2) to 1, restored.resolve(mapOf("a" to 1, "b" to 2)))
        assertNull(restored.resolve(mapOf("a" to 1)))
        assertNull(PlaybackSnapshot.decode("{}"))
        assertFalse(initial.encode().contains("playWhenReady"))
    }
    @Test fun sleepTimerUsesElapsedTimeAndRejectsInvalidDuration() {
        val deadline = computeSleepDeadline(1_000, 2)
        assertEquals(121_000L, deadline)
        assertFalse(sleepExpired(deadline, 120_999))
        assertTrue(sleepExpired(deadline, 121_000))
        assertFalse(sleepExpired(0, Long.MAX_VALUE))
        assertEquals(0L, computeSleepDeadline(1_000, 721))
    }
    @Test fun updateComparisonIsNumericAndSkipsPrematureAndInvalidAssets() {
        fun release(tag: String, asset: Boolean, draft: Boolean = false, prerelease: Boolean = false, size: Long = 100) =
            JSONObject().put("tag_name", tag).put("draft", draft).put("prerelease", prerelease).put("assets",
                if (!asset) JSONArray() else JSONArray().put(JSONObject().put("name", "Xurify.apk")
                    .put("state", "uploaded").put("size", size)
                    .put("browser_download_url", "https://github.com/realximanta/xurify/releases/download/$tag/Xurify.apk")))
        val data = JSONArray().put(release("v1.0.0", false)).put(release("v1.0.1", true))
            .put(release("v1.0.10", true)).put(release("v2.0.0", true, draft = true))
            .put(release("v3.0.0", true, prerelease = true)).put(release("v4.0.0", true, size = 0))
        assertEquals("v1.0.10", newestApkRelease(data, "1.0.1")?.tag)
        assertNull(newestApkRelease(data, "1.0.10"))
        assertNull(newestApkRelease(JSONArray().put(release("v1.0.0", true)), "0.2.0-dev"))
        assertNull(releaseVersion("v01.0.1"))
        assertNull(releaseVersion("v2147483648.0.1"))
    }
}
