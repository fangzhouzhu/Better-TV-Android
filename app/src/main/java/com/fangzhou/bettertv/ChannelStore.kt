package com.fangzhou.bettertv

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.URL
import javax.net.ssl.HttpsURLConnection

class ChannelStore(private val context: Context) {
    val prefs = context.getSharedPreferences("tv", Context.MODE_PRIVATE)
    var position: Int
        get() = prefs.getInt("position", 0)
        set(value) { prefs.edit().putInt("position", value).apply() }

    fun load(): List<Channel> = runCatching {
        val rows = JSONArray(prefs.getString("channels", "[]")!!)
        List(rows.length()) { i ->
            val row = rows.getJSONArray(i)
            val backups = row.optJSONArray(4) ?: JSONArray()
            Channel(row.getString(0), row.getString(1), row.optString(2), row.optString(3),
                List(backups.length()) { backups.getString(it) })
        }
    }.getOrDefault(emptyList())

    fun save(list: List<Channel>) {
        val rows = JSONArray()
        list.forEach { rows.put(JSONArray().put(it.name).put(it.url).put(it.group).put(it.guideId).put(JSONArray(it.backups))) }
        prefs.edit().putString("channels", rows.toString()).putInt("position", 0).apply()
    }

    fun file(uri: Uri): List<Channel> {
        require(uri.scheme == "content") { "请选择本地列表文件" }
        return Playlist.parse(context.contentResolver.openInputStream(uri)!!.use { read(it) })
    }

    fun subscription(address: String) = fetch(address) { input, url -> Playlist.parse(read(input), url) }

    fun <T> fetch(address: String, consume: (InputStream, String) -> T): T {
        require(Playlist.https(address)) { "请输入完整的 HTTPS 订阅地址" }
        var url = URL(address)
        repeat(5) {
            val connection = url.openConnection() as HttpsURLConnection
            try {
                connection.connectTimeout = 8000
                connection.readTimeout = 10000
                connection.instanceFollowRedirects = false
                when (connection.responseCode) {
                    in 200..299 -> return connection.inputStream.use { consume(it, url.toString()) }
                    in listOf(301, 302, 303, 307, 308) -> {
                        url = URL(url, connection.getHeaderField("Location") ?: error("redirect"))
                        require(Playlist.https(url.toString())) { "订阅跳转到了非安全地址" }
                    }
                    else -> error("HTTP error")
                }
            } finally {
                connection.disconnect()
            }
        }
        error("redirect loop")
    }

    private fun read(input: InputStream): String {
        val bytes = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val size = input.read(buffer)
            if (size == -1) break
            require(bytes.size() + size <= Playlist.MAX_BYTES) { "列表不能超过 2 MB" }
            bytes.write(buffer, 0, size)
        }
        return bytes.toString("UTF-8")
    }
}
