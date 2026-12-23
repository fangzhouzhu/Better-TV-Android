package com.fangzhou.bettertv

import org.junit.Assert.*
import org.junit.Test

class ReplayTest {
    private val live = "https://example.org/live.m3u8?x=1"
    private val day = historyStart(1797890000000,0)
    private val now = day + DAY_MS
    private val vid = "0123456789abcdef0123456789abcdef"

    @Test fun mergedRoutesKeepSeparateRulesAndExpiry() {
        val c = Playlist.parse("""
            #EXTM3U catchup="append" catchup-days="1" catchup-source="?start={utc}&amp;len={duration}"
            #EXTINF:-1 tvg-id="ch",测试
            $live
            #EXTINF:-1 tvg-id="ch" catchup="default" catchup-source="https://example.org/{start},{end}.m3u8",测试
            https://example.org/alt
        """.trimIndent()).single()
        assertEquals("测试",c.name)
        val first = c.catchups.getValue(live)
        assertEquals("$live&start=${day/1000}&len=60",first.url(live,day,day+60000,now))
        assertNull(first.url(live,day-1,day+60000,now))
        assertNull(first.url(live,day,now+1,now))
        val alt = c.backups.single()
        assertEquals("https://example.org/${day/1000},${now/1000}.m3u8",c.catchups.getValue(alt).url(alt,day,now,now))
    }

    @Test fun beijingTimeAndUnsupportedFormats() {
        val rule = Catchup("append","?playseek=\${(b)yyyyMMddHHmmss}-\${(e)yyyyMMddHHmmss}",7)
        assertEquals("$live&playseek=20261222000000-20261222000100",rule.url(live,day,day+60000,now))
        assertEquals("20261216",chinaDate(historyStart(now,7)))
        for (src in listOf("http://example.org/{utc}","?v={unknown}","?v={duration}","?x=1")) {
            assertNull(Catchup.from(mapOf("catchup-source" to src),live))
        }
    }

    @Test fun onlyFinishedProgrammesWithMatchingRulesCanPlay() {
        val c = Channel("测试",live,guideId = "ch")
        val catalog = ReplayCatalog({ error("no network") },{ now })
        val schedule = Schedule(mapOf("ch" to listOf(Programme(day,now,"节目",""),
            Programme(now-10,now+20,"在播",""),Programme(now,now+100,"明天",""))))
        assertNull(catalog.entries(c,day,now,schedule).first().resolve)
        val withRule = c.copy(catchups = mapOf(live to Catchup("append","?t={utc}",2)))
        val rows = catalog.entries(withRule,day,now,schedule)
        assertEquals(2,rows.size)
        assertEquals("$live&t=${day/1000}",rows.first().resolve!!())
        assertNull(rows.last().resolve)
    }

    @Test fun centralChecksRightsOnSelection() {
        var protected = 0
        val catalog = ReplayCatalog({ url ->
            if ("epginfo" in url) {
                assertTrue("c=cctvchild&d=20261222" in url)
                """{"cctvchild":{"program":[{"t":"节目","st":${day/1000},"et":${now/1000},"vid":"$vid"},
                  {"t":"无视频","st":${day/1000},"et":${now/1000},"vid":""}]}}"""
            } else {
                assertTrue(url.endsWith("pid=$vid"))
                """{"ack":"yes","play":"1","public":"1","is_preview":0,"is_invalid_copyright":0,
                    "is_protected":$protected,"hls_url":"$live"}"""
            }
        })
        val rows = catalog.entries(domesticChannels.first { it.guideId == "CCTV14" },day,now,Schedule())
        assertNull(rows.last().resolve)
        val resolve = rows.first().resolve!!
        assertEquals(live,resolve())
        protected = 1
        assertThrows(IllegalArgumentException::class.java) { resolve() }
    }

    @Test fun localArchiveMustMatchDateAndHost() {
        val c = domesticChannels.first { it.name == "兰州新闻综合" }
        val list = "//www.lzr.com.cn/folder36/folder37/folder39/2026-12-22/123.html"
        var video = "https://vodplus.lzr.com.cn/video/2026/12/22/a.mp4"
        val catalog = ReplayCatalog({ if (it.endsWith("/")) list else video })
        assertTrue(catalog.entries(c,day-DAY_MS,now,Schedule()).isEmpty())
        val row = catalog.entries(c,day,now,Schedule()).single()
        assertEquals(video,row.resolve!!())
        video = video.replace("lzr.com.cn","example.org")
        assertThrows(IllegalArgumentException::class.java) { row.resolve.invoke() }
    }

    @Test fun hainanRequiresDatedBulletin() {
        val c = domesticChannels.first { it.name == "海南卫视" }
        val video = "https://newapp-media.hnntv.cn/dfsx/video/20261222/abc.mp4"
        val catalog = ReplayCatalog({ if ("get_articles" in it)
            """{"page":{"list":[{"miLtitle":"《海南新闻联播》2026年12月22日",
            "articleWebUrl":"https://www.hnntv.cn/hnxwlb/webdetail_123.html"}]}}""" else video })
        assertEquals(video,catalog.entries(c,day,now,Schedule()).single().resolve!!())
        assertTrue(catalog.entries(c,day-DAY_MS,now,Schedule()).isEmpty())
    }
}
