package com.xurify.music.playback

import androidx.media3.common.Player
import org.junit.Assert.*
import org.junit.Test
import okhttp3.HttpUrl.Companion.toHttpUrl

class PlaybackContractTest {
    @Test fun cacheKeysSeparateAccountsFilesAndRevisions() {
        val first = playbackKey("account-a", "file", "1")
        assertEquals(first, playbackKey("account-a", "file", "1"))
        assertNotEquals(first, playbackKey("account-b", "file", "1"))
        assertNotEquals(first, playbackKey("account-a", "file", "2"))
        assertNotEquals(playbackKey("ab", "c", null), playbackKey("a", "bc", null))
        assertEquals(64, first.length)
    }

    @Test fun urlUsesTrustedHostAndEncodesPath() {
        val url = driveMediaUrl("test/with?symbols").toHttpUrl()
        assertEquals("https", url.scheme)
        assertEquals("www.googleapis.com", url.host)
        assertEquals(listOf("drive", "v3", "files", "test/with?symbols"), url.pathSegments)
        assertEquals("media", url.queryParameter("alt"))
    }

    @Test fun repeatCyclesOffAllOne() {
        assertEquals(Player.REPEAT_MODE_ALL, nextRepeat(Player.REPEAT_MODE_OFF))
        assertEquals(Player.REPEAT_MODE_ONE, nextRepeat(Player.REPEAT_MODE_ALL))
        assertEquals(Player.REPEAT_MODE_OFF, nextRepeat(Player.REPEAT_MODE_ONE))
    }

    @Test fun streamingCacheHasFixedLimit() {
        assertEquals(134217728L, STREAM_CACHE_BYTES)
    }
}
