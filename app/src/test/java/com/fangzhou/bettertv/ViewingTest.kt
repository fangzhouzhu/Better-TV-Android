package com.fangzhou.bettertv

import org.junit.Assert.*
import org.junit.Test

class ViewingTest {
    private val channels = (1..12).map { Channel("频道$it","https://example.org/$it") }

    @Test fun keypadUsesGlobalNumbersAndAllowsLeadingZero() {
        val number = NumberEntry()
        "0009".forEach { number.append(it.digitToInt()) }
        assertEquals(8,number.take(12))
        assertEquals("",number.digits)
        "5000".forEach { number.append(it.digitToInt()) }
        assertEquals(4999,number.take(5000))
    }

    @Test fun keypadDoesNotSwitchOnInvalidOrCancelledEntry() {
        val number = NumberEntry()
        number.append(0)
        assertNull(number.take(12))
        number.append(1)
        number.append(3)
        assertNull(number.take(12))
        number.append(5)
        number.clear()
        assertNull(number.take(12))
    }

    @Test fun tenUniqueChannelsSurviveRestoringAndReordering() {
        val recent = RecentChannels(emptyList())
        channels.forEach { assertTrue(recent.record(it.url)) }
        assertFalse(recent.record(channels.last().url))
        val saved = RecentChannels(recent.urls)
        assertEquals((11 downTo 2).toList(),saved.indices(channels))
        assertEquals((0..9).toList(),saved.indices(channels.reversed()))
        assertTrue(saved.indices(channels.take(2)).isEmpty())
    }

    @Test fun lastChannelTogglesBetweenTheLastTwoSuccessfulPlays() {
        val recent = RecentChannels(emptyList())
        recent.record(channels[3].url)
        assertNull(recent.previous(channels,3))
        recent.record(channels[6].url)
        assertEquals(3,recent.previous(channels,6))
        recent.record(channels[3].url)
        assertEquals(6,recent.previous(channels,3))
        assertEquals(listOf(3,6),recent.indices(channels))
    }

    @Test fun startupUsesStableUrlWithLastChannelFallback() {
        assertEquals(4,startupIndex(channels,channels[4].url,2))
        assertEquals(7,startupIndex(channels.reversed(),channels[4].url,2))
        assertEquals(2,startupIndex(channels,"missing",2))
        assertEquals(0,startupIndex(channels,null,-1))
    }

    @Test fun backRequiresTwoConsecutivePressesWithinTwoSeconds() {
        val exit = ExitGesture()
        assertFalse(exit.press(0))
        assertFalse(exit.press(2001))
        exit.cancel()
        assertFalse(exit.press(2200))
        assertTrue(exit.press(4200))
        assertFalse(exit.press(4300))
    }

    @Test fun acceleratedScrollIsBounded() {
        assertEquals(1,scrollStep(0))
        assertEquals(3,scrollStep(8))
        assertEquals(7,scrollStep(200))
    }

    @Test fun cardHandlesScheduleBoundaryAndGaps() {
        val channel = channels.first()
        val first = Programme(1000,3000,"新闻","")
        val second = Programme(4000,5000,"体育","")
        val schedule = Schedule(mapOf(channel.name to listOf(first,second)))
        val info = schedule.nowNext(channel,2000)
        assertEquals(first,info.current)
        assertEquals(second,info.next)
        assertEquals(0.5f,info.fraction(2000)!!,0.001f)
        assertNull(schedule.nowNext(channel,3000).current)
        assertEquals(second,schedule.nowNext(channel,4000).current)
        assertNull(schedule.nowNext(channel,5000).fraction(5000))
    }

    @Test fun logoMustUseHttpsAndCanComeFromBackup() {
        val list = Playlist.parse("""
            #EXTM3U
            #EXTINF:-1 tvg-logo="http://example.org/no.png",频道
            https://example.org/main
            #EXTINF:-1 tvg-logo="https://example.org/icon.png",频道
            https://example.org/backup
            #EXTINF:-1 tvg-logo="file:///no.png",其他
            https://example.org/other
        """.trimIndent())
        assertEquals("https://example.org/icon.png",list.first().logo)
        assertEquals("",list.last().logo)
    }
}
