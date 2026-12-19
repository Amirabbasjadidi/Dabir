package io.github.amirabbasjadidi.dabir.voice

/**
 * An AI voice for spoken replies. [eleven] voices go to the ElevenLabs model, the others (marin, cedar) to the
 * OpenAI speech model; both through the provider's /audio/speech. [lang] is where it is listed ("" = both).
 */
data class Voice(val id: String, val name: String, val lang: String, val eleven: Boolean = true, val custom: Boolean = false,
                 val nameFa: String? = null) {
    /** The name in the app's language (only the shared voices have both). */
    fun label(lang: String) = if (lang == "fa") nameFa ?: name else name
}

object Voices {
    /** Persian ElevenLabs voices chosen by the user; English ones are ElevenLabs "Infinity" voices (the old default
     *  voices expire on 2026-12-31). */
    val BUILT_IN = listOf(
        Voice("marin", "Marin", "", eleven = false, nameFa = "مارین"),
        Voice("cedar", "Cedar", "", eleven = false, nameFa = "سدار"),
        Voice("zagI4JNTfBvHyoNxaZWj", "آیلین", "fa"),
        Voice("01Hje9fLgarTAqnLKNEK", "میترا", "fa"),
        Voice("r1cYfgOxuf5xxbibU2hI", "پیمان", "fa"),
        Voice("PEdcOLzbXYhL8IKOswXB", "آران", "fa"),
        Voice("vJZ82xJdoy9JqX5RmoBD", "مرد استودیویی", "fa"),
        Voice("OZ0L6eISlOejga3XjDFt", "Talia", "en"),
        Voice("BFd5oBc2DDna33pSi4Gf", "Alicia", "en"),
        Voice("g7LVvkPWALzPxOQbF6OE", "Jade", "en"),
        Voice("l7kNoIfnJKPg7779LI2t", "Eddie", "en"),
        Voice("fnYMz3F5gMEDGMWcH1ex", "Finley", "en"),
        Voice("6WwXjDDEMyNmFG95zycZ", "Eldrin", "en"),
    )
    val DEFAULT = mapOf("fa" to "zagI4JNTfBvHyoNxaZWj", "en" to "OZ0L6eISlOejga3XjDFt")

    fun forLang(lang: String, custom: List<Voice>) = (BUILT_IN + custom).filter { it.lang.isEmpty() || it.lang == lang }

    fun find(id: String, custom: List<Voice>) = (BUILT_IN + custom).firstOrNull { it.id == id }

    private val ID = Regex("""^[A-Za-z0-9]{20}$""")
    private val IN_URL = Regex("""elevenlabs\.io/(?:[a-z-]+/)*voices?/(?:[^/?#]+/)?([A-Za-z0-9]{20})(?:[/?#]|$)|[?&]voiceId=([A-Za-z0-9]{20})""")

    /** The voice id from an ElevenLabs voice link (elevenlabs.io/voices/<id>, …/app/voice-library?voiceId=<id>) or a bare id. */
    fun elevenId(input: String): String? {
        val s = input.trim()
        if (ID.matches(s)) return s
        val m = IN_URL.find(s) ?: return null
        return m.groupValues[1].ifEmpty { m.groupValues[2] }.ifEmpty { null }
    }

    fun encode(v: List<Voice>) = v.joinToString("\n") { "${it.id}\t${it.lang}\t${it.name.replace('\t', ' ').replace('\n', ' ')}" }

    fun decode(s: String) = s.lines().mapNotNull { line ->
        val p = line.split('\t')
        if (p.size == 3 && ID.matches(p[0])) Voice(p[0], p[2], p[1], custom = true) else null
    }
}
