package com.xurify.music.drive

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.Upsert
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Entity(tableName = "drive_accounts")
internal data class DriveAccount(
    @PrimaryKey val accountKey: String,
    val email: String,
    val rootId: String? = null,
    val rootName: String? = null,
    val lastSyncMillis: Long? = null,
)

@Entity(
    tableName = "drive_tracks",
    primaryKeys = ["accountKey", "fileId"],
    foreignKeys = [ForeignKey(
        entity = DriveAccount::class,
        parentColumns = ["accountKey"],
        childColumns = ["accountKey"],
        onDelete = ForeignKey.CASCADE,
    )],
    indices = [Index(value = ["accountKey", "title"])],
)
internal data class DriveTrack(
    val accountKey: String,
    val fileId: String,
    val title: String,
    val mime: String,
    val bytes: Long?,
    val revision: String?,
    val artist: String? = null,
    val album: String? = null,
    val folderId: String? = null,
    val folderName: String? = null,
    val folderParentPath: String? = null,
)

@Entity(
    tableName = "drive_active",
    foreignKeys = [ForeignKey(
        entity = DriveAccount::class,
        parentColumns = ["accountKey"],
        childColumns = ["accountKey"],
        onDelete = ForeignKey.CASCADE,
    )],
    indices = [Index("accountKey")],
)
internal data class ActiveDrive(@PrimaryKey val slot: Int = 0, val accountKey: String)

@Dao
internal abstract class DriveDao {
    @Query("SELECT a.* FROM drive_accounts a INNER JOIN drive_active s ON a.accountKey = s.accountKey WHERE s.slot = 0")
    abstract suspend fun active(): DriveAccount?

    @Query("SELECT * FROM drive_accounts WHERE accountKey = :key")
    abstract suspend fun account(key: String): DriveAccount?

    @Query("SELECT * FROM drive_tracks WHERE accountKey = :key ORDER BY title COLLATE NOCASE, fileId")
    abstract suspend fun tracks(key: String): List<DriveTrack>

    @Query("SELECT * FROM drive_tracks WHERE accountKey = :key AND fileId = :file")
    abstract suspend fun track(key: String, file: String): DriveTrack?

    @Upsert protected abstract suspend fun putAccount(account: DriveAccount)
    @Upsert protected abstract suspend fun putActive(active: ActiveDrive)
    @Upsert protected abstract suspend fun putTracks(tracks: List<DriveTrack>)

    @Query("DELETE FROM drive_tracks WHERE accountKey = :key")
    protected abstract suspend fun removeTracks(key: String)

    @Query("DELETE FROM drive_accounts WHERE accountKey = :key")
    abstract suspend fun removeAccount(key: String)

    @Transaction
    open suspend fun activate(identity: DriveIdentity): DriveAccount {
        val value = (account(identity.key) ?: DriveAccount(identity.key, identity.email)).copy(email = identity.email)
        putAccount(value)
        putActive(ActiveDrive(accountKey = value.accountKey))
        return value
    }

    @Transaction
    open suspend fun replaceIfRoot(key: String, root: String?, folder: DriveFolder,
        tracks: List<DriveTrack>, timestamp: Long): DriveAccount {
        if (active()?.let { it.accountKey == key && it.rootId == root } != true)
            throw DriveFailure(DriveIssue.WrongAccount)
        return replace(key, folder, tracks, timestamp)
    }

    @Transaction
    open suspend fun replace(
        key: String,
        folder: DriveFolder,
        tracks: List<DriveTrack>,
        timestamp: Long,
    ): DriveAccount {
        val current = active()?.takeIf { it.accountKey == key } ?: throw DriveFailure(DriveIssue.WrongAccount)
        check(tracks.all { it.accountKey == key })
        val updated = current.copy(rootId = folder.id, rootName = folder.name, lastSyncMillis = timestamp)
        val previous = this.tracks(key).associateBy { it.fileId }
        val updatedTracks = tracks.map { row ->
            val old = previous[row.fileId]?.takeIf { it.revision == row.revision }
            row.copy(artist = old?.artist, album = old?.album)
        }
        removeTracks(key)
        putTracks(updatedTracks)
        putAccount(updated)
        return updated
    }
}

@Database(entities = [DriveAccount::class, DriveTrack::class, ActiveDrive::class, LibraryPlaylist::class, PlaylistTrack::class,
    LibraryFavourite::class, LibraryHistory::class], version = 3, exportSchema = true)
internal abstract class DriveLibraryDb : RoomDatabase() {
    abstract fun drive(): DriveDao
    abstract fun library(): LibraryDao

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE drive_tracks ADD COLUMN artist TEXT")
                db.execSQL("ALTER TABLE drive_tracks ADD COLUMN album TEXT")
                db.execSQL("CREATE TABLE IF NOT EXISTS library_playlists (accountKey TEXT NOT NULL, id TEXT NOT NULL, name TEXT NOT NULL, PRIMARY KEY(accountKey, id), FOREIGN KEY(accountKey) REFERENCES drive_accounts(accountKey) ON DELETE CASCADE)")
                db.execSQL("CREATE TABLE IF NOT EXISTS library_playlist_tracks (accountKey TEXT NOT NULL, playlistId TEXT NOT NULL, fileId TEXT NOT NULL, position INTEGER NOT NULL, PRIMARY KEY(accountKey, playlistId, fileId), FOREIGN KEY(accountKey, playlistId) REFERENCES library_playlists(accountKey, id) ON DELETE CASCADE)")
                db.execSQL("CREATE TABLE IF NOT EXISTS library_favourites (accountKey TEXT NOT NULL, fileId TEXT NOT NULL, PRIMARY KEY(accountKey, fileId), FOREIGN KEY(accountKey) REFERENCES drive_accounts(accountKey) ON DELETE CASCADE)")
                db.execSQL("CREATE TABLE IF NOT EXISTS library_history (accountKey TEXT NOT NULL, fileId TEXT NOT NULL, playedAt INTEGER NOT NULL, id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, FOREIGN KEY(accountKey) REFERENCES drive_accounts(accountKey) ON DELETE CASCADE)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_library_history_accountKey_playedAt ON library_history(accountKey, playedAt)")
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE drive_tracks ADD COLUMN folderId TEXT")
                db.execSQL("ALTER TABLE drive_tracks ADD COLUMN folderName TEXT")
                db.execSQL("ALTER TABLE drive_tracks ADD COLUMN folderParentPath TEXT")
            }
        }

        @Volatile private var instance: DriveLibraryDb? = null

        fun open(context: Context): DriveLibraryDb = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(
                context.applicationContext, DriveLibraryDb::class.java, "xurify-drive.db",
            ).addMigrations(MIGRATION_1_2, MIGRATION_2_3).build().also { instance = it }
        }
    }
}
