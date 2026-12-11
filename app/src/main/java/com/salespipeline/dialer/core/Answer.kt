package com.salespipeline.dialer.core

/** One line of an Ask AI answer. */
data class AnswerLine(val kind: Kind, val text: String, val leadId: Long? = null) {
    enum class Kind { TITLE, ROW, DETAIL, TEXT }
}

/** Splits the text of the CRM's assistant into titles, rows and details. The layout is asked for on the server; other habits of models are understood too. */
object Answer {
    private val TITLE = Regex("""^\s*(?:#{1,4}\s+(.+)|\*\*([^*]+)\*\*:?)$""")
    private val ROW = Regex("""^\s*(?:[•●▪*–-]|\d{1,2}[.)])\s+(.+)$""")
    private val RULE = Regex("""^[\s|:-]*-{3,}[\s|:-]*$""")
    private val LEAD = Regex("""^#(\d{1,9})\s+""")

    fun lines(text: String): List<AnswerLine> {
        val out = ArrayList<AnswerLine>()
        var inRow = false
        for (raw in text.replace("\r", "").split('\n')) {
            val line = raw.trimEnd()
            if (line.isBlank() || RULE.matches(line)) { inRow = false; continue }
            val title = TITLE.find(line)
            if (title != null) { out += AnswerLine(AnswerLine.Kind.TITLE, plain(title.groupValues[1].ifEmpty { title.groupValues[2] }).removeSuffix(":")); inRow = false; continue }
            if (inRow && raw.startsWith("  ")) { out += AnswerLine(AnswerLine.Kind.DETAIL, plain(line.trim().trimStart('•', '-', '*', ' '))); continue }
            val row = ROW.find(line)?.groupValues?.get(1)
            if (row != null) {
                val lead = LEAD.find(row)
                out += AnswerLine(AnswerLine.Kind.ROW, plain(if (lead != null) row.substring(lead.range.last + 1) else row), lead?.groupValues?.get(1)?.toLongOrNull())
                inRow = true
            } else { out += AnswerLine(AnswerLine.Kind.TEXT, plain(line.trim())); inRow = false }
        }
        return out
    }

    private fun plain(s: String) = s.replace("**", "").trim()
}
