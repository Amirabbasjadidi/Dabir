package io.github.amirabbasjadidi.dabir.net

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PairingTest {
    @Test fun parsesQrLink() {
        val l = Pairing.parseLink("dabir://pair?server=http%3A%2F%2Fdabir.lan%2F&code=ABCDE23456")!!
        assertEquals("http://dabir.lan/", l.server)
        assertEquals("ABCDE23456", l.code)
    }

    @Test fun rejectsOtherLinks() {
        assertNull(Pairing.parseLink("https://example.com"))
        assertNull(Pairing.parseLink("dabir://pair?server=x"))
        assertNull(Pairing.parseLink("simplecloud://pair?server=a&code=b"))
        assertNull(Pairing.parseLink("not a link at all"))
    }

    @Test fun normalizesCode() {
        assertEquals("ABCDE23456", Pairing.normalizeCode("abcde-23456"))
        assertEquals("ABCDE23456", Pairing.normalizeCode("ABCDE ۲۳۴۵۶"))
    }

    private fun ok(s: String) = (Pairing.serverUrl(s) as Pairing.Address.Ok).url.toString()

    @Test fun httpAllowedOnlyForLocalHosts() {
        assertEquals("http://dabir.lan/", ok("dabir.lan"))
        assertEquals("http://192.168.1.10:8080/", ok("http://192.168.1.10:8080/some/path?x=1"))
        assertEquals("http://10.0.0.5/", ok("10.0.0.5"))
        assertEquals("http://172.20.1.1/", ok("172.20.1.1"))
        assertEquals("http://nas.local/", ok("nas.local"))
        assertEquals("https://dabir.example.com/", ok("https://dabir.example.com"))
        assertEquals(Pairing.Address.HttpsRequired, Pairing.serverUrl("dabir.example.com"))
        assertEquals(Pairing.Address.HttpsRequired, Pairing.serverUrl("http://8.8.8.8"))
        assertEquals(Pairing.Address.HttpsRequired, Pairing.serverUrl("http://172.32.0.1"))
        assertEquals(Pairing.Address.HttpsRequired, Pairing.serverUrl("http://192.168.1.1.evil.com"))
        assertEquals(Pairing.Address.HttpsRequired, Pairing.serverUrl("http://lan.example.com"))
        assertEquals(Pairing.Address.Invalid, Pairing.serverUrl(""))
        assertEquals(Pairing.Address.Invalid, Pairing.serverUrl("ftp://x"))
    }

    @Test fun ipv6() {
        assertTrue(Pairing.isLocalHost("fd12:3456::1"))
        assertTrue(Pairing.isLocalHost("fe80::1"))
        assertTrue(Pairing.isLocalHost("::1"))
        assertFalse(Pairing.isLocalHost("2001:db8::1"))
    }
}
