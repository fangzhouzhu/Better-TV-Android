package com.fangzhou.bettertv

enum class Preference(val title: String) {
    SMART("智能推荐"), SMOOTH("流畅优先"), QUALITY("清晰度优先"), FIXED("固定线路")
}

enum class Picture(val title: String, val ratio: Float = 0f) {
    FIT("原始比例"), WIDE("16:9",16f/9), CLASSIC("4:3",4f/3), FILL("铺满屏幕"), ZOOM("等比例裁剪")
}

fun pictureBounds(width: Int, height: Int, picture: Picture): Pair<Int,Int> {
    val ratio = picture.ratio
    if (ratio <= 0 || width <= 0 || height <= 0) return width to height
    return if (width > height * ratio) (height * ratio).toInt() to height
        else width to (width / ratio).toInt()
}

data class LineHealth(
    val latency: Int = 0, val height: Int = 0, val kbps: Int = 0,
    val failures: Int = 0, val stalls: Int = 0, val lastGood: Long = 0, val lastBad: Long = 0,
    val lastMs: Int = 0, val attempts: Long = 0, val failedAttempts: Long = 0
) {
    val failurePercent get() = if (attempts == 0L) 0 else (failedAttempts * 100 / attempts).toInt()
    private fun blend(old: Int, value: Int) = when {
        value <= 0 -> old
        old == 0 -> value
        else -> (old * 2 + value) / 3
    }

    fun ready(ms: Int, pixels: Int, now: Long) = copy(
        latency = blend(latency,ms.coerceIn(1,60000)), height = pixels.coerceAtLeast(0),
        failures = (failures - 1).coerceAtLeast(0), lastGood = now,
        lastMs = ms.coerceAtLeast(1), attempts = attempts + 1
    )
    fun failed(now: Long, alreadyOpened: Boolean = false) = copy(
        failures = (failures + 1).coerceAtMost(8), lastBad = now,
        attempts = if (alreadyOpened) attempts else attempts + 1, failedAttempts = failedAttempts + 1
    )
    fun buffered() = copy(stalls = (stalls + 1).coerceAtMost(8))
    fun stable() = copy(stalls = (stalls - 1).coerceAtLeast(0))
    fun throughput(rate: Int) = copy(kbps = blend(kbps,rate.coerceIn(0,500000)))

    fun score(mode: Preference, now: Long): Int {
        val cooling = lastBad > lastGood && now - lastBad in 0 until 120000L
        val fresh = lastGood > 0 && now - lastGood in 0 until DAY_MS
        val penalty = if (now - lastBad > DAY_MS) 0 else failures * 1200 + failurePercent * 10
        val startup = if (latency == 0) 1500 else latency
        val resolution = height.coerceAtMost(2160)
        val quality = when (mode) {
            Preference.QUALITY -> resolution * 3
            Preference.SMOOTH -> 0
            else -> resolution / 2
        }
        return quality + kbps.coerceAtMost(20000) / 20 + (if (fresh) 450 else 0) -
            startup - stalls * (if (mode == Preference.SMOOTH) 1800 else 850) -
            penalty - (if (cooling) 100000 else 0)
    }
}

fun rankedLines(health: List<LineHealth>, mode: Preference, saved: Int, explicit: Int?, now: Long): List<Int> {
    val preferred = saved.takeIf { it in health.indices } ?: 0
    val manual = explicit?.takeIf { it in health.indices }
    if (mode == Preference.FIXED) return listOf(manual ?: preferred)
    return health.indices.sortedWith(compareByDescending<Int> { it == manual }
        .thenByDescending { health[it].score(mode,now) }.thenByDescending { it == preferred })
}

fun neighbors(index: Int, size: Int): List<Int> =
    if (size < 2) emptyList() else listOf(nextIndex(index,1,size),nextIndex(index,-1,size)).distinct()

enum class WarmLevel { OFF, PLAYLIST, SEGMENT }

fun warmLevel(enabled: Boolean, unmetered: Boolean, lowMemory: Boolean, bufferedMs: Long,
              bandwidthKbps: Long, bitrateKbps: Long): WarmLevel {
    if (!enabled || !unmetered || lowMemory || bufferedMs < 2000) return WarmLevel.OFF
    return if (bufferedMs >= 4000 && bandwidthKbps >= maxOf(8000L,bitrateKbps * 2))
        WarmLevel.SEGMENT else WarmLevel.PLAYLIST
}

// Media3 can deliver READY and rendered-first-frame in either order.
class StartGate {
    var rendered = false
        private set
    var ready = false
        private set
    var opened = false
        private set
    fun frame(): Boolean { rendered = true; return open() }
    fun prepared(): Boolean { ready = true; return open() }
    fun buffering() { ready = false }
    private fun open(): Boolean {
        if (!ready || !rendered || opened) return false
        opened = true
        return true
    }
}
