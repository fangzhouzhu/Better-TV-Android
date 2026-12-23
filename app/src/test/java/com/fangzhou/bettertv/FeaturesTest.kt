package com.fangzhou.bettertv

import org.junit.Assert.*
import org.junit.Test
import java.net.HttpURLConnection
import java.net.URL
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPOutputStream

class FeaturesTest {
    @Test fun m3uRoutesAndGroups() {
        val channel = Playlist.parse("""
            #EXTM3U
            #EXTINF:-1 tvg-id="nine" group-title="央视",CCTV-9 纪录
            https://example.org/1.m3u8
            #EXTINF:-1 tvg-id="nine" group-title="央视",CCTV-9 纪录
            https://example.org/2.m3u8
        """.trimIndent()).single()
        assertEquals("nine",channel.guideId)
        assertEquals("央视",channel.category)
        assertEquals(2,channel.routes.size)
    }

    @Test fun genreAndBackup() {
        val c = Playlist.parse("本地,#genre#\n综合,https://a.org/1,https://a.org/2\n综合,https://a.org/3").single()
        assertEquals("本地", c.group)
        assertEquals(listOf("https://a.org/2","https://a.org/3"),c.backups)
    }

    @Test fun retriesAreBounded() {
        val r = Routes(2,1)
        assertTrue(r.retry())
        assertEquals(0,r.current)
        assertTrue(r.retry())
        assertTrue(r.retry())
        assertFalse(r.retry())
        r.connected()
        assertTrue(r.retry())
        val single = Routes(1,5)
        assertTrue(single.retry())
        assertFalse(single.retry())
    }

    private val xml = """<tv><channel id="one"><display-name>新闻</display-name></channel>
      <programme channel="one" start="20250101090000 +0800" stop="20250101100000 +0800"><title>下一档</title></programme>
      <programme channel="one" start="20250101080000 +0800" stop="20250101090000 +0800"><title>当前</title><sub-title>第 3 集</sub-title></programme></tv>"""

    @Test fun scheduleByNameAndId() {
        val s = Schedule.parse(xml.byteInputStream())
        val entries = s.upcoming(Channel("新闻",""),1735689600000)
        assertEquals(listOf("当前","下一档"), entries.map { it.title })
        assertEquals(1735689600000L,entries.first().start)
        assertEquals("第 3 集",entries.first().subtitle)
        assertEquals("下一档",s.upcoming(Channel("test","","","one"),1735693200000).single().title)
    }

    @Test fun gzipSchedule() {
        val bytes = ByteArrayOutputStream()
        GZIPOutputStream(bytes).use { it.write(xml.toByteArray()) }
        assertEquals(2,Schedule.parse(bytes.toByteArray().inputStream()).upcoming(Channel("新闻",""),0).size)
    }

    @Test fun rejectsDtd() {
        assertThrows(IllegalArgumentException::class.java) { Schedule.parse(("<!DOCTYPE tv>"+xml).byteInputStream()) }
    }

    @Test fun remoteRequiresPairingAndPreservesUtf8() {
        val received = mutableListOf<String>()
        val server = Remote("127.0.0.1","page") { cmd,body -> received.add(cmd+body) }
        server.start(3000,true)
        try {
            fun post(key:String):Int {
                val c = URL("http://127.0.0.1:${server.listeningPort}/import").openConnection() as HttpURLConnection
                c.readTimeout = 4000
                c.doOutput = true
                c.setRequestProperty("X-TV-Key",key)
                c.outputStream.use { it.write("体育,https://example.org/x".toByteArray()) }
                return c.responseCode.also { c.disconnect() }
            }
            assertEquals(403,post("invalid"))
            assertEquals(200,post(server.token))
            assertEquals(listOf("/import体育,https://example.org/x"), received)
        } finally { server.stop() }
    }
}
