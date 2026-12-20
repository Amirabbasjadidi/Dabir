package io.github.amirabbasjadidi.dabir.voice

/**
 * An AI voice for spoken replies. [eleven] voices go to the ElevenLabs model, the others (marin, cedar) to the
 * OpenAI speech model; both through the provider's /audio/speech. [lang] is where it is listed ("" = both).
 */
data class Voice(val id: String, val name: String, val lang: String, val eleven: Boolean = true, val custom: Boolean = false,
                 val about: About? = null)

object Voices {
    /** Persian ElevenLabs voices chosen by the user (Mitra was dropped: AvalAI answers 503 for it); English ones are ElevenLabs "Infinity" voices (the old default
     *  voices expire on 2026-12-31). */
    val BUILT_IN = listOf(
        Voice("marin", "Marin", "", eleven = false, about = About('f', "warm")),
        Voice("cedar", "Cedar", "", eleven = false, about = About('m', "deep")),
        Voice("zagI4JNTfBvHyoNxaZWj", "Aylin", "fa", about = About('f', "Persian")),
        Voice("r1cYfgOxuf5xxbibU2hI", "Peyman", "fa", about = About('m', "Persian")),
        Voice("PEdcOLzbXYhL8IKOswXB", "Aran", "fa", about = About('m', "Persian")),
        Voice("vJZ82xJdoy9JqX5RmoBD", "Studio Man", "fa", about = About('m', "studio")),
        Voice("OZ0L6eISlOejga3XjDFt", "Talia", "en", about = About('f')),
        Voice("BFd5oBc2DDna33pSi4Gf", "Alicia", "en", about = About('f')),
        Voice("g7LVvkPWALzPxOQbF6OE", "Jade", "en", about = About('f')),
        Voice("l7kNoIfnJKPg7779LI2t", "Eddie", "en", about = About('m')),
        Voice("fnYMz3F5gMEDGMWcH1ex", "Finley", "en", about = About('m')),
        Voice("6WwXjDDEMyNmFG95zycZ", "Eldrin", "en", about = About('m')),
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
