package com.xurify.music.drive

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

@Entity(tableName = "library_playlists", primaryKeys = ["accountKey", "id"],
    foreignKeys = [ForeignKey(entity = DriveAccount::class, parentColumns = ["accountKey"],
        childColumns = ["accountKey"], onDelete = ForeignKey.CASCADE)])
internal data class LibraryPlaylist(val accountKey: String, val id: String, val name: String)

@Entity(tableName = "library_playlist_tracks", primaryKeys = ["accountKey", "playlistId", "fileId"],
    foreignKeys = [ForeignKey(entity = LibraryPlaylist::class, parentColumns = ["accountKey", "id"],
        childColumns = ["accountKey", "playlistId"], onDelete = ForeignKey.CASCADE)])
internal data class PlaylistTrack(val accountKey: String, val playlistId: String, val fileId: String, val position: Int)

@Entity(tableName = "library_favourites", primaryKeys = ["accountKey", "fileId"],
    foreignKeys = [ForeignKey(entity = DriveAccount::class, parentColumns = ["accountKey"],
        childColumns = ["accountKey"], onDelete = ForeignKey.CASCADE)])
internal data class LibraryFavourite(val accountKey: String, val fileId: String)

@Entity(tableName = "library_history",
    foreignKeys = [ForeignKey(entity = DriveAccount::class, parentColumns = ["accountKey"],
        childColumns = ["accountKey"], onDelete = ForeignKey.CASCADE)],
    indices = [Index(value = ["accountKey", "playedAt"])])
internal data class LibraryHistory(
    val accountKey: String, val fileId: String, val playedAt: Long,
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
)

internal data class LibrarySnapshot(
    val accountKey: String? = null,
    val tracks: List<DriveTrack> = emptyList(),
    val playlists: List<LibraryPlaylist> = emptyList(),
    val entries: List<PlaylistTrack> = emptyList(),
    val favourites: Set<String> = emptySet(),
    val history: List<LibraryHistory> = emptyList(),
) {
    fun playlistTracks(id: String): List<DriveTrack> {
        val available = tracks.associateBy { it.fileId }
        return entries.filter { it.playlistId == id }.sortedBy { it.position }.mapNotNull { available[it.fileId] }
    }
    fun recent(): List<DriveTrack> {
        val available = tracks.associateBy { it.fileId }
        return history.distinctBy { it.fileId }.mapNotNull { available[it.fileId] }
    }
}

@Dao
internal abstract class LibraryDao {
    @Query("SELECT accountKey FROM drive_active WHERE slot = 0")
    protected abstract suspend fun activeKey(): String?

    @Query("SELECT * FROM drive_tracks WHERE accountKey = :key ORDER BY title COLLATE NOCASE, fileId")
    abstract fun observeTracks(key: String): Flow<List<DriveTrack>>

    @Query("SELECT * FROM library_playlists WHERE accountKey = :key ORDER BY name COLLATE NOCASE, id")
    abstract fun observePlaylists(key: String): Flow<List<LibraryPlaylist>>

    @Query("SELECT * FROM library_playlist_tracks WHERE accountKey = :key ORDER BY playlistId, position, fileId")
    abstract fun observeEntries(key: String): Flow<List<PlaylistTrack>>

    @Query("SELECT fileId FROM library_favourites WHERE accountKey = :key")
    abstract fun observeFavourites(key: String): Flow<List<String>>

    @Query("SELECT * FROM library_history WHERE accountKey = :key ORDER BY playedAt DESC, id DESC")
    abstract fun observeHistory(key: String): Flow<List<LibraryHistory>>

    fun observe(key: String): Flow<LibrarySnapshot> = combine(
        observeTracks(key), observePlaylists(key), observeEntries(key), observeFavourites(key), observeHistory(key),
    ) { tracks, lists, entries, favourites, history ->
        LibrarySnapshot(key, tracks, lists, entries, favourites.toSet(), history)
    }

    @Query("SELECT * FROM drive_tracks WHERE accountKey = :key AND fileId = :file")
    protected abstract suspend fun track(key: String, file: String): DriveTrack?

    @Query("SELECT * FROM library_playlists WHERE accountKey = :key AND id = :id")
    protected abstract suspend fun playlist(key: String, id: String): LibraryPlaylist?

    @Query("SELECT * FROM library_playlist_tracks WHERE accountKey = :key AND playlistId = :id ORDER BY position, fileId")
    protected abstract suspend fun members(key: String, id: String): List<PlaylistTrack>

    @Insert protected abstract suspend fun insertPlaylist(value: LibraryPlaylist)
    @Upsert protected abstract suspend fun putEntries(values: List<PlaylistTrack>)
    @Insert protected abstract suspend fun insertFavourite(value: LibraryFavourite)
    @Insert protected abstract suspend fun insertHistory(value: LibraryHistory)

    @Query("UPDATE library_playlists SET name = :name WHERE accountKey = :key AND id = :id")
    protected abstract suspend fun renameRow(key: String, id: String, name: String)

    @Query("DELETE FROM library_playlists WHERE accountKey = :key AND id = :id")
    protected abstract suspend fun deleteRow(key: String, id: String)

    @Query("DELETE FROM library_playlist_tracks WHERE accountKey = :key AND playlistId = :id AND fileId = :file")
    protected abstract suspend fun removeRow(key: String, id: String, file: String)

    @Query("DELETE FROM library_favourites WHERE accountKey = :key AND fileId = :file")
    protected abstract suspend fun removeFavourite(key: String, file: String): Int

    @Query("DELETE FROM library_history WHERE accountKey = :key")
    protected abstract suspend fun deleteHistory(key: String)

    @Query("DELETE FROM library_history WHERE accountKey = :key AND id NOT IN (SELECT id FROM library_history WHERE accountKey = :key ORDER BY playedAt DESC, id DESC LIMIT 500)")
    protected abstract suspend fun trimHistory(key: String)

    @Query("UPDATE drive_tracks SET artist = COALESCE(:artist, artist), album = COALESCE(:album, album) WHERE accountKey = :key AND fileId = :file AND COALESCE(revision, '') = :revision")
    protected abstract suspend fun updateMetadata(key: String, file: String, revision: String, artist: String?, album: String?)

    private suspend fun guard(key: String) {
        if (activeKey() != key) throw DriveFailure(DriveIssue.WrongAccount)
    }
    private fun cleanName(name: String): String = name.trim().also { require(it.isNotEmpty() && it.length <= 100) }

    @Transaction
    open suspend fun create(key: String, id: String, name: String) {
        guard(key)
        insertPlaylist(LibraryPlaylist(key, id, cleanName(name)))
    }

    @Transaction
    open suspend fun createWithTrack(key: String, id: String, name: String, file: String) {
        guard(key)
        if (track(key, file) == null) return
        insertPlaylist(LibraryPlaylist(key, id, cleanName(name)))
        putEntries(listOf(PlaylistTrack(key, id, file, 0)))
    }

    @Transaction
    open suspend fun rename(key: String, id: String, name: String) {
        guard(key)
        renameRow(key, id, cleanName(name))
    }

    @Transaction
    open suspend fun delete(key: String, id: String) {
        guard(key)
        deleteRow(key, id)
    }

    @Transaction
    open suspend fun add(key: String, id: String, file: String) {
        guard(key)
        if (playlist(key, id) == null || track(key, file) == null) return
        val list = members(key, id)
        if (list.none { it.fileId == file }) putEntries(listOf(PlaylistTrack(key, id, file, list.size)))
    }

    @Transaction
    open suspend fun remove(key: String, id: String, file: String) {
        guard(key)
        removeRow(key, id, file)
        val remaining = members(key, id)
        if (remaining.isNotEmpty()) putEntries(remaining.mapIndexed { i, row -> row.copy(position = i) })
    }

    @Transaction
    open suspend fun move(key: String, id: String, file: String, offset: Int) {
        guard(key)
        val list = members(key, id).toMutableList()
        val from = list.indexOfFirst { it.fileId == file }
        val to = from + offset
        if (from < 0 || to !in list.indices || offset !in -1..1) return
        list.add(to, list.removeAt(from))
        putEntries(list.mapIndexed { i, row -> row.copy(position = i) })
    }

    @Transaction
    open suspend fun toggleFavourite(key: String, file: String) {
        guard(key)
        if (removeFavourite(key, file) == 0 && track(key, file) != null) insertFavourite(LibraryFavourite(key, file))
    }

    @Transaction
    open suspend fun clearHistory(key: String) {
        guard(key)
        deleteHistory(key)
    }

    // Service-originated events are ignored if account or revision changed while queued.
    @Transaction
    open suspend fun played(key: String, file: String, revision: String, timestamp: Long) {
        if (activeKey() != key || track(key, file)?.let { it.revision.orEmpty() == revision } != true) return
        insertHistory(LibraryHistory(key, file, timestamp))
        trimHistory(key)
    }

    @Transaction
    open suspend fun metadata(key: String, file: String, revision: String, artist: String?, album: String?) {
        if (activeKey() != key) return
        if (artist != null || album != null) updateMetadata(key, file, revision, artist, album)
    }
}
