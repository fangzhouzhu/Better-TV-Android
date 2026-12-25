package com.fangzhou.bettertv

// Channel numbers are one-based across the source, including inside filtered groups.
class NumberEntry {
    var digits = ""
        private set

    fun append(digit: Int) {
        require(digit in 0..9)
        digits = (if (digits.length == 4) "" else digits) + digit
    }

    fun clear() { digits = "" }

    fun take(count: Int): Int? {
        val number = digits.toIntOrNull()
        clear()
        return number?.takeIf { it in 1..count }?.minus(1)
    }
}

class RecentChannels(saved: List<String>) {
    var urls = saved.distinct().take(10)
        private set

    fun record(url: String): Boolean {
        if (urls.firstOrNull() == url) return false
        urls = (listOf(url) + urls.filterNot { it == url }).take(10)
        return true
    }

    fun indices(channels: List<Channel>): List<Int> {
        val positions = channels.indices.associateBy { channels[it].url }
        return urls.mapNotNull { positions[it] }
    }

    fun previous(channels: List<Channel>, current: Int) = indices(channels).firstOrNull { it != current }
}

class ExitGesture {
    private var first: Long? = null
    fun cancel() { first = null }
    fun press(now: Long): Boolean {
        val exit = first?.let { now - it in 0..2000L } == true
        first = if (exit) null else now
        return exit
    }
}

fun scrollStep(repeats: Int) = when {
    repeats >= 16 -> 7
    repeats >= 6 -> 3
    else -> 1
}

fun startupIndex(channels: List<Channel>, pinned: String?, last: Int): Int {
    val pos = channels.indexOfFirst { it.url == pinned }
    return if (pos >= 0) pos else last.coerceIn(channels.indices)
}

data class NowNext(val current: Programme?, val next: Programme?) {
    fun fraction(now: Long): Float? {
        val p = current ?: return null
        if (p.end <= p.start) return null
        return ((now - p.start).toFloat() / (p.end - p.start)).coerceIn(0f,1f)
    }
}

fun Schedule.nowNext(channel: Channel, now: Long): NowNext {
    val items = upcoming(channel,now)
    return NowNext(items.firstOrNull { it.start <= now },items.firstOrNull { it.start > now })
}
