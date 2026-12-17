package io.github.amirabbasjadidi.dabir

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.amirabbasjadidi.dabir.data.TaskDraft
import io.github.amirabbasjadidi.dabir.net.Api
import io.github.amirabbasjadidi.dabir.sync.Syncer
import io.github.amirabbasjadidi.dabir.ui.claimPairing
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Against a real server with the mock AI provider (`python -m dabir.dev`, see .github/workflows/ci.yml):
 * pair with a code, sync both ways, work offline and catch up, add a task by text.
 * Needs the instrumentation argument dabirServer (e.g. http://10.0.2.2:8123); without it the test does not apply.
 */
@RunWith(AndroidJUnit4::class)
class ServerTest {
    private val app = DabirApp.get(InstrumentationRegistry.getInstrumentation().targetContext)
    private val server = InstrumentationRegistry.getArguments().getString("dabirServer")
    private lateinit var web: Api // the same user signed in elsewhere (like the web app)

    @Before fun setUp() = runBlocking {
        assumeTrue("no dabirServer argument", server != null)
        app.prefs.unpair(); app.repo.wipe()
        val login = Api({ server }, { null }).post("/api/auth/login", buildJsonObject {
            put("username", "sara"); put("password", "SaraPass1234"); put("device_name", "test")
        })
        val token = login["token"]!!.jsonPrimitive.content
        web = Api({ server }, { token })
    }

    @After fun tearDown() = runBlocking {
        if (server != null) { app.prefs.unpair(); app.repo.wipe() }
    }

    private suspend fun pair() {
        val code = web.post("/api/pair/codes", buildJsonObject {})["code"]!!.jsonPrimitive.content
        assertNull(claimPairing(app, server!!, code))
        assertTrue(app.prefs.state.value.paired)
    }

    private suspend fun serverTitles() = web.request("GET", "/api/tasks?view=all").jsonArray.map { it.jsonObject["title"]!!.jsonPrimitive.content }

    @Test fun pairSyncOfflineAndAddByText() = runBlocking {
        val offlineTitle = "Offline task ${System.nanoTime()}"
        app.repo.add(TaskDraft(offlineTitle)) // made before pairing: uploaded on the first sync
        pair()
        assertTrue(app.syncer.run())
        assertTrue(offlineTitle in serverTitles())

        // Server unreachable: the change waits in the outbox, then goes when the server is back.
        val token = app.prefs.token!!
        app.prefs.pair("http://10.0.2.2:1/", token)
        val later = "While offline ${System.nanoTime()}"
        app.repo.add(TaskDraft(later))
        assertFalse(app.syncer.run())
        assertEquals(Syncer.Status.OFFLINE, app.syncer.status.value)
        app.prefs.pair(server!!, token)
        assertTrue(app.syncer.run())
        assertTrue(later in serverTitles())

        // Added by text through the agent (mock provider), arrives on the phone with the next sync.
        val reply = app.api.post("/api/agent/message", buildJsonObject { put("text", "add Call Kian tomorrow at 10") })
        assertTrue(reply["actions"]!!.jsonArray.isNotEmpty())
        assertTrue(app.syncer.run())
        val local = app.repo.allOpen().first { it.title == "Call Kian" }
        assertEquals("10:00", local.dueTime)
        assertTrue(local.remindAt != null)

        // A change on the server (done elsewhere) reaches the phone.
        web.patch("/api/tasks/${local.id}", buildJsonObject { put("done", true) })
        assertTrue(app.syncer.run())
        assertTrue(app.repo.get(local.id)!!.doneAt != null)
    }

    @Test fun voicePlanNeedsConfirmation() = runBlocking {
        pair()
        val item = "نان بخر ${System.nanoTime() % 100000}" // unique, so a server kept from an earlier run does not matter
        // The mock provider reads the transcript after a marker in the "audio" (the real recorder is not used here).
        val audio = java.io.File(app.cacheDir, "test.m4a").apply { writeBytes("....DABIR-TRANSCRIPT:اضافه کن $item".toByteArray()) }
        val transcript = app.api.upload("/api/agent/transcribe", audio, "audio/mp4")["transcript"]!!.jsonPrimitive.content
        assertEquals("اضافه کن $item", transcript)
        val plan = app.api.post("/api/agent/plan", buildJsonObject { put("text", transcript); put("source", "voice") })
        assertTrue(app.syncer.run())
        assertTrue(item !in app.repo.allOpen().map { it.title }) // nothing saved before confirming
        app.api.post("/api/agent/apply", buildJsonObject { put("plan_id", plan["plan_id"]!!.jsonPrimitive.content) })
        assertTrue(app.syncer.run())
        assertTrue(item in app.repo.allOpen().map { it.title })
    }

    /** A camera-size photo is shrunk on the phone and read by the (mock) vision model; tasks wait for confirmation. */
    @Test fun notebookPhotoIsShrunkAndRead() = runBlocking {
        pair()
        val big = android.graphics.Bitmap.createBitmap(4000, 3000, android.graphics.Bitmap.Config.ARGB_8888).apply { eraseColor(android.graphics.Color.WHITE) }
        val src = java.io.File(app.cacheDir, "camera.jpg").apply { outputStream().use { big.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, it) } }
        val jpeg = io.github.amirabbasjadidi.dabir.ui.shrinkPhoto(app, android.net.Uri.fromFile(src))
        val size = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeFile(jpeg.path, size)
        assertEquals(1600, maxOf(size.outWidth, size.outHeight))
        val lines = app.api.upload("/api/agent/read-photo", jpeg, "image/jpeg")["transcript"]!!.jsonPrimitive.content
        assertTrue(lines, "زنگ به کیان" in lines) // the mock's stand-in handwriting
        val plan = app.api.post("/api/agent/plan", buildJsonObject { put("text", lines); put("source", "photo") })
        assertTrue(plan["actions"]!!.jsonArray.isNotEmpty())
    }

    @Test fun thinkWithMeKeepsTheConversation() = runBlocking {
        pair()
        val first = app.api.post("/api/agent/message", buildJsonObject { put("text", "این هفته روی چی تمرکز کنم؟"); put("mode", "think") })
        val id = first["conversation_id"]!!.jsonPrimitive.content
        val history = app.api.get("/api/agent/conversations/$id")["messages"]!!.jsonArray
        assertTrue(history.any { it.jsonObject["role"]!!.jsonPrimitive.content == "user" })
    }

    /** CI puts the Persian Piper voice on the server (as the installer does); the phone downloads and uses it. */
    @Test fun persianVoiceDownloadsAndSpeaks() = runBlocking {
        pair()
        assertTrue(app.api.get("/api/voice")["available"]!!.jsonPrimitive.content == "true")
        app.piper.remove()
        var last = 0f
        app.piper.install(app.api) { last = it }
        assertTrue(app.piper.installed)
        assertEquals(1f, last, 0.001f)
        val (samples, rate) = app.piper.synthesize("باشه، «زنگ به کیان» برای فردا ساعت ده ثبت شد.")!!
        assertEquals(22050, rate)
        assertTrue(samples.size > rate) // more than a second of speech
        assertTrue(samples.any { kotlin.math.abs(it) > 0.05f }) // not silence
    }

    @Test fun revokedDeviceIsNoticed() = runBlocking {
        pair()
        assertTrue(app.syncer.run())
        val phone = web.request("GET", "/api/devices").jsonArray.last { it.jsonObject["platform"]!!.jsonPrimitive.content == "android" }
        web.request("DELETE", "/api/devices/${phone.jsonObject["id"]!!.jsonPrimitive.content}")
        assertFalse(app.syncer.run())
        assertEquals(Syncer.Status.REVOKED, app.syncer.status.value)
    }
}
