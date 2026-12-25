package com.fangzhou.bettertv

import java.net.URI

data class Channel(
    val name: String, val url: String, val group: String = "", val guideId: String = "",
    val backups: List<String> = emptyList(),
    val catchups: Map<String,Catchup> = emptyMap(),
    val logo: String = ""
) {
    val routes get() = listOf(url) + backups
    val category get() = group.ifBlank {
        when {
            name.startsWith("CCTV", true) || name.startsWith("央视") -> "央视"
            name.contains("卫视") -> "卫视"
            else -> "其他"
        }
    }
}

private val originalBuiltins = listOf(
    Channel("DW 国际新闻", "https://dwamdstream103.akamaized.net/hls/live/2015526/dwstream103/index.m3u8", "直播"),
    Channel("DW 频道 101", "https://dwamdstream101.akamaized.net/hls/live/2015524/dwstream101/index.m3u8", "直播"),
    Channel("DW 频道 102", "https://dwamdstream102.akamaized.net/hls/live/2015525/dwstream102/index.m3u8", "直播"),
    Channel("DASH 动态直播", "https://livesim2.dashif.org/livesim2/testpic_2s/Manifest.mpd", "测试"),
    Channel("Big Buck Bunny", "https://test-streams.mux.dev/x36xhzz/x36xhzz.m3u8", "影片"),
    Channel("Angel One", "https://storage.googleapis.com/shaka-demo-assets/angel-one/dash.mpd", "影片"),
    Channel("Apple Bip Bop", "https://devstreaming-cdn.apple.com/videos/streaming/examples/img_bipbop_adv_example_ts/master.m3u8", "测试"),
    Channel("色彩测试", "asset:///colors.mp4", "本地"),
    Channel("动态测试", "asset:///motion.mp4", "本地")
)

val builtins = domesticChannels + originalBuiltins

// v0.5.0 persisted only the index in the original nine-channel list.
fun builtinPosition(savedUrl: String?, legacyIndex: Int): Int {
    val url = savedUrl ?: originalBuiltins.getOrNull(legacyIndex)?.url
    return builtins.indexOfFirst { it.url == url }.coerceAtLeast(0)
}

class Routes(private val order: List<Int>) {
    constructor(size: Int, start: Int) : this(List(size) { (start.coerceIn(0,size-1) + it) % size })
    private var slot = 0
    val current get() = order[slot]
    private var failures = 0
    fun connected() { failures = 0 }
    fun retry(): Boolean {
        if (++failures >= order.size * 2) return false
        slot = (slot + 1) % order.size
        return true
    }
}

object Playlist {
    const val MAX_BYTES = 2 * 1024 * 1024
    private const val MAX_CHANNELS = 5000

    fun https(value: String): Boolean = runCatching {
        val uri = URI(value)
        uri.scheme == "https" && uri.host != null && uri.userInfo == null
    }.getOrDefault(false)

    fun parse(input: String, base: String? = null): List<Channel> {
        require(input.toByteArray().size <= MAX_BYTES) { "列表不能超过 2 MB" }
        val lines = input.removePrefix("\uFEFF").lineSequence().map { it.trim() }
        if (lines.any { it.startsWith("#EXT-X-") }) {
            require(base != null) { "这是 HLS 播放清单，请直接输入它的 HTTPS 地址" }
            return listOf(Channel("直播频道", base))
        }
        var title: String? = null
        var section = ""
        var group = ""
        var id = ""
        val meta = Regex("""([\w-]+)\s*=\s*"([^"]*)"""", RegexOption.IGNORE_CASE)
        fun attributes(line: String) = meta.findAll(line).associate {
            it.groupValues[1].lowercase() to it.groupValues[2]
        }
        var defaults = emptyMap<String,String>()
        var attrs = defaults
        val seen = HashSet<String>()
        val channels = linkedMapOf<String, Channel>()
        for (line in lines) {
            if (line.isBlank()) continue
            if (line.startsWith("#EXTM3U", true)) {
                defaults = attributes(line)
                continue
            }
            if (line.startsWith("#EXTINF:", true)) {
                var quoted = false
                val comma = line.indexOfFirst { c ->
                    if (c == '"') quoted = !quoted
                    c == ',' && !quoted
                }
                attrs = defaults + attributes(if (comma >= 0) line.take(comma) else line)
                group = attrs["group-title"].orEmpty().take(100)
                id = attrs["tvg-id"].orEmpty().take(100)
                title = if (comma >= 0) line.drop(comma + 1).trim() else ""
                continue
            }
            if (line.startsWith('#')) continue
            val relative = title != null
            val named = title == null && ',' in line && !line.substringBefore(',').contains("://")
            val path = if (named) line.substringAfter(',').trim() else line
            val name = title ?: if (named) line.substringBefore(',').trim() else ""
            title = null
            val rules = if (relative) attrs else defaults
            val category = if (relative) group else section
            val guide = if (relative) id else ""
            if (path == "#genre#") { section = name.take(100); continue }
            if (path.isEmpty()) continue
            val url = if (base != null && relative && !path.contains("://") && !line.startsWith("<")) {
                runCatching { URI(base).resolve(path).toString() }.getOrNull() ?: continue
            } else path
            val paths = if (named) url.split(Regex(""",\s*(?=https://)""")) else listOf(url)
            val urls = paths.map { it.trim() }.filter { https(it) && seen.add(it) }
            if (urls.isEmpty()) continue
            val label = name.take(100).ifBlank { "频道 ${channels.size + 1}" }
            val key = "$category\u0000$label\u0000$guide"
            val old = channels[key]
            val logo = rules["tvg-logo"]?.takeIf { it.length <= 2048 && https(it) }.orEmpty()
            val merged = old?.copy(backups = (old.backups + urls).take(15),logo = old.logo.ifBlank { logo })
                ?: Channel(label, urls.first(), category, guide, urls.drop(1).take(15),logo = logo)
            val added = urls.filter { it in merged.routes }.mapNotNull { address ->
                Catchup.from(rules,address)?.let { address to it }
            }
            channels[key] = if (added.isEmpty()) merged else merged.copy(catchups = merged.catchups + added)
            require(channels.size <= MAX_CHANNELS) { "频道数超过 5000，请拆分列表" }
        }
        require(channels.isNotEmpty()) { "未找到 HTTPS 频道，请检查列表格式和地址" }
        return channels.values.toList()
    }
}

fun nextIndex(index: Int, step: Int, count: Int): Int = (index + step + count) % count
