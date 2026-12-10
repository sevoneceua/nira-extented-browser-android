package com.prirai.android.nira.privacycheck

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CheckReportTest {

    private val rows = listOf(
        CheckRow("IP", "5.6.7.8 — Amsterdam", CheckStatus.INFO),
        CheckRow("WebRTC", "leaks", CheckStatus.BAD, "WebRTC shows another address"),
        CheckRow("Time zone", "Kiev / Berlin", CheckStatus.WARN),
        CheckRow("DNS servers", "1.1.1.1", CheckStatus.OK),
        CheckRow("Language", "en-US", CheckStatus.OK),
        CheckRow("GPU", "Adreno", CheckStatus.OK),
    )

    @Test
    fun `problems and warnings are named, not just counted`() {
        val lines = CheckReport.problemLines(rows)
        assertEquals(2, lines.size)
        assertEquals(CheckStatus.BAD, lines[0].first)
        assertEquals("WebRTC", lines[0].second)
        assertEquals("Time zone", lines[1].second)
    }

    @Test
    fun `the clean list is truncated with a remainder count`() {
        val more = rows + listOf(CheckRow("Screen", "1080p", CheckStatus.OK))
        assertEquals("DNS servers, Language, GPU +1", CheckReport.goodLine(more, limit = 3))
    }

    @Test
    fun `the clipboard report carries header, values and notes`() {
        val text = CheckReport.text("NiraEx 0.7 · profile Test", rows)
        assertTrue(text.startsWith("NiraEx 0.7 · profile Test"))
        assertTrue(text.contains("WebRTC: leaks (problem)"))
        assertTrue(text.contains("WebRTC shows another address"))
        assertTrue(text.contains("IP: 5.6.7.8 — Amsterdam (info)"))
        assertEquals(6, text.lines().count { it.contains(": ") })
    }
}
