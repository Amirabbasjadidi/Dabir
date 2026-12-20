package io.github.amirabbasjadidi.dabir.core

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Persian short-vowel marks (اعراب): fatha, damma, kasra, shadda and sukun. tiny-ava reads them, so with that engine
 * the agent writes them on words that could be misread; people see the text without them. Tanvin («مثلاً») is part of
 * ordinary spelling and stays.
 */
object Diacritics {
    private val MARKS = Regex("[\\u064E-\\u0652]")

    fun strip(text: String): String = text.replace(MARKS, "")

    /** [args] with the marks taken out of every string (tool arguments are stored as typed). */
    fun strip(args: JsonObject): JsonObject = JsonObject(args.mapValues { (_, v) -> strip(v) })

    private fun strip(e: JsonElement): JsonElement = when (e) {
        is JsonObject -> strip(e)
        is JsonArray -> JsonArray(e.map(::strip))
        is JsonPrimitive -> if (e.isString) JsonPrimitive(strip(e.content)) else e
    }
}
