package io.github.amirabbasjadidi.dabir.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/** A task as the server knows it (docs/SYNC.md). Dates are local ISO strings, stamps are UTC ISO. */
@Entity(tableName = "tasks", indices = [Index("dueDate")])
data class TaskEntity(
    @PrimaryKey val id: String,
    val kind: String = "task",
    val title: String,
    val notes: String = "",
    val person: String = "",
    val categoryId: String? = null,
    val dueDate: String? = null,
    val dueTime: String? = null,
    val remindAt: String? = null,
    val important: Boolean = false,
    val persistent: Boolean = false,
    val recurrence: String? = null,
    val doneAt: String? = null,
    val createdAt: String,
    val updatedAt: String,
    val deletedAt: String? = null,
    val rev: Long = 0,
)

@Entity(tableName = "categories")
data class CategoryEntity(
    @PrimaryKey val id: String,
    val name: String,
    val color: String = "",
    val position: Int = 0,
    val updatedAt: String,
    val deletedAt: String? = null,
    val rev: Long = 0,
)

/** A local change waiting to be sent (fields = JSON patch). */
@Entity(tableName = "outbox")
data class OutboxEntity(
    @PrimaryKey val changeId: String,
    val entity: String,
    val entityId: String,
    val op: String,
    val fields: String,
    val baseRev: Long?,
    val updatedAt: String,
    val seq: Long = System.nanoTime(),
)

/** A finished agent reply kept for the chat screen (local history only). */
@Entity(tableName = "messages")
data class MessageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val mode: String,
    val role: String,
    val text: String,
    val at: Long = System.currentTimeMillis(),
)

@Dao
interface TaskDao {
    @Query("SELECT * FROM tasks WHERE deletedAt IS NULL ORDER BY dueDate IS NULL, dueDate, dueTime IS NULL, dueTime, important DESC, createdAt")
    fun observeAll(): Flow<List<TaskEntity>>

    @Query("SELECT * FROM tasks WHERE deletedAt IS NULL")
    suspend fun all(): List<TaskEntity>

    @Query("SELECT * FROM tasks WHERE id = :id")
    suspend fun get(id: String): TaskEntity?

    @Upsert
    suspend fun upsert(task: TaskEntity)

    @Upsert
    suspend fun upsertAll(tasks: List<TaskEntity>)

    @Query("SELECT * FROM categories WHERE deletedAt IS NULL ORDER BY position, name")
    fun observeCategories(): Flow<List<CategoryEntity>>

    @Query("SELECT * FROM categories WHERE deletedAt IS NULL ORDER BY position, name")
    suspend fun categories(): List<CategoryEntity>

    @Upsert
    suspend fun upsertCategories(categories: List<CategoryEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun enqueue(change: OutboxEntity)

    @Query("SELECT * FROM outbox ORDER BY seq LIMIT :limit")
    suspend fun outbox(limit: Int = 500): List<OutboxEntity>

    @Query("SELECT COUNT(*) FROM outbox")
    fun observeOutboxCount(): Flow<Int>

    @Query("DELETE FROM outbox WHERE changeId IN (:ids)")
    suspend fun ack(ids: List<String>)

    @Query("SELECT * FROM messages WHERE mode = :mode ORDER BY at DESC LIMIT 100")
    fun observeMessages(mode: String): Flow<List<MessageEntity>>

    @Insert
    suspend fun addMessage(m: MessageEntity)

    @Query("DELETE FROM messages WHERE mode = :mode")
    suspend fun clearMessages(mode: String)

    @Query("DELETE FROM tasks")
    suspend fun clearTasks()

    @Query("DELETE FROM categories")
    suspend fun clearCategories()

    @Query("DELETE FROM outbox")
    suspend fun clearOutbox()
}

@Database(entities = [TaskEntity::class, CategoryEntity::class, OutboxEntity::class, MessageEntity::class], version = 1, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {
    abstract fun tasks(): TaskDao

    companion object {
        fun build(context: Context, inMemory: Boolean = false): AppDatabase =
            (if (inMemory) Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            else Room.databaseBuilder(context, AppDatabase::class.java, "dabir.db")).build()
    }
}
