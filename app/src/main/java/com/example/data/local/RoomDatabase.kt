package com.example.data.local

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "cached_messages")
data class CachedMessageEntity(
    @PrimaryKey val messageId: String,
    val chatId: String,
    val isGroup: Boolean,
    val senderId: String,
    val senderName: String,
    val text: String,
    val messageType: String,
    val replyToMessageId: String? = null,
    val replyToPreview: String? = null,
    val forwarded: Boolean = false,
    val edited: Boolean = false,
    val deleted: Boolean = false,
    val status: String,
    val transferId: String? = null,
    val fileName: String? = null,
    val mimeType: String? = null,
    val fileSize: Long? = null,
    val fileSha256: String? = null,
    val durationMs: Long? = null,
    val localFilePath: String? = null,
    val createdAtMillis: Long
)

@Entity(tableName = "pending_outbox")
data class PendingOutboxEntity(
    @PrimaryKey val localId: String,
    val chatId: String,
    val isGroup: Boolean,
    val peerUid: String?,
    val plaintext: String,
    val messageType: String,
    val replyToMessageId: String? = null,
    val replyToPreview: String? = null,
    val createdAtMillis: Long
)

@Entity(tableName = "local_media_files")
data class LocalMediaEntity(
    @PrimaryKey val transferId: String,
    val chatId: String,
    val fileName: String,
    val mimeType: String,
    val fileSize: Long,
    val sha256: String,
    val localPath: String,
    val createdAtMillis: Long
)

@Dao
interface MessageCacheDao {
    @Query("SELECT * FROM cached_messages WHERE chatId = :chatId ORDER BY createdAtMillis ASC")
    fun observeMessagesForChat(chatId: String): Flow<List<CachedMessageEntity>>

    @Query("SELECT * FROM cached_messages ORDER BY createdAtMillis ASC")
    suspend fun getAllMessagesOnce(): List<CachedMessageEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMessages(messages: List<CachedMessageEntity>)

    @Query("UPDATE cached_messages SET localFilePath = :localPath WHERE transferId = :transferId")
    suspend fun attachLocalFilePath(transferId: String, localPath: String)

    @Query("DELETE FROM cached_messages WHERE chatId = :chatId")
    suspend fun clearChatMessages(chatId: String)

    @Query("DELETE FROM cached_messages")
    suspend fun clearAll()
}

@Dao
interface OutboxDao {
    @Query("SELECT * FROM pending_outbox ORDER BY createdAtMillis ASC")
    fun observePending(): Flow<List<PendingOutboxEntity>>

    @Query("SELECT * FROM pending_outbox ORDER BY createdAtMillis ASC")
    suspend fun getPendingOnce(): List<PendingOutboxEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun enqueue(item: PendingOutboxEntity)

    @Query("DELETE FROM pending_outbox WHERE localId = :localId")
    suspend fun remove(localId: String)

    @Query("DELETE FROM pending_outbox")
    suspend fun clearAll()
}

@Dao
interface LocalMediaDao {
    @Query("SELECT * FROM local_media_files WHERE transferId = :transferId LIMIT 1")
    suspend fun getByTransferId(transferId: String): LocalMediaEntity?

    @Query("SELECT * FROM local_media_files ORDER BY createdAtMillis DESC")
    fun observeAllMedia(): Flow<List<LocalMediaEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(media: LocalMediaEntity)

    @Query("DELETE FROM local_media_files")
    suspend fun clearAll()
}

@Database(
    entities = [CachedMessageEntity::class, PendingOutboxEntity::class, LocalMediaEntity::class],
    version = 1,
    exportSchema = false
)
abstract class HelloRoomDatabase : RoomDatabase() {
    abstract fun messageCacheDao(): MessageCacheDao
    abstract fun outboxDao(): OutboxDao
    abstract fun localMediaDao(): LocalMediaDao

    companion object {
        fun build(context: Context): HelloRoomDatabase =
            Room.databaseBuilder(
                context.applicationContext,
                HelloRoomDatabase::class.java,
                "hello_messenger_cache.db"
            ).build()
    }
}
