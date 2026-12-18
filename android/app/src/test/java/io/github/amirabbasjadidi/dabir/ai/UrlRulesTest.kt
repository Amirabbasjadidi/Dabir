package io.github.amirabbasjadidi.dabir.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UrlRulesTest {
    private fun ok(s: String) = (UrlRules.baseUrl(s) as UrlRules.Address.Ok).url.toString()

    @Test fun keepsThePathAndAllowsHttpOnlyForLocalHosts() {
        assertEquals("https://api.avalai.ir/v1", ok("https://api.avalai.ir/v1"))
        assertEquals("http://192.168.1.10:8080/v1", ok("http://192.168.1.10:8080/v1?x=1"))
        assertEquals("http://llm.lan/v1", ok("llm.lan/v1"))
        assertEquals("http://10.0.0.5/", ok("10.0.0.5"))
        assertEquals("http://nas.local/", ok("nas.local"))
        assertEquals(UrlRules.Address.HttpsRequired, UrlRules.baseUrl("api.example.com/v1"))
        assertEquals(UrlRules.Address.HttpsRequired, UrlRules.baseUrl("http://8.8.8.8/v1"))
        assertEquals(UrlRules.Address.HttpsRequired, UrlRules.baseUrl("http://172.32.0.1"))
        assertEquals(UrlRules.Address.HttpsRequired, UrlRules.baseUrl("http://192.168.1.1.evil.com"))
        assertEquals(UrlRules.Address.HttpsRequired, UrlRules.baseUrl("http://lan.example.com"))
        assertEquals(UrlRules.Address.Invalid, UrlRules.baseUrl(""))
        assertEquals(UrlRules.Address.Invalid, UrlRules.baseUrl("ftp://x"))
    }

    @Test fun ipv6() {
        assertTrue(UrlRules.isLocalHost("fd12:3456::1"))
        assertTrue(UrlRules.isLocalHost("fe80::1"))
        assertTrue(UrlRules.isLocalHost("::1"))
        assertFalse(UrlRules.isLocalHost("2001:db8::1"))
    }
}
