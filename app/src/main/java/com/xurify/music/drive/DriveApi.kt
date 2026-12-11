package com.xurify.music.drive

import java.io.IOException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.json.JSONException
import org.json.JSONArray
import org.json.JSONObject
import kotlin.coroutines.resumeWithException
import kotlin.random.Random
import kotlin.coroutines.resume
import java.util.concurrent.TimeUnit

internal const val DRIVE_ROOT = "root"
internal const val DRIVE_SCOPE = "https://www.googleapis.com/auth/drive.readonly"
internal const val FOLDER_MIME = "application/vnd.google-apps.folder"

internal enum class DriveIssue { Authorization, WrongAccount, Denied, Missing, Throttled, Offline, Server, InvalidResponse, Local, Revocation }
internal class DriveFailure(val issue: DriveIssue) : Exception(issue.name)

internal class DriveToken(internal val value: String) {
    override fun toString(): String = "[redacted]"
}

internal data class DriveIdentity(val key: String, val email: String)

internal fun DriveIdentity.verifyAccount(selectedEmail: String, expectedKey: String?): DriveIdentity {
    if (!email.equals(selectedEmail, ignoreCase = true) || (expectedKey != null && key != expectedKey)) {
        throw DriveFailure(DriveIssue.WrongAccount)
    }
    return this
}
internal data class DriveFolder(val id: String, val name: String)
internal data class DriveFile(
    val id: String,
    val name: String,
    val mime: String,
    val canDownload: Boolean,
    val revision: String?,
    val bytes: Long?,
    val trashed: Boolean,
    val folderId: String? = null,
    val folderName: String? = null,
    val folderParentPath: String? = null,
)

internal data class DriveMediaRevision(val revision: String?, val bytes: Long?, val md5: String?)

internal data class DrivePage(val files: List<DriveFile>, val next: String?)
internal interface DriveDirectory {
    suspend fun page(parent: String, next: String?, foldersOnly: Boolean): DrivePage
}

internal class DriveApi(
    private val http: OkHttpClient = OkHttpClient(),
    private val pause: suspend (Long) -> Unit = { delay(it) },
) {
    // Do not follow redirects (including same-host redirects) with an Authorization header.
    private val client = http.newBuilder().followRedirects(false).followSslRedirects(false)
        .retryOnConnectionFailure(false).cache(null).callTimeout(30, TimeUnit.SECONDS)
        .build()
    private val base = "https://www.googleapis.com/drive/v3/".toHttpUrl()

    suspend fun identity(token: DriveToken): DriveIdentity = get(
        token, listOf("about"), mapOf("fields" to "user(permissionId,emailAddress)"),
    ) {
        val user = it.getJSONObject("user")
        DriveIdentity(user.getString("permissionId").nonBlank(), user.getString("emailAddress").nonBlank())
    }

    suspend fun folder(token: DriveToken, id: String): DriveFolder = get(
        token, listOf("files", id), mapOf("fields" to "id,name,mimeType,trashed"),
    ) {
        if (it.getString("mimeType") != FOLDER_MIME || it.optBoolean("trashed")) throw DriveFailure(DriveIssue.Missing)
        DriveFolder(it.getString("id").nonBlank(), it.getString("name"))
    }

    suspend fun mediaRevision(token: DriveToken, id: String): DriveMediaRevision = get(
        token, listOf("files", id), mapOf("fields" to "id,size,version,modifiedTime,md5Checksum,trashed,capabilities(canDownload)"),
    ) {
        if (it.optBoolean("trashed") || it.optJSONObject("capabilities")?.optBoolean("canDownload") != true)
            throw DriveFailure(DriveIssue.Missing)
        DriveMediaRevision(it.optional("version") ?: it.optional("modifiedTime") ?: it.optional("md5Checksum"),
            it.optional("size")?.toLongOrNull(), it.optional("md5Checksum"))
    }

    suspend fun page(token: DriveToken, parent: String, next: String?, foldersOnly: Boolean): DrivePage {
        val query = buildMap {
            put("q", childrenQuery(parent, foldersOnly))
            put("spaces", "drive")
            put("pageSize", "100")
            put("fields", "kind,nextPageToken,incompleteSearch,files(id,name,mimeType,trashed,size,version,modifiedTime,md5Checksum,capabilities(canDownload))")
            if (next != null) put("pageToken", next)
        }
        return get(token, listOf("files"), query) { json ->
            if (json.optBoolean("incompleteSearch")) throw DriveFailure(DriveIssue.InvalidResponse)
            val files = json.optJSONArray("files") ?: if (!json.has("files") && json.optString("kind") == "drive#fileList") {
                JSONArray()
            } else {
                throw DriveFailure(DriveIssue.InvalidResponse)
            }
            DrivePage(
                files = List(files.length()) { index ->
                    val file = files.getJSONObject(index)
                    DriveFile(
                        id = file.getString("id").nonBlank(),
                        name = file.getString("name"),
                        mime = file.getString("mimeType"),
                        canDownload = file.optJSONObject("capabilities")?.optBoolean("canDownload") == true,
                        revision = file.optional("version") ?: file.optional("modifiedTime") ?: file.optional("md5Checksum"),
                        bytes = file.optional("size")?.toLongOrNull()?.takeIf { it >= 0 },
                        trashed = file.optBoolean("trashed"),
                    )
                },
                next = json.optional("nextPageToken"),
            )
        }
    }

    private suspend fun <T> get(
        token: DriveToken,
        path: List<String>,
        query: Map<String, String>,
        parse: (JSONObject) -> T,
    ): T {
        if (path.any { it.isBlank() || it == "." || it == ".." }) throw DriveFailure(DriveIssue.InvalidResponse)
        val url = base.newBuilder().apply {
            path.forEach { addPathSegment(it) }
            query.forEach { (key, value) -> addQueryParameter(key, value) }
        }.build()
        val request = Request.Builder().url(url)
            .header("Authorization", "Bearer ${token.value}").header("Accept", "application/json").get().build()
        for (attempt in 0..2) {
            when (val payload = response(request)) {
                is Payload.Ok -> return try {
                    parse(JSONObject(payload.body))
                } catch (_: JSONException) {
                    throw DriveFailure(DriveIssue.InvalidResponse)
                }
                is Payload.Error -> {
                    if (attempt == 2 || payload.issue !in setOf(DriveIssue.Throttled, DriveIssue.Server)) {
                        throw DriveFailure(payload.issue)
                    }
                    pause(payload.retryMs ?: (350L shl attempt) + Random.nextLong(250))
                }
            }
        }
        error("Unreachable retry state")
    }

    private suspend fun response(request: Request): Payload = suspendCancellableCoroutine { continuation ->
        val call = client.newCall(request)
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                continuation.resumeWithException(DriveFailure(DriveIssue.Offline))
            }

            override fun onResponse(call: Call, response: Response) {
                try {
                    val payload = response.use {
                        val source = it.body?.source()
                        val body = if (source == null) "" else {
                            if (source.request(4L * 1024 * 1024 + 1)) throw DriveFailure(DriveIssue.InvalidResponse)
                            source.readUtf8()
                        }
                        if (it.isSuccessful) Payload.Ok(body) else Payload.Error(
                            classify(it.code, body),
                            it.header("Retry-After")?.toLongOrNull()?.coerceIn(0L, 15L)?.times(1000),
                        )
                    }
                    continuation.resume(payload)
                } catch (e: DriveFailure) {
                    continuation.resumeWithException(e)
                } catch (_: IOException) {
                    continuation.resumeWithException(DriveFailure(DriveIssue.Offline))
                }
            }
        })
    }

    private sealed interface Payload {
        class Ok(val body: String) : Payload
        class Error(val issue: DriveIssue, val retryMs: Long?) : Payload
    }

    private fun classify(code: Int, body: String): DriveIssue = when (code) {
        401 -> DriveIssue.Authorization
        403 -> {
            val errors = try {
                JSONObject(body).optJSONObject("error")?.optJSONArray("errors")
            } catch (_: JSONException) { null }
            if ((0 until (errors?.length() ?: 0)).any { i ->
                    errors?.optJSONObject(i)?.optString("reason") in setOf("rateLimitExceeded", "userRateLimitExceeded")
                }) DriveIssue.Throttled else DriveIssue.Denied
        }
        404, 410 -> DriveIssue.Missing
        429 -> DriveIssue.Throttled
        in 500..599 -> DriveIssue.Server
        else -> DriveIssue.InvalidResponse
    }
}

private fun String.nonBlank(): String = if (isNotBlank()) this else throw DriveFailure(DriveIssue.InvalidResponse)
private fun JSONObject.optional(name: String): String? =
    if (isNull(name)) null else optString(name).takeIf(String::isNotBlank)

internal fun childrenQuery(parent: String, foldersOnly: Boolean): String {
    val escaped = parent.replace("\\", "\\\\").replace("'", "\\'")
    return "'$escaped' in parents and trashed = false" + if (foldersOnly) " and mimeType = '$FOLDER_MIME'" else ""
}

internal class DriveScanner(private val drive: DriveDirectory) {
    suspend fun folders(parent: String): List<DriveFolder> {
        val folders = linkedMapOf<String, DriveFolder>()
        each(parent, foldersOnly = true) {
            if (!it.trashed && it.mime == FOLDER_MIME) folders[it.id] = DriveFolder(it.id, it.name)
        }
        return folders.values.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
    }

    private data class ScanFolder(val folder: DriveFolder, val parentPath: String?)

    suspend fun scan(root: DriveFolder): List<DriveFile> {
        val tracks = linkedMapOf<String, DriveFile>()
        val visited = mutableSetOf(root.id)
        val pending = ArrayDeque(listOf(ScanFolder(root, null)))
        while (pending.isNotEmpty()) {
            val current = pending.removeFirst()
            val path = listOfNotNull(current.parentPath, current.folder.name).joinToString(" / ")
            each(current.folder.id, foldersOnly = false) {
                if (!it.trashed) {
                    if (it.mime == FOLDER_MIME && visited.add(it.id)) {
                        pending.addLast(ScanFolder(DriveFolder(it.id, it.name), path))
                    } else if (isAudio(it) && it.id !in tracks) {
                        tracks[it.id] = it.copy(folderId = current.folder.id,
                            folderName = current.folder.name, folderParentPath = current.parentPath)
                    }
                }
            }
        }
        currentCoroutineContext().ensureActive()
        return tracks.values.toList()
    }

    suspend fun scanTracks(accountKey: String, root: DriveFolder): List<DriveTrack> =
        scan(root).map {
            DriveTrack(accountKey, it.id, fileTitle(it.name), it.mime, it.bytes, it.revision,
                folderId = it.folderId, folderName = it.folderName, folderParentPath = it.folderParentPath)
        }

    private suspend fun each(parent: String, foldersOnly: Boolean, action: (DriveFile) -> Unit) {
        var token: String? = null
        val seen = mutableSetOf<String>()
        do {
            currentCoroutineContext().ensureActive()
            val page = drive.page(parent, token, foldersOnly)
            page.files.forEach(action)
            token = page.next
            if (token != null && !seen.add(token)) throw DriveFailure(DriveIssue.InvalidResponse)
        } while (token != null)
    }
}

private fun isAudio(file: DriveFile): Boolean {
    if (!file.canDownload || file.mime.startsWith("application/vnd.google-apps.")) return false
    if (file.mime.startsWith("audio/") || file.mime in setOf("application/ogg", "video/x-m4a")) return true
    return file.mime in setOf("application/octet-stream", "binary/octet-stream") &&
        file.name.substringAfterLast('.', "").lowercase() in setOf("mp3", "aac", "m4a", "flac", "wav", "ogg", "opus")
}

internal fun fileTitle(name: String): String = name.substringBeforeLast('.').ifBlank { name }
