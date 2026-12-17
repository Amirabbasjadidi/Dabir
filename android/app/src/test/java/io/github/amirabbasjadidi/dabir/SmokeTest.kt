package io.github.amirabbasjadidi.dabir

import org.junit.Assert.assertEquals
import org.junit.Test

class SmokeTest {
    @Test fun buildConfigHasAppId() = assertEquals("io.github.amirabbasjadidi.dabir", BuildConfig.APPLICATION_ID)
}
