package io.github.amirabbasjadidi.dabir.update

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdatesTest {
    @Test fun newerVersions() {
        assertTrue(Updates.newer("v1.3.0", "1.2.0"))
        assertTrue(Updates.newer("v1.10.0", "1.9.9"))
        assertTrue(Updates.newer("v2.0.0", "1.12.3"))
    }

    @Test fun sameOlderOrOther() {
        assertFalse(Updates.newer("v1.2.0", "1.2.0"))
        assertFalse(Updates.newer("v1.1.9", "1.2.0"))
        assertFalse(Updates.newer("voice-en-1", "1.2.0"))
        assertFalse(Updates.newer("v1.3.0-beta", "1.2.0"))
    }
}
