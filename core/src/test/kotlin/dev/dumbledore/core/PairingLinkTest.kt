package dev.dumbledore.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class PairingLinkTest {
    private val fp = "AB".repeat(32)

    private fun link(host: String = "192.168.1.20", port: String = "8765", fp: String = this.fp, code: String = "ABCDEFGHJK") =
        "dumbledore://pair?host=$host&port=$port&fp=$fp&code=$code"

    @Test
    fun `reads a good link`() {
        val parsed = assertNotNull(PairingLink.parse(link()))
        assertEquals(PairingLink("192.168.1.20", 8765, fp, "ABCDEFGHJK"), parsed)
    }

    @Test
    fun `normalizes case and whitespace`() {
        val parsed = assertNotNull(PairingLink.parse("  " + link(fp = fp.lowercase(), code = "abcdefghjk") + "\n"))
        assertEquals(fp, parsed.fingerprint)
        assertEquals("ABCDEFGHJK", parsed.code)
    }

    @Test
    fun `accepts host names and ipv6`() {
        assertNotNull(PairingLink.parse(link(host = "my-laptop.local")))
        assertNotNull(PairingLink.parse(link(host = "fe80::1")))
    }

    @Test
    fun `rejects anything that is not a pairing link`() {
        val bad = listOf(
            "",
            "https://pair?host=a&port=8765&fp=$fp&code=ABCDEFGHJK",
            "dumbledore://other?host=a&port=8765&fp=$fp&code=ABCDEFGHJK",
            "dumbledore://pair",
            link(port = "80"),
            link(port = "70000"),
            link(port = "abc"),
            link(fp = "AB".repeat(31)),
            link(fp = "ZZ".repeat(32)),
            link(code = "SHORT"),
            link(code = "ABCDEFGHJ!"),
            link(host = "bad host"),
            link(host = "evil.com/../x"),
            link(host = "a_b"),
            "not a uri at all %%%",
        )
        for (text in bad) assertNull(PairingLink.parse(text), "should reject: $text")
    }
}
