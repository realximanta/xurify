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
        fun release(tag: String, asset: Boolean, draft: Boolean = false, prerelease: Boolean = false, size: Long = 100,
            checksum: Boolean = true, trusted: Boolean = true): JSONObject {
            val name = "Xurify-$tag.apk"
            fun upload(file: String) = JSONObject().put("name", file).put("state", "uploaded").put("size", size)
                .put("browser_download_url", (if (trusted) "https://github.com/realximanta/xurify" else "https://example.test") +
                    "/releases/download/$tag/$file")
            val assets = JSONArray()
            if (asset) assets.put(upload(name))
            if (checksum) assets.put(upload("$name.sha256"))
            return JSONObject().put("tag_name", tag).put("draft", draft).put("prerelease", prerelease).put("assets", assets)
        }
        val data = JSONArray().put(release("v1.0.0", false)).put(release("v1.0.1", true))
            .put(release("v1.0.10", true)).put(release("v2.0.0", true, draft = true))
            .put(release("v3.0.0", true, prerelease = true)).put(release("v4.0.0", true, size = 0))
        assertEquals("v1.0.10", newestApkRelease(data, "1.0.1")?.tag)
        assertNull(newestApkRelease(data, "1.0.10"))
        assertNull(newestApkRelease(JSONArray().put(release("v1.0.0", true)), "0.2.0-dev"))
        assertNull(releaseVersion("v01.0.1"))
        assertNull(releaseVersion("v2147483648.0.1"))
        assertNull(releaseVersion("v1.100.0"))
        assertNull(releaseVersion("v210000.0.0"))
        assertNull(newestApkRelease(data, "1.0.1", installedCode = 10010))
        assertNull(newestApkRelease(JSONArray().put(release("v1.0.2", true, checksum = false)), "1.0.1"))
        assertNull(newestApkRelease(JSONArray().put(release("v1.0.2", true, trusted = false)), "1.0.1"))
        assertEquals(10001, releaseVersion("v1.0.1")!!.code)
    }
}
