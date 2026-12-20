package io.github.amirabbasjadidi.dabir.ui

import android.content.Context
import io.github.amirabbasjadidi.dabir.DabirApp
import io.github.amirabbasjadidi.dabir.R
import io.github.amirabbasjadidi.dabir.ai.DebugLog
import io.github.amirabbasjadidi.dabir.ai.ProviderException
import io.github.amirabbasjadidi.dabir.ai.ProviderException.Kind

/**
 * An AI failure in the user's language. 429 gets its own message (out of credit or over the limit); in debug mode
 * the provider's own error text follows, so the cause is visible without opening the log.
 */
fun Context.aiError(e: Throwable): String {
    val base = baseError(e)
    val body = (e as? ProviderException)?.body?.trim().orEmpty()
    return if (body.isNotEmpty() && DabirApp.get(this).debug.on) "$base\n${DebugLog.scrub(body).take(600)}" else base
}

private fun Context.baseError(e: Throwable): String = if ((e as? ProviderException)?.limited == true) getString(R.string.ai_limited)
else when ((e as? ProviderException)?.kind) {
    Kind.NOT_CONFIGURED -> getString(R.string.ai_not_configured)
    Kind.NO_VISION_MODEL -> getString(R.string.ai_no_vision)
    Kind.INSECURE_URL -> getString(R.string.ai_insecure_url)
    Kind.BAD_KEY -> getString(R.string.ai_bad_key)
    Kind.NETWORK -> getString(R.string.error_network)
    Kind.TIMEOUT -> getString(R.string.ai_timeout)
    Kind.HTTP -> getString(R.string.ai_http, (e as ProviderException).status)
    Kind.BAD_ANSWER -> getString(R.string.ai_bad_answer)
    Kind.UNSUPPORTED_MODEL -> getString(R.string.ai_stt_unsupported)
    null -> e.message ?: e.javaClass.simpleName
}
