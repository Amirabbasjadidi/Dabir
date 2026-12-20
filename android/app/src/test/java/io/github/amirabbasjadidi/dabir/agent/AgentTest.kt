package io.github.amirabbasjadidi.dabir.agent

import io.github.amirabbasjadidi.dabir.ai.AiConfig
import io.github.amirabbasjadidi.dabir.ai.Provider
import io.github.amirabbasjadidi.dabir.testing.MemoryConversations
import io.github.amirabbasjadidi.dabir.testing.MemoryStore
import io.github.amirabbasjadidi.dabir.testing.MockAi
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class AgentTest {
    private val mock = MockAi()
    private val server = MockWebServer().apply { dispatcher = mock }
    private val store = MemoryStore()
    private val conversations = MemoryConversations()
    private val now = LocalDateTime.of(2026, 12, 17, 10, 30) // a Thursday
    private val today: LocalDate = now.toLocalDate()
    private var lang = "fa"
    private var marks = false // tiny-ava reads the replies
    private lateinit var agent: Agent

    @Before fun start() {
        server.start()
        val cfg = AiConfig(baseUrl = server.url("/v1").toString(), timeoutSec = 5)
        agent = Agent(Provider({ cfg }, { "k" }), store, conversations,
            profile = { Prompt.Profile("سارا", lang, "friendly", listOf("ماهگون"), "Asia/Tehran", diacritics = marks) },
            thinkModel = { "gpt-6.1-sol" }, morningTime = { "08:00" }, zone = { ZoneId.of("Asia/Tehran") }, now = { now })
    }

    @After fun stop() = server.close()

    private fun args(vararg kv: Pair<String, Any>) = buildJsonObject {
        kv.forEach { (k, v) -> when (v) { is Int -> put(k, v); is Boolean -> put(k, v); else -> put(k, v.toString()) } }
    }

    /** With tiny-ava the prompt asks for short-vowel marks; the screen and the task list get the text without them. */
    @Test fun diacriticsAreSpokenButNotShown() = runBlocking {
        marks = true
        mock.script += MockAi.call("add_task", args("title" to "جلسهٔ کاریِ فردا"))
        mock.script += MockAi.say("جلسهٔ کاریِ فردا را اضافه کردم؛ گُل‌ها را هم یادت نرود.")
        val r = agent.run("جلسه کاری فردا رو اضافه کن")
        assertTrue(mock.requests.first().toString().contains("اعراب برای خواندن"))
        assertEquals("جلسهٔ کاری فردا را اضافه کردم؛ گل‌ها را هم یادت نرود.", r.reply)
        assertEquals("جلسهٔ کاریِ فردا را اضافه کردم؛ گُل‌ها را هم یادت نرود.", r.speech)
        assertEquals("جلسهٔ کاری فردا", store.live().single().title) // stored without marks; the hamza of «جلسهٔ» stays
        assertEquals(listOf(false to "جلسهٔ کاری فردا را اضافه کردم؛ گل‌ها را هم یادت نرود."), agent.transcript(r.conversationId).drop(1))
    }

    /** Any other engine: no rule in the prompt, and the reply is shown and spoken exactly as written. */
    @Test fun otherEnginesAreUnchanged() = runBlocking {
        mock.script += MockAi.say("گُل‌ها را بخر.")
        val r = agent.run("یادم بنداز گل بخرم")
        assertTrue(!mock.requests.first().toString().contains("اعراب برای خواندن"))
        assertEquals("گُل‌ها را بخر.", r.reply)
        assertEquals(r.reply, r.speech)
    }

    @Test fun textCommandAddsWithUndo() = runBlocking {
        val r = agent.run("فردا ساعت ۵ جلسه با آرش")
        val t = store.live().single()
        assertEquals("جلسه با آرش", t.title)
        assertEquals(today.plusDays(1).toString(), t.dueDate)
        assertEquals("17:00", t.dueTime)
        assertTrue(r.reply.contains("جلسه با آرش"))
        store.undo(r.undo!!)
        assertTrue(store.live().isEmpty())
    }

    /** The full-screen chat opens the command bar's conversation and shows its turns, without tool traffic. */
    @Test fun transcriptShowsTheSameConversation() = runBlocking {
        mock.script += MockAi.call("add_task", args("title" to "خرید شیر"))
        mock.script += MockAi.say("خرید شیر را اضافه کردم.")
        val first = agent.run("خرید شیر")
        mock.script += MockAi.say("فقط همین یکی.")
        val second = agent.run("چند کار دارم؟", "apply", first.conversationId)
        assertEquals(first.conversationId, second.conversationId)
        assertEquals(listOf(true to "خرید شیر", false to "خرید شیر را اضافه کردم.", true to "چند کار دارم؟", false to "فقط همین یکی."),
            agent.transcript(first.conversationId))
        assertTrue(agent.transcript("unknown").isEmpty())
    }

    @Test fun systemPromptHasTheDateTableAndVocabulary() = runBlocking {
        agent.run("خرید شیر")
        val system = mock.requests.first()["messages"].toString()
        assertTrue(system.contains("| +1 | جمعه | 2026-12-18 | 27 آذر 1405 |"))
        assertTrue(system.contains("ماهگون"))
    }

    @Test fun duplicateMutatingCallIsSkipped() = runBlocking {
        val add = "add_task" to args("title" to "خرید کاغذ")
        mock.script += MockAi.calls(add, add)
        mock.script += MockAi.say("ثبت شد.")
        val r = agent.run("خرید کاغذ")
        assertEquals(1, store.live().size)
        assertEquals(1, r.actions.size)
    }

    @Test fun timeWithoutDateThatHasPassedMeansTomorrow() = runBlocking {
        mock.script += MockAi.call("add_task", args("title" to "دارو", "time" to "09:00"))
        mock.script += MockAi.say("باشه")
        agent.run("ساعت نه دارو")
        assertEquals(today.plusDays(1).toString(), store.live().single().dueDate)
    }

    @Test fun badDateIsReportedToTheModelNotSaved() = runBlocking {
        mock.script += MockAi.call("add_task", args("title" to "x", "date" to "1405-09-27"))
        mock.script += MockAi.say("تاریخ را نفهمیدم؟")
        val r = agent.run("x")
        assertTrue(store.live().isEmpty())
        assertTrue(r.actions.isEmpty())
        assertTrue(mock.requests.last()["messages"].toString().contains("bad date"))
    }

    @Test fun planChangesNothingUntilApplied() = runBlocking {
        mock.script += MockAi.calls("add_task" to args("title" to "خرید شیر"), "add_task" to args("title" to "زنگ به کیان", "date" to "2026-12-18", "time" to "10:00"))
        mock.script += MockAi.say("دو کار اضافه می‌کنم.")
        val r = agent.run("خرید شیر و فردا ساعت ده زنگ به کیان", "plan")
        assertTrue(store.live().isEmpty())
        assertEquals(2, r.actions.size)
        assertNull(r.undo)
        val (applied, undo) = agent.apply(r.planId!!, setOf(1))
        assertEquals(1, applied.size)
        assertEquals("زنگ به کیان", store.live().single().title)
        assertEquals(emptyList<Action>() to null, agent.apply(r.planId!!)) // a plan applies once
        store.undo(undo!!)
        assertTrue(store.live().isEmpty())
    }

    @Test fun whatsLeftAndIDidUseFindTasks() = runBlocking {
        store.add(io.github.amirabbasjadidi.dabir.data.TaskDraft("تماس با بانک", dueDate = today.toString()))
        val left = agent.run("امروز چی مونده؟")
        assertTrue(left.reply.contains("بانک"))
        assertTrue(left.actions.isEmpty())
        val did = agent.run("تماس با بانک رو انجام دادم")
        assertEquals("complete_task", did.actions.single().tool)
        assertNotNull(store.all().single().doneAt)
    }

    @Test fun followupRemindsOnTheMorningOfTheDay() = runBlocking {
        mock.script += MockAi.call("add_followup", args("person" to "آقای رستمی", "what" to "پیش‌فاکتور", "date" to "2026-12-23"))
        mock.script += MockAi.say("پیگیری ثبت شد.")
        agent.run("رستمی تا چهارشنبه پیش‌فاکتور می‌فرسته")
        val t = store.live().single()
        assertEquals("followup", t.kind)
        assertEquals("آقای رستمی", t.person)
        assertEquals("2026-12-23T04:30:00Z", t.remindAt) // 08:00 Tehran
    }

    @Test fun weeklyRecurrenceWithCategory() = runBlocking {
        mock.script += MockAi.call("add_task", buildJsonObject {
            put("title", "جلسهٔ هفتگی"); put("time", "09:00"); put("date", "2026-12-19"); put("category", "کارخونه")
            putJsonObject("recurrence") { put("freq", "weekly"); put("weekdays", kotlinx.serialization.json.JsonArray(listOf(kotlinx.serialization.json.JsonPrimitive("sat")))) }
        })
        mock.script += MockAi.say("ثبت شد")
        agent.run("هر شنبه ساعت نه جلسهٔ هفتگی کارخونه")
        val t = store.live().single()
        assertEquals("c0", t.categoryId)
        assertTrue(t.recurrence!!.contains("weekly"))
    }

    @Test fun emptyAnswerGetsOneNudgeThenSummary() = runBlocking {
        mock.script += MockAi.call("add_idea", args("text" to "کمپین یلدا"))
        mock.script += MockAi.say("")
        mock.script += MockAi.say("")
        val r = agent.run("یه ایده: کمپین یلدا")
        assertEquals(3, mock.requests.size)
        assertTrue(r.reply.contains("کمپین یلدا"))
    }

    @Test fun conversationContinuesAndThinkUsesThinkModel() = runBlocking {
        mock.script += MockAi.say("بله؟")
        val first = agent.run("یه سؤال دارم", "think")
        mock.script += MockAi.say("حتماً.")
        val second = agent.run("اولویت‌ها چیه؟", "think", first.conversationId)
        assertEquals(first.conversationId, second.conversationId)
        assertEquals(listOf("gpt-6.1-sol", "gpt-6.1-sol"), mock.chatModels())
        assertTrue(mock.requests.last()["messages"].toString().contains("یه سؤال دارم"))
    }

    @Test fun photoGoesWithEveryTurnButIsNeverStored() = runBlocking {
        val cfg = AiConfig(baseUrl = server.url("/v1").toString(), timeoutSec = 5)
        val photoAgent = Agent(Provider({ cfg }, { "k" }), store, conversations,
            profile = { Prompt.Profile("سارا", lang, "friendly", listOf(), "Asia/Tehran") },
            thinkModel = { "gpt-6.1-sol" }, morningTime = { "08:00" }, visionModel = { "vision-x" }, now = { now })
        val jpeg = byteArrayOf(1, 2, 3)
        mock.script += MockAi.say("دو کار دیدم: خرید شیر و زنگ به کیان. اضافه کنم؟")
        val first = photoAgent.run("کارهای این صفحه را اضافه کن", "chat", null, jpeg)
        mock.script += MockAi.say("باشه.")
        photoAgent.run("آره", "chat", first.conversationId, jpeg)
        assertEquals(2, mock.requests.size)
        mock.requests.forEach {
            assertEquals("vision-x", it["model"].toString().trim('"'))
            assertTrue(it["messages"].toString().contains("data:image/jpeg;base64,AQID"))
        }
        assertTrue(mock.requests[1]["messages"].toString().contains("کارهای این صفحه را اضافه کن")) // the chat continues
        assertTrue(conversations.saved.values.none { it.toString().contains("image_url") })
        assertTrue(Prompt.system(Prompt.Profile("", "fa", "friendly", listOf(), "UTC"), now, listOf(), "chat").contains("انجام بدم؟"))
    }

    @Test fun alarmAndExtraReminders() = runBlocking {
        mock.script += MockAi.call("add_task", buildJsonObject {
            put("title", "جلسه با تیم"); put("date", today.plusDays(1).toString()); put("time", "15:00"); put("alarm", true)
            put("extra_reminders", kotlinx.serialization.json.buildJsonArray {
                add(buildJsonObject { put("minutes_before", 60); put("alarm", true) })
                add(buildJsonObject { put("minutes_before", 15) })
            })
        })
        mock.script += MockAi.say("ثبت شد.")
        agent.run("فردا ساعت سه جلسه با تیم، یه ساعت قبل زنگ بزن و یه ربع قبل خبرم کن")
        val t = store.live().single()
        assertTrue(t.alarm)
        assertEquals("60a,15n", t.alertsBefore)
    }

    @Test fun englishPrompt() = runBlocking {
        lang = "en"
        agent.run("add call Daniel tomorrow at 3")
        val t = store.live().single()
        assertEquals("call Daniel", t.title)
        assertEquals("15:00", t.dueTime)
        assertTrue(mock.requests.first()["messages"].toString().contains("You are"))
    }
}
