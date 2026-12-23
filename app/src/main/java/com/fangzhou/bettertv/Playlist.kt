package com.fangzhou.bettertv

import java.net.URI

data class Channel(val name: String, val url: String)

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
        val channels = linkedMapOf<String, Channel>()
        for (line in lines) {
            if (line.isBlank()) continue
            if (line.startsWith("#EXTINF:", true)) {
                title = line.substringAfter(',', "").trim()
                continue
            }
            if (line.startsWith('#')) continue
            val relative = title != null
            val named = title == null && ',' in line && !line.substringBefore(',').contains("://")
            val path = if (named) line.substringAfter(',').trim() else line
            val name = title ?: if (named) line.substringBefore(',').trim() else ""
            title = null
            if (path.isEmpty() || path == "#genre#") continue
            val url = if (base != null && relative && !path.contains("://") && !line.startsWith("<")) {
                runCatching { URI(base).resolve(path).toString() }.getOrNull() ?: continue
            } else path
            if (!https(url)) continue
            channels[url] = Channel(name.take(100).ifBlank { "频道 ${channels.size + 1}" }, url)
            require(channels.size <= MAX_CHANNELS) { "频道数超过 5000，请拆分列表" }
        }
        require(channels.isNotEmpty()) { "未找到 HTTPS 频道，请检查列表格式和地址" }
        return channels.values.toList()
    }
}

fun nextIndex(index: Int, step: Int, count: Int): Int = (index + step + count) % count
