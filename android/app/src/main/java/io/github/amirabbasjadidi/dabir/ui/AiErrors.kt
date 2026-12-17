package io.github.amirabbasjadidi.dabir.ui

import android.content.Context
import io.github.amirabbasjadidi.dabir.R
import io.github.amirabbasjadidi.dabir.ai.ProviderException
import io.github.amirabbasjadidi.dabir.ai.ProviderException.Kind

/** An AI failure in the user's language. */
fun Context.aiError(e: Throwable): String = when ((e as? ProviderException)?.kind) {
    Kind.NOT_CONFIGURED -> getString(R.string.ai_not_configured)
    Kind.NO_VISION_MODEL -> getString(R.string.ai_no_vision)
    Kind.INSECURE_URL -> getString(R.string.ai_insecure_url)
    Kind.BAD_KEY -> getString(R.string.ai_bad_key)
    Kind.NETWORK -> getString(R.string.error_network)
    Kind.TIMEOUT -> getString(R.string.ai_timeout)
    Kind.HTTP -> getString(R.string.ai_http, (e as ProviderException).status)
    Kind.BAD_ANSWER -> getString(R.string.ai_bad_answer)
    null -> e.message ?: e.javaClass.simpleName
}
