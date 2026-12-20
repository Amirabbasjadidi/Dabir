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
    val timeoutSec: Int = 60,
    val fallbackAfterSec: Int = 8,
) {
    companion object {
        const val DEFAULT_BASE_URL = "https://api.avalai.ir/v1"
        /**
         * Speech-to-text models offered in AI settings, default first. All are accepted by AvalAI's
         * /audio/transcriptions (its full list: gpt-4o-mini-transcribe, gpt-4o-transcribe, gpt-4o-transcribe-diarize,
         * whisper-1, groq.whisper-large-v3, groq.whisper-large-v3-turbo, scribe_v1, scribe_v2).
         */
        val STT_MODELS = listOf("gpt-4o-mini-transcribe", "gpt-4o-transcribe", "groq.whisper-large-v3-turbo", "scribe_v2")
        /** Offered in v1.7.0–1.8.0 but rejected by the endpoint; a saved one becomes the default on update. */
        val RETIRED_STT = setOf("gpt-transcribe", "scribe_v3")

        /** The model to use for a saved [saved] one. */
        fun sttModel(saved: String) = if (saved in RETIRED_STT) STT_MODELS.first() else saved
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
            sttModel = AiConfig.sttModel(sp.getString("sttModel", d.sttModel)!!), visionModel = sp.getString("visionModel", d.visionModel)!!,
            timeoutSec = sp.getInt("timeoutSec", d.timeoutSec), fallbackAfterSec = sp.getInt("fallbackAfterSec", d.fallbackAfterSec),
        )
    }

    fun save(c: AiConfig) {
        sp.edit(commit = true) {
            putString("baseUrl", c.baseUrl.trim().trimEnd('/')); putString("mainModel", c.mainModel.trim())
            putString("fallbackModel", c.fallbackModel.trim()); putString("thinkModel", c.thinkModel.trim())
            putString("sttModel", c.sttModel.trim()); putString("visionModel", c.visionModel.trim())
            putInt("timeoutSec", c.timeoutSec.coerceIn(10, 300)); putInt("fallbackAfterSec", c.fallbackAfterSec.coerceIn(2, 60))
        }
        _state.value = read()
    }

    /** After a restore wrote the file directly. */
    fun reload() { _state.value = read() }
}
