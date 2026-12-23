package com.fangzhou.bettertv

import org.junit.Assert.*
import org.junit.Test

class PlaylistTest {
    @Test fun m3uMetadataAndBom() {
        val list = Playlist.parse("\uFEFF#EXTM3U\r\n#EXTINF:-1 group-title=\"体育\",球赛\n# comment\nhttps://example.org/1.m3u8")
        assertEquals(listOf(Channel("球赛", "https://example.org/1.m3u8","体育")), list)
    }

    @Test fun textFiltersInvalidEntriesAndKeepsOrder() {
        val list = Playlist.parse("新闻,#genre#\n甲,https://example.org/a\n乙,http://example.org/b\n丙,https://example.org/c")
        assertEquals(listOf("甲", "丙"), list.map { it.name })
    }

    @Test fun resolvesSubscriptionRelativeStreams() {
        val channel = Playlist.parse("#EXTM3U\n#EXTINF:-1,本地\n../a.m3u8", "https://example.org/tv/sub.m3u").single()
        assertEquals("https://example.org/a.m3u8", channel.url)
    }

    @Test fun directStreamKeepsQuery() {
        val url = "https://example.org/live.m3u8?a=1,2&b=4"
        assertEquals(url, Playlist.parse(url).single().url)
    }

    @Test fun hlsDoesNotBecomeSegmentList() {
        val url = "https://example.org/index.m3u8"
        val text = "#EXTM3U\n#EXT-X-TARGETDURATION:4\n#EXTINF:4,\na.ts"
        assertEquals(url, Playlist.parse(text, url).single().url)
        assertThrows(IllegalArgumentException::class.java) { Playlist.parse(text) }
    }

    @Test fun rejectsUnsafeOrEmptySources() {
        for (text in listOf("", "file:///data/a", "https://a:b@host.net/x", "http://host.net", "<html>")) {
            assertThrows(IllegalArgumentException::class.java) { Playlist.parse(text) }
        }
    }

    @Test fun rejectsOversizePlaylist() {
        assertThrows(IllegalArgumentException::class.java) { Playlist.parse("a".repeat(Playlist.MAX_BYTES + 1)) }
    }

    @Test fun handlesDuplicates() {
        assertEquals(1, Playlist.parse("https://example.org/a\nhttps://example.org/a").size)
    }

    @Test fun switchesAtBothEnds() {
        assertEquals(0, nextIndex(2, 1, 3))
        assertEquals(2, nextIndex(0, -1, 3))
        assertEquals(0, nextIndex(0, -1, 1))
    }
}
