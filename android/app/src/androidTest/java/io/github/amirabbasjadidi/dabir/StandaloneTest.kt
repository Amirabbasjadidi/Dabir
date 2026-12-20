package io.github.amirabbasjadidi.dabir

import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.amirabbasjadidi.dabir.ai.AiConfig
import io.github.amirabbasjadidi.dabir.data.AppDatabase
import io.github.amirabbasjadidi.dabir.data.TaskDraft
import io.github.amirabbasjadidi.dabir.testing.MockAi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.LocalDate

/** On a device or emulator: the API key in Android Keystore, the Room migration, and the agent end to end (mock AI). */
@RunWith(AndroidJUnit4::class)
class StandaloneTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val app = DabirApp.get(context)
    private val mock = MockAi()
    private val server = MockWebServer().apply { dispatcher = mock }
    private lateinit var savedConfig: AiConfig

    @Before fun setUp() {
        server.start()
        savedConfig = app.aiSettings.state.value
        app.aiSettings.save(AiConfig(baseUrl = server.url("/v1").toString(), visionModel = "mock-vision", timeoutSec = 20))
        app.secrets.setApiKey("test-key")
    }

    @After fun tearDown() {
        app.secrets.clear()
        app.aiSettings.save(savedConfig)
        server.close()
    }

    @Test fun keyIsEncryptedAtRest() {
        app.secrets.setApiKey("sk-secret-123")
        assertEquals("sk-secret-123", app.secrets.apiKey())
        val prefs = File(context.applicationInfo.dataDir, "shared_prefs/secure.xml").readText()
        assertFalse("plain key on disk", "sk-secret-123" in prefs)
        app.secrets.clear()
        assertNull(app.secrets.apiKey())
        assertFalse(app.secrets.keySet.value)
    }

    @Test fun textCommandLandsInRoomWithUndo() = runBlocking {
        val r = app.agent.run("فردا ساعت ۵ جلسه با آرش ${System.nanoTime()}")
        val t = app.repo.allOpen().single { it.title.startsWith("جلسه با آرش") }
        assertEquals(LocalDate.now().plusDays(1).toString(), t.dueDate)
        assertEquals("17:00", t.dueTime)
        assertNotNull(t.remindAt)
        app.repo.undo(r.undo!!)
        assertTrue(app.repo.allOpen().none { it.id == t.id })
        assertTrue(app.db.tasks().observeUsage(0).first().any { it.calls > 0 })
    }

    @Test fun voicePlanWaitsForConfirmation() = runBlocking {
        val item = "خرید کاغذ ${System.nanoTime()}"
        val transcript = app.ai.transcribe("x${MockAi.TRANSCRIPT_MARKER}$item".toByteArray(), "v.m4a", "audio/mp4", "fa")
        assertEquals(item, transcript)
        val plan = app.agent.run(transcript, "plan")
        assertTrue(app.repo.allOpen().none { it.title == item })
        val (applied, undo) = app.agent.apply(plan.planId!!)
        assertEquals(1, applied.size)
        assertTrue(app.repo.allOpen().any { it.title == item })
        app.repo.undo(undo!!)
    }

    @Test fun notebookPhotoIsShrunkAndRead() = runBlocking {
        val big = android.graphics.Bitmap.createBitmap(4000, 3000, android.graphics.Bitmap.Config.ARGB_8888).apply { eraseColor(android.graphics.Color.WHITE) }
        val src = File(app.cacheDir, "camera.jpg").apply { outputStream().use { big.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, it) } }
        val jpeg = io.github.amirabbasjadidi.dabir.ui.shrinkPhoto(app, android.net.Uri.fromFile(src))
        val size = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeFile(jpeg.path, size)
        assertEquals(1600, maxOf(size.outWidth, size.outHeight))
        val lines = app.ai.readImage(jpeg.readBytes(), "fa")
        assertTrue(lines, "زنگ به کیان" in lines)
        assertTrue(app.agent.run(lines, "plan").actions.isNotEmpty())
    }

    @Test fun thinkConversationIsKeptInRoom() = runBlocking {
        val first = app.agent.run("این هفته روی چی تمرکز کنم؟", "think")
        val second = app.agent.run("و بعدش؟", "think", first.conversationId)
        assertEquals(first.conversationId, second.conversationId)
        assertTrue(app.db.tasks().conversation(first.conversationId)!!.messages.contains("این هفته"))
    }

    /** Version 1 (sync outbox and server chat copies) migrates to 2, 3 and 4 and keeps the tasks. */
    @Test fun migrationFromVersion1KeepsTasks() = runBlocking {
        val name = "migration-test.db"
        context.deleteDatabase(name)
        Room.databaseBuilder(context, AppDatabase::class.java, name).build().apply { tasks().all(); close() }
        SQLiteDatabase.openDatabase(context.getDatabasePath(name).path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
            db.execSQL("DROP TABLE conversations"); db.execSQL("DROP TABLE usage"); db.execSQL("DROP TABLE tts_usage")
            db.execSQL("CREATE TABLE outbox (seq INTEGER PRIMARY KEY, body TEXT)")
            db.execSQL("CREATE TABLE messages (id TEXT PRIMARY KEY, body TEXT)")
            for (c in listOf("alarm", "alertsBefore", "dueHistory")) db.execSQL("ALTER TABLE tasks DROP COLUMN $c") // added in 3
            db.execSQL("INSERT INTO tasks (id, kind, title, notes, person, dueDate, important, persistent, createdAt, updatedAt, rev) " +
                "VALUES ('t1', 'task', 'old task', '', '', '2026-01-02', 0, 0, '2026-01-01T00:00:00Z', '2026-01-01T00:00:00Z', 3)")
            db.version = 1
        }
        val db = Room.databaseBuilder(context, AppDatabase::class.java, name).addMigrations(AppDatabase.MIGRATION_1_2, AppDatabase.MIGRATION_2_3, AppDatabase.MIGRATION_3_4).build()
        val t = db.tasks().get("t1")!!
        assertEquals("old task", t.title)
        assertEquals("2026-01-02", t.dueHistory)
        assertEquals(false, t.alarm)
        db.tasks().saveConversation(io.github.amirabbasjadidi.dabir.data.ConversationEntity("c", "apply", "[]"))
        db.tasks().addTtsUsage(io.github.amirabbasjadidi.dabir.data.TtsUsageEntity(engine = "edge", model = "", chars = 5, audioMs = 900, cached = false, ok = true))
        db.close()
        context.deleteDatabase(name)
        Unit
    }

    @Test fun repositoryStillWorksWithoutAKey() = runBlocking {
        app.secrets.clear()
        val t = app.repo.add(TaskDraft("offline ${System.nanoTime()}"))
        assertTrue(app.repo.allOpen().any { it.id == t.id })
        app.repo.delete(t.id)
        Unit
    }
}
