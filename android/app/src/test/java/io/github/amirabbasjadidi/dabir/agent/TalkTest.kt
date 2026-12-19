package io.github.amirabbasjadidi.dabir.agent

import io.github.amirabbasjadidi.dabir.ai.AiConfig
import io.github.amirabbasjadidi.dabir.ai.Provider
import io.github.amirabbasjadidi.dabir.testing.MemoryConversations
import io.github.amirabbasjadidi.dabir.testing.MemoryStore
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

/**
 * Voice mode ("talk"): the agent asks before changing anything and acts on the next "yes", with any correction.
 * Needs the real model, so it only runs with AVALAI_API_KEY set (like the evaluation set).
 */
class TalkTest {
    private val zone = ZoneId.of("Asia/Tehran")
    private val key = System.getenv("AVALAI_API_KEY").orEmpty()

    private fun agent(store: MemoryStore, lang: String) = Agent(Provider({ AiConfig() }, { key }), store, MemoryConversations(),
        profile = { Prompt.Profile("سارا", lang, "friendly", emptyList(), zone.id) }, thinkModel = { "" }, morningTime = { "08:00" }, zone = { zone })

    private fun asked(reply: String) = "؟" in reply || "?" in reply

    @Test fun asksThenAddsOnYes() = runBlocking {
        assumeTrue(key.isNotBlank())
        val store = MemoryStore()
        val a = agent(store, "fa")
        val first = a.run("فردا باید به مامانم زنگ بزنم و نون بخرم", "talk")
        assertTrue("should ask first: ${first.reply}", first.actions.isEmpty() && asked(first.reply))
        val second = a.run("آره", "talk", first.conversationId)
        val tomorrow = LocalDate.now(zone).plusDays(1).toString()
        assertEquals(second.reply, 2, store.all().size)
        assertTrue(store.all().all { it.dueDate == tomorrow })
    }

    @Test fun correctionWhileAgreeing() = runBlocking {
        assumeTrue(key.isNotBlank())
        val store = MemoryStore()
        val a = agent(store, "fa")
        val first = a.run("یه جلسه با آرش برای فردا ساعت ده بذار", "talk")
        assertTrue("should ask first: ${first.reply}", first.actions.isEmpty())
        val second = a.run("آره ولی ساعت یازده", "talk", first.conversationId)
        assertEquals(second.reply, listOf("11:00"), store.all().map { it.dueTime })
    }

    @Test fun english() = runBlocking {
        assumeTrue(key.isNotBlank())
        val store = MemoryStore()
        val a = agent(store, "en")
        val first = a.run("Remind me to call the dentist tomorrow", "talk")
        assertTrue("should ask first: ${first.reply}", first.actions.isEmpty() && asked(first.reply))
        val second = a.run("yes please", "talk", first.conversationId)
        assertEquals(second.reply, 1, store.all().size)
    }
}
