package com.xurify.music.playback

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.media.MediaMetadataRetriever
import com.xurify.music.drive.DriveTrack
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.UUID
import org.json.JSONObject
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal const val LOCAL_ACCOUNT = ":xurify-local:"
internal object LocalMusic {
    private fun folder(context: Context) = File(context.noBackupFilesDir, "local-music")
    private fun prefs(context: Context) = context.getSharedPreferences("local-music", Context.MODE_PRIVATE)
    fun file(context: Context, id: String): File? {
        if (!runCatching { UUID.fromString(id).toString() == id }.getOrDefault(false)) return null
        val data = prefs(context).getString(id, null)?.let { runCatching { JSONObject(it) }.getOrNull() } ?: return null
        return File(folder(context), "$id.audio").takeIf { it.isFile && it.length() > 0 && it.length() == data.optLong("size") }
    }
    fun tracks(context: Context): List<DriveTrack> = prefs(context).all.mapNotNull { (id, raw) ->
        runCatching {
            val json = JSONObject(raw as String)
            val audio = file(context, id) ?: return@mapNotNull null
            DriveTrack(LOCAL_ACCOUNT, id, json.getString("title"), json.getString("mime"), audio.length(), id,
                json.optString("artist").takeIf { it.isNotBlank() }, json.optString("album").takeIf { it.isNotBlank() })
        }.getOrNull()
    }.sortedBy { it.title.lowercase() }

    suspend fun importAudio(context: Context, uri: Uri) {
        val resolver = context.contentResolver
        require(uri.scheme == "content")
        val mime = resolver.getType(uri).orEmpty()
        require(mime.startsWith("audio/") || mime == "application/ogg" || mime == "application/octet-stream")
        val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        } ?: "Local audio"
        val dir = folder(context)
        check(dir.isDirectory || dir.mkdirs())
        val id = UUID.randomUUID().toString()
        val partial = File(dir, "$id.part")
        val final = File(dir, "$id.audio")
        try {
            val stream = resolver.openInputStream(uri) ?: throw IOException("Cannot open audio")
            stream.use { input ->
                FileOutputStream(partial).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var count = 0L
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val n = input.read(buffer)
                        if (n < 0) break
                        count += n
                        if (count > 1024L * 1024 * 1024) throw IOException("Local audio exceeds 1 GiB")
                        if (dir.usableSpace < n + 1024 * 1024L) throw IOException("Insufficient storage")
                        output.write(buffer, 0, n)
                    }
                    output.fd.sync()
                }
            }
            if (partial.length() <= 0) throw IOException("Empty file")
            val metadata = MediaMetadataRetriever()
            val tags = try {
                metadata.setDataSource(partial.absolutePath)
                if (metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) != "yes")
                    throw IOException("File has no supported audio")
                listOf(metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE),
                    metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST),
                    metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM))
            } finally { metadata.release() }
            val title = (tags[0]?.takeIf { it.isNotBlank() } ?: name.substringBeforeLast('.').ifBlank { name }).take(512)
            val record = JSONObject().put("title", title).put("mime", mime).put("size", partial.length())
                .put("artist", tags[1].orEmpty().take(512)).put("album", tags[2].orEmpty().take(512))
            check(partial.renameTo(final))
            if (!prefs(context).edit().putString(id, record.toString()).commit()) {
                final.delete()
                throw IOException("Cannot save local track")
            }
        } finally { partial.delete() }
    }
    fun remove(context: Context, id: String) {
        val audio = file(context, id)
        prefs(context).edit().remove(id).commit()
        audio?.delete()
    }
}
