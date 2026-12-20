package io.github.amirabbasjadidi.dabir.voice

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class SentencesTest {
    @Test
    fun splitsOnSentenceEndsAndJoinsTinyPieces() {
        assertEquals(listOf("سلام!", "کار «خرید نان» برای فردا ثبت شد.", "چیز دیگری هست؟"),
            Sentences.split("سلام! کار «خرید نان» برای فردا ثبت شد. چیز دیگری هست؟"))
        assertEquals(listOf("1. Buy bread.", "Call Sara at 3.5 pm, please."), Sentences.split("1. Buy bread.\nCall Sara at 3.5 pm, please."))
        assertEquals(listOf("Done. Ok."), Sentences.split("Done. Ok."))
        assertEquals(listOf("Ok."), Sentences.split("Ok."))
        assertEquals(emptyList<String>(), Sentences.split("  "))
    }

    @Test
    fun aLongFirstSentenceIsCutAtItsFirstComma() {
        val first = "امروز سه کار داری که باید انجامشان بدهی، اولی خرید نان است و دومی تماس با سارا و سومی فرستادن گزارش هفتگی به مدیر پروژه."
        val parts = Sentences.split("$first بعدی.")
        assertEquals("امروز سه کار داری که باید انجامشان بدهی،", parts[0])
        assertTrue(parts[1].startsWith("اولی خرید نان"))
    }

    @Test
    fun playsInOrderWithAtMostTwoAhead() = runBlocking {
        val running = AtomicInteger(); var most = 0
        val played = mutableListOf<Int>()
        pipelined(6, ahead = 2, fetch = { i ->
            most = maxOf(most, running.incrementAndGet()); delay(if (i == 0) 30L else 5L); running.decrementAndGet(); i
        }) { i, v -> assertEquals(i, v); played += i; delay(20) }
        assertEquals((0..5).toList(), played)
        assertEquals(3, most) // the first sentence and the next two
    }

    @Test
    fun stoppingCancelsTheRequestsStillRunning() = runBlocking {
        val cancelled = AtomicInteger()
        val playing = CompletableDeferred<Unit>()
        val job = launch {
            pipelined(5, ahead = 2, fetch = { i ->
                if (i > 0) try { awaitCancellation() } finally { cancelled.incrementAndGet() }
                i
            }) { _, _ -> playing.complete(Unit); awaitCancellation() }
        }
        playing.await()
        job.cancelAndJoin()
        assertEquals(2, cancelled.get()) // sentences 2 and 3 were being made; 4 and 5 never started
    }
}
