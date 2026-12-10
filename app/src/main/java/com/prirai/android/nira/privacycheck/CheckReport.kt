package com.prirai.android.nira.privacycheck

/**
 * Plain-text rendering of a finished check: the readable diagnosis on screen and the same text on
 * the clipboard, so a report can be sent without retyping it. Pure Kotlin on purpose - [header] is
 * supplied by the caller, which keeps this testable off-device.
 */
internal object CheckReport {

    fun statusWord(status: CheckStatus): String = when (status) {
        CheckStatus.OK -> "ok"
        CheckStatus.WARN -> "warning"
        CheckStatus.BAD -> "problem"
        CheckStatus.INFO -> "info"
    }

    /** One line per row: "title: value (status)" plus the note on the next line, if any. */
    fun text(header: String, rows: List<CheckRow>): String = buildString {
        if (header.isNotBlank()) {
            appendLine(header)
            appendLine()
        }
        rows.forEach { row ->
            append("${row.title}: ${row.value} (").append(statusWord(row.status)).append(")")
            if (row.note.isNotBlank()) append("\n  ").append(row.note)
            appendLine()
        }
    }

    /** Titles grouped by severity, for the collapsed summary: "problem: X, Y". */
    fun problemLines(rows: List<CheckRow>): List<Pair<CheckStatus, String>> {
        val out = ArrayList<Pair<CheckStatus, String>>(2)
        for (status in listOf(CheckStatus.BAD, CheckStatus.WARN)) {
            val titles = rows.filter { it.status == status }.map { it.title }
            if (titles.isNotEmpty()) out.add(status to titles.joinToString(", "))
        }
        return out
    }

    fun goodLine(rows: List<CheckRow>, limit: Int = 3): String {
        val titles = rows.filter { it.status == CheckStatus.OK }.map { it.title }
        if (titles.isEmpty()) return ""
        val shown = titles.take(limit).joinToString(", ")
        return if (titles.size > limit) "$shown +${titles.size - limit}" else shown
    }
}
