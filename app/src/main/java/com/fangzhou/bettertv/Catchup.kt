package com.fangzhou.bettertv

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

const val DAY_MS = 86_400_000L
val chinaTime: TimeZone get() = TimeZone.getTimeZone("Asia/Shanghai")

fun chinaDate(epoch: Long, pattern: String = "yyyyMMdd"): String =
    SimpleDateFormat(pattern, Locale.ROOT).apply { timeZone = chinaTime }.format(Date(epoch))

fun historyStart(now: Long, daysAgo: Int): Long {
    val offset = chinaTime.getOffset(now)
    return (now + offset) / DAY_MS * DAY_MS - offset - daysAgo * DAY_MS
}

data class Catchup(val mode: String, val source: String, val days: Int) {
    fun url(live: String, start: Long, end: Long, now: Long): String? {
        if (start < now - days * DAY_MS || end <= start || end > now) return null
        val prefix = when (mode) {
            "default" -> ""
            "append" -> live.substringBefore('#')
            else -> return null
        }
        val pattern = if (prefix.contains('?') && source.startsWith('?')) "&" + source.drop(1)
            else if (!prefix.contains('?') && source.startsWith('&') && prefix.isNotEmpty()) "?" + source.drop(1)
            else source
        var hasStart = false
        val rendered = token.replace(pattern) { match ->
            val key = match.groupValues[1]
            when (key) {
                "utc", "start" -> { hasStart = true; (start / 1000).toString() }
                "utcend", "end" -> (end / 1000).toString()
                "duration" -> ((end - start) / 1000).toString()
                "lutc", "now" -> (now / 1000).toString()
                else -> {
                    val isEnd = key.startsWith("(e)") || key.endsWith("end")
                    val fmt = when {
                        key.startsWith("(b)") || key.startsWith("(e)") -> key.drop(3)
                        else -> fields[key.removeSuffix("end")]
                    }
                    if (fmt == null || !safeDate.matches(fmt)) match.value else {
                        if (!isEnd) hasStart = true
                        chinaDate(if (isEnd) end else start,fmt)
                    }
                }
            }
        }
        val result = prefix + rendered
        return result.takeIf { hasStart && '{' !in it && '}' !in it && it != live && Playlist.https(it) }
    }

    companion object {
        private val token = Regex("""\x24?\{([^{}]+)}""")
        private val safeDate = Regex("[yMdHms:/_. -]{1,32}")
        private val fields = mapOf("Y" to "yyyy","m" to "MM","d" to "dd","H" to "HH","M" to "mm","S" to "ss")
        fun from(attrs: Map<String,String>, live: String): Catchup? {
            val src = attrs["catchup-source"]?.trim()?.replace("&amp;","&") ?: return null
            val mode = attrs["catchup"]?.lowercase() ?: if (src.startsWith("https://")) "default" else "append"
            val days = (attrs["catchup-days"] ?: "7").toIntOrNull()?.coerceAtMost(7) ?: return null
            if (days < 1 || src.length > 4096 || mode == "append" && !src.startsWith("?") && !src.startsWith("&")) return null
            val rule = Catchup(mode,src,days)
            return rule.takeIf { it.url(live,DAY_MS,DAY_MS+1000,DAY_MS+2000) != null }
        }
    }
}
