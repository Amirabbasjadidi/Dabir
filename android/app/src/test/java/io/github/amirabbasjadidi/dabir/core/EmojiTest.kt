package io.github.amirabbasjadidi.dabir.core

import io.github.amirabbasjadidi.dabir.agent.Prompt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class EmojiTest {
    @Test fun persianKeepsItsLettersAndJoiners() {
        assertEquals("سلام! کارت ثبت شد.", Emoji.strip("سلام! 😊 کارت ثبت شد. ✅"))
        // ZWNJ in می‌خواهم stays, and a lone ZWJ in Persian text is not touched.
        assertEquals("می‌خواهم فردا بروم", Emoji.strip("می‌خواهم 🙏🏽 فردا بروم"))
        assertEquals("ک\u200Dه", Emoji.strip("ک\u200Dه"))
        assertEquals("۱۲ کار انجام شد", Emoji.strip("۱۲ کار انجام شد 🎉🎉"))
    }

    @Test fun englishSequencesGoWhole() {
        assertEquals("Done", Emoji.strip("Done 👨‍👩‍👧‍👦"))        // ZWJ family
        assertEquals("Great job", Emoji.strip("Great 👍🏻 job"))     // skin tone
        assertEquals("Love it", Emoji.strip("Love ❤️ it"))         // variation selector
        assertEquals("From Iran", Emoji.strip("From 🇮🇷 Iran"))      // flag
        assertEquals("Press 1 now", Emoji.strip("Press 1️⃣ now"))   // keycap keeps the digit
        assertEquals("At 9:30, call #2", Emoji.strip("⏰ At 9:30, call #2 ⭐"))
        assertEquals("", Emoji.strip("🙂"))
    }

    @Test fun multilineRepliesStayReadable() {
        assertEquals("Today:\nBuy bread\nCall Sara", Emoji.strip("📋 Today:\n🛒 Buy bread\n📞 Call Sara"))
    }

    @Test fun promptForbidsEmoji() {
        val p = Prompt.system(Prompt.Profile("", "en", "friendly", listOf(), "UTC"), LocalDateTime.now(), listOf(), "chat")
        assertTrue(p.contains("Never use emoji"))
    }
}
