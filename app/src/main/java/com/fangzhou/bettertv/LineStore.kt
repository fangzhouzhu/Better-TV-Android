package com.fangzhou.bettertv

import android.content.SharedPreferences
import org.json.JSONArray

class LineStore(private val prefs: SharedPreferences) {
    var preference: Preference
        get() = Preference.values().getOrNull(prefs.getInt("policy",0)) ?: Preference.SMART
        set(value) { prefs.edit().putInt("policy",value.ordinal).apply() }

    fun read(url: String): LineHealth {
        val raw = prefs.getString("health:$url",null) ?: return LineHealth()
        val row = runCatching { JSONArray(raw) }.getOrNull() ?: return LineHealth()
        return LineHealth(row.optInt(0),row.optInt(1),row.optInt(2),row.optInt(3),
            row.optInt(4),row.optLong(5),row.optLong(6),row.optInt(7),row.optLong(8),row.optLong(9))
    }

    fun save(url: String, health: LineHealth) {
        val row = JSONArray().put(health.latency).put(health.height).put(health.kbps)
            .put(health.failures).put(health.stalls).put(health.lastGood).put(health.lastBad)
            .put(health.lastMs).put(health.attempts).put(health.failedAttempts)
        prefs.edit().putString("health:$url",row.toString()).apply()
    }

    fun order(channel: Channel, manual: Int? = null): List<Int> {
        if (channel.backups.isEmpty()) return listOf(0)
        val saved = prefs.getInt("line:" + channel.url,0)
        return rankedLines(channel.routes.map(::read),preference,saved,manual,System.currentTimeMillis())
    }
}
