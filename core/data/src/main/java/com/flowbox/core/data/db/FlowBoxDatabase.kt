package com.flowbox.core.data.db

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "download_tasks")
data class DownloadTaskEntity(
    @PrimaryKey val id: String,
    val status: String,
    val createdAtMillis: Long,
    val updatedAtMillis: Long,
    val payloadJson: String,
)

@Entity(tableName = "remote_accounts")
data class RemoteAccountEntity(
    @PrimaryKey val id: String,
    val displayName: String,
    val protocol: String,
    val payloadJson: String,
)

@Entity(tableName = "auto_archive_rules")
data class AutoArchiveRuleEntity(
    @PrimaryKey val id: String,
    val name: String,
    val payloadJson: String,
)

@Entity(tableName = "site_cookies")
data class SiteCookieEntity(
    @PrimaryKey val domain: String,
    val cookieString: String,
    val updatedAtMillis: Long,
)

@Entity(tableName = "browser_bookmarks")
data class BrowserBookmarkEntity(
    @PrimaryKey val id: String,
    val title: String,
    val url: String,
    val iconLabel: String,
    val createdAtMillis: Long,
)

@Entity(tableName = "playback_history")
data class PlaybackHistoryEntity(
    @PrimaryKey val id: String,
    val lastPositionMillis: Long,
    val updatedAtMillis: Long,
    val payloadJson: String,
)

@Entity(tableName = "cloud_transfers")
data class CloudTransferEntity(
    @PrimaryKey val id: String,
    val status: String,
    val createdAtMillis: Long,
    val payloadJson: String,
)

@Entity(tableName = "app_settings")
data class AppSettingsEntity(
    @PrimaryKey val id: Int = 1,
    val payloadJson: String,
)

@Dao
interface DownloadTaskDao {
    @Query("SELECT * FROM download_tasks ORDER BY createdAtMillis DESC")
    fun observeAll(): Flow<List<DownloadTaskEntity>>

    @Query("SELECT * FROM download_tasks WHERE id = :id LIMIT 1")
    fun observeById(id: String): Flow<DownloadTaskEntity?>

    @Query("SELECT * FROM download_tasks WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): DownloadTaskEntity?

    @Upsert
    suspend fun upsert(entity: DownloadTaskEntity)

    @Query("DELETE FROM download_tasks WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM download_tasks WHERE status IN ('COMPLETED', 'CANCELLED')")
    suspend fun clearCompleted()

    @Query("DELETE FROM download_tasks WHERE status = 'FAILED'")
    suspend fun clearFailed()
}

@Dao
interface RemoteAccountDao {
    @Query("SELECT * FROM remote_accounts ORDER BY displayName ASC")
    fun observeAll(): Flow<List<RemoteAccountEntity>>

    @Query("SELECT * FROM remote_accounts WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): RemoteAccountEntity?

    @Upsert
    suspend fun upsert(entity: RemoteAccountEntity)

    @Query("DELETE FROM remote_accounts WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Dao
interface AutoArchiveRuleDao {
    @Query("SELECT * FROM auto_archive_rules ORDER BY name ASC")
    fun observeAll(): Flow<List<AutoArchiveRuleEntity>>

    @Query("SELECT * FROM auto_archive_rules WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): AutoArchiveRuleEntity?

    @Upsert
    suspend fun upsert(entity: AutoArchiveRuleEntity)

    @Query("DELETE FROM auto_archive_rules WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Dao
interface SiteCookieDao {
    @Query("SELECT * FROM site_cookies ORDER BY updatedAtMillis DESC")
    fun observeAll(): Flow<List<SiteCookieEntity>>

    @Query("SELECT * FROM site_cookies WHERE domain = :domain LIMIT 1")
    suspend fun getByDomain(domain: String): SiteCookieEntity?

    @Upsert
    suspend fun upsert(entity: SiteCookieEntity)

    @Query("DELETE FROM site_cookies WHERE domain = :domain")
    suspend fun deleteByDomain(domain: String)
}

@Dao
interface BrowserBookmarkDao {
    @Query("SELECT * FROM browser_bookmarks ORDER BY createdAtMillis DESC")
    fun observeAll(): Flow<List<BrowserBookmarkEntity>>

    @Upsert
    suspend fun upsert(entity: BrowserBookmarkEntity)

    @Query("DELETE FROM browser_bookmarks WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Dao
interface PlaybackHistoryDao {
    @Query("SELECT * FROM playback_history ORDER BY updatedAtMillis DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<PlaybackHistoryEntity>>

    @Query("SELECT * FROM playback_history WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): PlaybackHistoryEntity?

    @Upsert
    suspend fun upsert(entity: PlaybackHistoryEntity)
}

@Dao
interface CloudTransferDao {
    @Query("SELECT * FROM cloud_transfers ORDER BY createdAtMillis DESC")
    fun observeAll(): Flow<List<CloudTransferEntity>>

    @Upsert
    suspend fun upsert(entity: CloudTransferEntity)

    @Query("DELETE FROM cloud_transfers WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM cloud_transfers WHERE status IN ('COMPLETED', 'CANCELLED')")
    suspend fun clearCompleted()
}

@Dao
interface AppSettingsDao {
    @Query("SELECT * FROM app_settings WHERE id = 1 LIMIT 1")
    fun observe(): Flow<AppSettingsEntity?>

    @Query("SELECT * FROM app_settings WHERE id = 1 LIMIT 1")
    suspend fun get(): AppSettingsEntity?

    @Upsert
    suspend fun upsert(entity: AppSettingsEntity)
}

@Database(
    entities = [
        DownloadTaskEntity::class,
        RemoteAccountEntity::class,
        AutoArchiveRuleEntity::class,
        SiteCookieEntity::class,
        BrowserBookmarkEntity::class,
        PlaybackHistoryEntity::class,
        CloudTransferEntity::class,
        AppSettingsEntity::class,
    ],
    version = 1,
    exportSchema = false,
)
abstract class FlowBoxDatabase : RoomDatabase() {
    abstract fun downloadTaskDao(): DownloadTaskDao
    abstract fun remoteAccountDao(): RemoteAccountDao
    abstract fun autoArchiveRuleDao(): AutoArchiveRuleDao
    abstract fun siteCookieDao(): SiteCookieDao
    abstract fun browserBookmarkDao(): BrowserBookmarkDao
    abstract fun playbackHistoryDao(): PlaybackHistoryDao
    abstract fun cloudTransferDao(): CloudTransferDao
    abstract fun appSettingsDao(): AppSettingsDao

    companion object {
        fun create(context: Context): FlowBoxDatabase =
            Room.databaseBuilder(
                context.applicationContext,
                FlowBoxDatabase::class.java,
                "flowbox.db",
            )
                .fallbackToDestructiveMigration()
                .build()
    }
}
