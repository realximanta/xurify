package com.xurify.music.drive

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okhttp3.MediaType.Companion.toMediaType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class DriveApiTest {
    @Test
    fun sendsOnlyReadRequestsWithEncodedQueryAndBoundedRetryAfter() = runBlocking {
        val delays = mutableListOf<Long>()
        var calls = 0
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val req = chain.request()
            assertEquals("GET", req.method)
            assertEquals("www.googleapis.com", req.url.host)
            assertEquals("/drive/v3/files", req.url.encodedPath)
            assertEquals("Bearer fake", req.header("Authorization"))
            assertEquals("'id\\'\\\\end' in parents and trashed = false", req.url.queryParameter("q"))
            assertEquals("page&संगीत", req.url.queryParameter("pageToken"))
            assertFalse(req.url.toString().contains("Bearer"))
            if (++calls == 1) {
                reply(req, 429, "{}").newBuilder().header("Retry-After", "40").build()
            } else {
                reply(req, 200, """{"files":[{"id":"a","name":"সুৰ.mp3","mimeType":"audio/mpeg","capabilities":{"canDownload":true}}]}""")
            }
        }.build()
        val page = DriveApi(http, pause = { delays.add(it) }).page(DriveToken("fake"), "id'\\end", "page&संगीत", false)
        assertEquals("সুৰ.mp3", page.files.single().name)
        assertEquals(listOf(15_000L), delays)
        assertEquals(2, calls)
    }

    @Test
    fun permanentFailuresAreNotRetriedAndResponsesDoNotLeakDetails() = runBlocking {
        for ((code, expected) in listOf(401 to DriveIssue.Authorization, 403 to DriveIssue.Denied, 302 to DriveIssue.InvalidResponse)) {
            var calls = 0
            val http = OkHttpClient.Builder().addInterceptor { chain ->
                calls++
                reply(chain.request(), code, """{"error":{"message":"private fixture"}}""")
            }.build()
            val failure = runCatching { DriveApi(http).identity(DriveToken("fake")) }.exceptionOrNull() as DriveFailure
            assertEquals(expected, failure.issue)
            assertEquals(expected.name, failure.message)
            assertEquals(1, calls)
        }
    }

    @Test
    fun omittedEmptyListStillReturnsContinuationButMalformedListDoesNotClearCache() = runBlocking {
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val body = if (chain.request().url.queryParameter("pageToken") == null) {
                """{"kind":"drive#fileList","nextPageToken":"next-page"}"""
            } else {
                """{"files":42}"""
            }
            reply(chain.request(), 200, body)
        }.build()
        val client = DriveApi(http)
        val token = DriveToken("fake")
        val page = client.page(token, "root", null, false)
        assertEquals(emptyList<DriveFile>(), page.files)
        assertEquals("next-page", page.next)
        val failure = runCatching { client.page(token, "root", page.next, false) }.exceptionOrNull() as DriveFailure
        assertEquals(DriveIssue.InvalidResponse, failure.issue)
    }

    @Test
    fun rejectsOversizedMetadataAndDotSegmentsBeforeRetryOrNetwork() = runBlocking {
        var calls = 0
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            calls++
            reply(chain.request(), 200, "x".repeat(4 * 1024 * 1024 + 1))
        }.build()
        val api = DriveApi(http)
        val token = DriveToken("fixture")
        val invalidPath = runCatching { api.folder(token, "..") }.exceptionOrNull() as DriveFailure
        assertEquals(DriveIssue.InvalidResponse, invalidPath.issue)
        assertEquals(0, calls)
        val oversized = runCatching { api.identity(token) }.exceptionOrNull() as DriveFailure
        assertEquals(DriveIssue.InvalidResponse, oversized.issue)
        assertEquals(1, calls)
    }

    private fun reply(request: okhttp3.Request, code: Int, body: String): Response =
        Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(code).message("fixture")
            .body(body.toResponseBody("application/json".toMediaType())).build()
}
