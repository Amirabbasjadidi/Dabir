package io.github.amirabbasjadidi.dabir.ai

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Provider settings (no secrets here; the key is in [SecretStore]). Changes apply to the next call. */
data class AiConfig(
    val baseUrl: String = DEFAULT_BASE_URL,
    val mainModel: String = "gpt-6-luna",
    val fallbackModel: String = "gpt-6.1-sol",
    val thinkModel: String = "gpt-6.1-sol",
    val sttModel: String = STT_MODELS.first(),
    val visionModel: String = "gpt-6-luna", // reads images on AvalAI (checked 2026-12-18); "Test photo reading" checks others
    /** Text to speech for the AI voices: OpenAI voices (marin, cedar) and ElevenLabs voices use different models. */
    val ttsModel: String = "gpt-audio-1.5",
    val elevenModel: String = "eleven_v4",
    val timeoutSec: Int = 60,
    val fallbackAfterSec: Int = 8,
) {
    companion object {
        const val DEFAULT_BASE_URL = "https://api.avalai.ir/v1"
        /** Speech-to-text models offered in AI settings, default first. */
        val STT_MODELS = listOf("gpt-transcribe", "groq.whisper-large-v3-turbo", "scribe_v3")
        /** The default before v1.7.0; a saved copy of it (Save writes every field) follows the new default. */
        const val OLD_STT_DEFAULT = "gpt-4o-mini-transcribe"
    }
}

class AiSettings(context: Context) {
    private val sp = context.getSharedPreferences("ai", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(read())
    val state: StateFlow<AiConfig> = _state

    private fun read() = AiConfig().let { d ->
        AiConfig(
            baseUrl = sp.getString("baseUrl", d.baseUrl)!!, mainModel = sp.getString("mainModel", d.mainModel)!!,
            fallbackModel = sp.getString("fallbackModel", d.fallbackModel)!!, thinkModel = sp.getString("thinkModel", d.thinkModel)!!,
            sttModel = sp.getString("sttModel", d.sttModel)!!.let { if (it == AiConfig.OLD_STT_DEFAULT) d.sttModel else it }, visionModel = sp.getString("visionModel", d.visionModel)!!,
            ttsModel = sp.getString("ttsModel", d.ttsModel)!!, elevenModel = sp.getString("elevenModel", d.elevenModel)!!,
            timeoutSec = sp.getInt("timeoutSec", d.timeoutSec), fallbackAfterSec = sp.getInt("fallbackAfterSec", d.fallbackAfterSec),
        )
    }

    fun save(c: AiConfig) {
        sp.edit(commit = true) {
            putString("baseUrl", c.baseUrl.trim().trimEnd('/')); putString("mainModel", c.mainModel.trim())
            putString("fallbackModel", c.fallbackModel.trim()); putString("thinkModel", c.thinkModel.trim())
            putString("sttModel", c.sttModel.trim()); putString("visionModel", c.visionModel.trim())
            putString("ttsModel", c.ttsModel.trim()); putString("elevenModel", c.elevenModel.trim())
            putInt("timeoutSec", c.timeoutSec.coerceIn(10, 300)); putInt("fallbackAfterSec", c.fallbackAfterSec.coerceIn(2, 60))
        }
        _state.value = read()
    }

    /** After a restore wrote the file directly. */
    fun reload() { _state.value = read() }
}
