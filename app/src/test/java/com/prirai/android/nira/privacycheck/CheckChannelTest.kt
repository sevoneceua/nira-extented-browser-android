package com.prirai.android.nira.privacycheck

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Base64

/**
 * The title protocol of the privacy check. Everything here runs on the JVM on purpose: the check
 * itself needs a browser engine, this part only needs a string, and it is the part that breaks
 * silently when a title is truncated.
 */
class CheckChannelTest {

    private fun result(json: String) =
        CheckChannel.RESULT_PREFIX + Base64.getMimeEncoder().encodeToString(json.toByteArray(Charsets.UTF_8))

    @Test
    fun `prefixes decide the kind`() {
        assertEquals(CheckChannel.Kind.RESULT, CheckChannel.kind(result("""{"a":1}""")))
        assertEquals(CheckChannel.Kind.PROGRESS, CheckChannel.kind("${CheckChannel.PROGRESS_PREFIX}sections=3"))
        assertEquals(CheckChannel.Kind.NONE, CheckChannel.kind("BrowserScan"))
        assertEquals(CheckChannel.Kind.NONE, CheckChannel.kind(""))
    }

    @Test
    fun `a whole payload round-trips`() {
        val json = """{"summary":{"ip":"1.2.3.4","authenticity":"93%"},"sections":{"Software":{}}}"""
        val read = CheckChannel.resultJson(result(json))
        assertEquals(json, read)
    }

    @Test
    fun `non-json payload is rejected instead of thrown`() {
        assertNull(CheckChannel.resultJson(result("not json at all")))
        assertNull(CheckChannel.resultJson(result("")))
        assertNull(CheckChannel.resultJson("${CheckChannel.RESULT_PREFIX}!!!not base64!!!"))
        assertNull(CheckChannel.resultJson("some page title"))
    }

    @Test
    fun `a title truncated in the middle does not parse`() {
        val json = """{"summary":{"ip":"1.2.3.4"},"sections":{"Hardware":{"Unmasked Renderer":"Adreno 750"}}}"""
        val full = result(json)
        assertNull(CheckChannel.resultJson(full.substring(0, full.length / 2)))
    }

    @Test
    fun `progress is shortened to one line`() {
        val long = CheckChannel.PROGRESS_PREFIX + "x".repeat(300)
        assertEquals(110, CheckChannel.progressOf(long).length)
        assertEquals("-", CheckChannel.progressOf("BrowserScan"))
    }
}
