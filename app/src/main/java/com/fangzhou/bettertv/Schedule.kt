package com.fangzhou.bettertv

import java.io.InputStream
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.zip.GZIPInputStream
import javax.xml.parsers.SAXParserFactory
import org.xml.sax.Attributes
import org.xml.sax.helpers.DefaultHandler

data class Programme(val start: Long, val end: Long, val title: String, val subtitle: String)

class Schedule(
    private val shows: Map<String,List<Programme>> = emptyMap(),
    private val aliases: Map<String,String> = emptyMap()
) {
    fun upcoming(channel: Channel, now: Long) = entries(channel).filter { it.end > now }

    fun day(channel: Channel, midnight: Long) = entries(channel).filter {
        it.start >= midnight && it.start < midnight + DAY_MS
    }

    private fun entries(channel: Channel): List<Programme> {
        val id = channel.guideId
        val entries = shows[id] ?: shows[channel.name] ?: shows[aliases[id]] ?: shows[aliases[channel.name]]
        return entries.orEmpty()
    }

    companion object {
        const val LIMIT = 16 * 1024 * 1024

        fun parse(source: InputStream): Schedule {
            val stream = source.buffered()
            stream.mark(2)
            val gzip = stream.read() == 31 && stream.read() == 139
            stream.reset()
            val decoded = if (gzip) GZIPInputStream(stream) else stream
            val text = decoded.reader(Charsets.UTF_8).use { reader ->
                val out = StringBuilder()
                val buf = CharArray(8192)
                while (true) {
                    val n = reader.read(buf)
                    if (n < 0) break
                    require(out.length + n <= LIMIT) { "节目单过大" }
                    out.append(buf, 0, n)
                }
                out.toString().removePrefix("\uFEFF")
            }
            require(!text.contains("<!DOCTYPE", true) && !text.contains("<!ENTITY", true)) { "不接受 XML 外部声明" }
            val aliases = mutableMapOf<String,String>()
            val shows = mutableMapOf<String,MutableList<Programme>>()
            val format = SimpleDateFormat("yyyyMMddHHmmss Z", Locale.ROOT).apply {
                isLenient = false
                timeZone = TimeZone.getTimeZone("UTC")
            }
            fun epoch(s: String?): Long {
                if (s == null) return 0
                val digits = s.takeWhile { it.isDigit() }
                val zone = s.drop(digits.length).trim().ifEmpty { "+0000" }
                return runCatching { format.parse(digits.padEnd(14, '0') + " " + zone)!!.time }.getOrDefault(0)
            }
            val handler = object : DefaultHandler() {
                var id = ""
                var start = 0L
                var stop = 0L
                var title = ""
                var sub = ""
                val value = StringBuilder()
                override fun startElement(uri: String, local: String, tag: String, attrs: Attributes) {
                    value.clear()
                    if (tag == "channel") id = attrs.getValue("id").orEmpty()
                    if (tag == "programme") {
                        id = attrs.getValue("channel").orEmpty()
                        start = epoch(attrs.getValue("start"))
                        stop = epoch(attrs.getValue("stop"))
                        title = ""
                        sub = ""
                    }
                }
                override fun characters(ch: CharArray, i: Int, len: Int) {
                    if (value.length < 512) value.append(ch, i, minOf(len,512-value.length))
                }
                override fun endElement(uri: String, local: String, tag: String) {
                    when (tag) {
                        "display-name" -> aliases[value.toString().trim()] = id
                        "title" -> title = value.toString().trim()
                        "sub-title" -> sub = value.toString().trim()
                        "programme" -> if (id.isNotBlank() && start > 0 && stop > start && title.isNotEmpty()) {
                            shows.getOrPut(id) { mutableListOf() }.add(Programme(start, stop, title, sub))
                        }
                    }
                }
            }
            val parser = SAXParserFactory.newInstance().newSAXParser()
            parser.parse(org.xml.sax.InputSource(text.reader()), handler)
            require(shows.isNotEmpty()) { "未找到有效节目" }
            shows.values.forEach { it.sortBy(Programme::start) }
            return Schedule(shows, aliases)
        }
    }
}
