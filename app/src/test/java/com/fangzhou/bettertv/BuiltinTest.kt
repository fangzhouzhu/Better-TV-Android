package com.fangzhou.bettertv

import org.junit.Assert.*
import org.junit.Test

class BuiltinTest {
    @Test fun domesticChannelsAreGroupedAndHaveStableAddresses() {
        assertEquals(listOf("央视","卫视","地方"), domesticChannels.map { it.category }.distinct())
        val urls = domesticChannels.flatMap { it.routes }
        assertEquals(urls.size,urls.distinct().size)
        assertTrue(urls.all { Playlist.https(it) && it.endsWith(".m3u8") && '?' !in it })
        assertTrue(domesticChannels.all { it.guideId.isNotBlank() })
        assertEquals(domesticChannels.size,domesticChannels.map { it.name }.distinct().size)
    }

    @Test fun oldSelectionSurvivesNewChannelOrder() {
        assertEquals("DW 国际新闻",builtins[builtinPosition(null,0)].name)
        assertEquals("动态测试",builtins[builtinPosition(null,8)].name)
        assertEquals(0,builtinPosition("https://example.org/removed",3))
        builtins.forEachIndexed { i, channel -> assertEquals(i,builtinPosition(channel.url,0)) }
    }

    @Test fun guideMatchesCctvWithoutDisplaySuffix() {
        val xml = """<tv><programme channel="CCTV1" start="20260101080000 +0800" stop="20260101090000 +0800"><title>节目</title></programme></tv>"""
        val epg = Schedule.parse(xml.byteInputStream())
        assertEquals("节目",epg.upcoming(builtins.first(),0).single().title)
    }
}
