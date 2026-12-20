package io.github.amirabbasjadidi.dabir.core

import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import org.junit.Assert.assertEquals
import org.junit.Test

class DiacriticsTest {
    @Test fun shortVowelMarksGoTanvinAndHamzaStay() {
        assertEquals("کتاب من", Diacritics.strip("کِتابِ مَن"))
        assertEquals("اول", Diacritics.strip("اوّل"))
        assertEquals("مثلاً خانهٔ ما", Diacritics.strip("مَثَلاً خانهٔ ما")) // tanvin and hamza above are spelling
        assertEquals("Hello", Diacritics.strip("Hello"))
    }

    @Test fun toolArguments() {
        val args = buildJsonObject { put("title", "خریدِ گُل"); put("priority", 2); putJsonArray("tags") { add(JsonPrimitive("کارِ")) } }
        assertEquals(buildJsonObject { put("title", "خرید گل"); put("priority", 2); putJsonArray("tags") { add(JsonPrimitive("کار")) } },
            Diacritics.strip(args))
    }
}
