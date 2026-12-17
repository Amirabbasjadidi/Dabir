package io.github.amirabbasjadidi.dabir.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Upsert
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

/** A task. Dates are local ISO strings, stamps are UTC ISO. (`rev` is unused since the scope change.) */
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

/** An agent conversation: the OpenAI-format messages as JSON (docs/DECISIONS.md 45). */
@Entity(tableName = "conversations")
data class ConversationEntity(
    @PrimaryKey val id: String,
    val mode: String,
    val messages: String,
    val updatedAt: Long = System.currentTimeMillis(),
)

/** One AI call (docs/DECISIONS.md 46). */
@Entity(tableName = "usage", indices = [Index("at")])
data class UsageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val kind: String,
    val model: String,
    val ok: Boolean,
    val ms: Long,
    val promptTokens: Int,
    val completionTokens: Int,
    val error: String?,
    val at: Long = System.currentTimeMillis(),
)

data class UsageSummary(val model: String, val calls: Int, val failed: Int, val promptTokens: Long, val completionTokens: Long)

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

    @Query("SELECT COUNT(*) FROM categories")
    suspend fun anyCategory(): Int

    @Query("SELECT * FROM conversations WHERE id = :id")
    suspend fun conversation(id: String): ConversationEntity?

    @Upsert
    suspend fun saveConversation(c: ConversationEntity)

    @Query("DELETE FROM conversations WHERE updatedAt < :before")
    suspend fun pruneConversations(before: Long)

    @Insert
    suspend fun addUsage(u: UsageEntity)

    @Query("SELECT model, COUNT(*) AS calls, SUM(CASE WHEN ok THEN 0 ELSE 1 END) AS failed, SUM(promptTokens) AS promptTokens, " +
        "SUM(completionTokens) AS completionTokens FROM usage WHERE at >= :since GROUP BY model ORDER BY calls DESC")
    fun observeUsage(since: Long): Flow<List<UsageSummary>>

    @Query("DELETE FROM usage WHERE at < :before")
    suspend fun pruneUsage(before: Long)

    @Query("DELETE FROM tasks")
    suspend fun clearTasks()

    @Query("DELETE FROM categories")
    suspend fun clearCategories()
}

@Database(entities = [TaskEntity::class, CategoryEntity::class, ConversationEntity::class, UsageEntity::class], version = 2, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {
    abstract fun tasks(): TaskDao

    companion object {
        fun build(context: Context, inMemory: Boolean = false): AppDatabase =
            (if (inMemory) Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            else Room.databaseBuilder(context, AppDatabase::class.java, "dabir.db").addMigrations(MIGRATION_1_2)).build()

        /** The scope change: sync outbox and server chat copies go; conversations and the usage log come. */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("DROP TABLE IF EXISTS outbox")
                db.execSQL("DROP TABLE IF EXISTS messages")
                db.execSQL("CREATE TABLE IF NOT EXISTS conversations (id TEXT NOT NULL PRIMARY KEY, mode TEXT NOT NULL, messages TEXT NOT NULL, updatedAt INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS usage (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, kind TEXT NOT NULL, model TEXT NOT NULL, ok INTEGER NOT NULL, ms INTEGER NOT NULL, promptTokens INTEGER NOT NULL, completionTokens INTEGER NOT NULL, error TEXT, at INTEGER NOT NULL)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_usage_at ON usage (at)")
            }
        }
    }
}
