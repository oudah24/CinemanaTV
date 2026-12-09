package com.cinematv.app.player

/** One line of a subtitle file: shown from [start] to [end] (ms). */
class TimedText(val start: Long, val end: Long, val text: String)

/**
 * Subtitle lines read straight from a .srt or .vtt file (what Cinemana's subtitles are), so their
 * timing can be moved while watching: the app then shows them itself, earlier or later.
 */
object SubtitleLines {
    private val stamp = Regex("""(?:(\d+):)?(\d{1,2}):(\d{1,2})[,.](\d{1,3})""")
    /** <i>, <font …>, {\an8}… (the player shows plain text too) */
    private val tags = Regex("""<[^>]*>|\{\\[^}]*\}""")

    /** The file's lines in order; null when it isn't a file of that kind (nothing to move). */
    fun parse(text: String): List<TimedText>? {
        val out = ArrayList<TimedText>()
        val lines = text.replace("\r\n", "\n").replace('\r', '\n').split('\n')
        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            if ("-->" !in line) { i++; continue }
            val start = ms(line.substringBefore("-->"))
            val end = ms(line.substringAfter("-->"))
            val body = StringBuilder()
            i++
            while (i < lines.size && lines[i].isNotBlank()) {
                val part = lines[i].replace(tags, "").trim()
                if (part.isNotEmpty()) { if (body.isNotEmpty()) body.append('\n'); body.append(part) }
                i++
            }
            if (start != null && end != null && end > start && body.isNotEmpty()) out += TimedText(start, end, body.toString())
        }
        return out.takeIf { it.isNotEmpty() }?.sortedBy { it.start }
    }

    /** The text shown at [at] ms (lines that overlap are shown together, the earlier first). */
    fun at(lines: List<TimedText>, at: Long): String {
        var lo = 0
        var hi = lines.size - 1
        var last = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (lines[mid].start <= at) { last = mid; lo = mid + 1 } else hi = mid - 1
        }
        if (last < 0) return ""
        val shown = ArrayList<String>(2)
        var i = last
        while (i >= 0 && last - i < 8) {
            if (lines[i].end > at) shown.add(0, lines[i].text)
            i--
        }
        return shown.joinToString("\n")
    }

    private fun ms(t: String): Long? {
        val m = stamp.find(t) ?: return null
        val (h, mi, s, f) = m.destructured
        return ((h.ifEmpty { "0" }.toLong() * 60 + mi.toLong()) * 60 + s.toLong()) * 1000 + f.padEnd(3, '0').take(3).toLong()
    }
}
