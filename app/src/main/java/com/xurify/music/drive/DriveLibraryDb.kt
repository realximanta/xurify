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
    open suspend fun replace(
        key: String,
        folder: DriveFolder,
        tracks: List<DriveTrack>,
        timestamp: Long,
    ): DriveAccount {
        val current = active()?.takeIf { it.accountKey == key } ?: throw DriveFailure(DriveIssue.WrongAccount)
        check(tracks.all { it.accountKey == key })
        val updated = current.copy(rootId = folder.id, rootName = folder.name, lastSyncMillis = timestamp)
        removeTracks(key)
        putTracks(tracks)
        putAccount(updated)
        return updated
    }
}

@Database(entities = [DriveAccount::class, DriveTrack::class, ActiveDrive::class], version = 1, exportSchema = true)
internal abstract class DriveLibraryDb : RoomDatabase() {
    abstract fun drive(): DriveDao

    companion object {
        @Volatile private var instance: DriveLibraryDb? = null

        fun open(context: Context): DriveLibraryDb = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(
                context.applicationContext, DriveLibraryDb::class.java, "xurify-drive.db",
            ).build().also { instance = it }
        }
    }
}
