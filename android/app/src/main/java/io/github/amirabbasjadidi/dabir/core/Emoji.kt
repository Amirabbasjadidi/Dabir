package io.github.amirabbasjadidi.dabir.core

/**
 * Removes emoji and pictographs so no voice reads them aloud ("smiling face"). Explicit ranges instead of
 * \p{Emoji}: that property also matches digits, # and *, and Android's ICU and the JVM differ in support.
 * A ZWJ is only removed when it joins emoji (Persian text can use it on its own); keycaps keep their digit.
 */
object Emoji {
    private const val PICTO = "[\\x{1F000}-\\x{1FAFF}\\x{2600}-\\x{27BF}\\x{2300}-\\x{23FF}\\x{2B00}-\\x{2BFF}" +
        "\\x{25A0}-\\x{25FF}\\x{2190}-\\x{21FF}\\x{203C}\\x{2049}\\x{2139}\\x{24C2}\\x{3030}\\x{303D}\\x{3297}\\x{3299}]"
    private const val MOD = "[\\x{FE00}-\\x{FE0F}\\x{1F3FB}-\\x{1F3FF}\\x{E0020}-\\x{E007F}\\x{20E3}]"
    private val SEQUENCE = Regex("$PICTO$MOD*(?:\\x{200D}$PICTO$MOD*)*|$MOD+")
    private val SPACES = Regex("[ \\t]{2,}")

    fun strip(text: String): String =
        text.replace(SEQUENCE, "").replace(SPACES, " ").lines().joinToString("\n") { it.trim() }.trim()
}
