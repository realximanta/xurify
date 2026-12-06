package com.xurify.music.playback

import android.net.Uri
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.test.ext.junit.runners.AndroidJUnit4
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@androidx.annotation.OptIn(UnstableApi::class)
class PlaybackDataSourceTest {
    @Test fun media3SendsRangeAndPreservesRequestedBytes() {
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            assertEquals("bytes=8-11", request.header("Range"))
            assertEquals("Bearer fixture", request.header("Authorization"))
            assertEquals("media", request.url.queryParameter("alt"))
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(206)
                .message("Partial Content").header("Content-Range", "bytes 8-11/20")
                .header("Content-Length", "4").body(byteArrayOf(8, 9, 10, 11).toResponseBody()).build()
        }.build()
        val source = OkHttpDataSource.Factory(client).createDataSource()
        val spec = DataSpec.Builder().setUri(Uri.parse(driveMediaUrl("fixture"))).setPosition(8)
            .setLength(4).setHttpRequestHeaders(mapOf("Authorization" to "Bearer fixture")).build()
        try {
            assertEquals(4L, source.open(spec))
            val bytes = ByteArray(4)
            assertEquals(4, source.read(bytes, 0, 4))
            assertArrayEquals(byteArrayOf(8, 9, 10, 11), bytes)
        } finally { source.close() }
    }
}
