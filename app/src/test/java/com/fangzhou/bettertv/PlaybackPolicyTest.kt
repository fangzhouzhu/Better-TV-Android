package com.fangzhou.bettertv

import org.junit.Assert.*
import org.junit.Test

class PlaybackPolicyTest {
    private val now = 1700000000000L
    private val quick = LineHealth(latency = 400,height = 720,lastGood = now)
    private val sharp = LineHealth(latency = 1300,height = 2160,lastGood = now)

    @Test fun readinessAloneNeverReplacesTheOldPicture() {
        val gate = StartGate()
        assertFalse(gate.prepared())
        assertFalse(gate.opened)
        assertTrue(gate.frame())
        assertTrue(gate.opened)
        assertFalse(gate.frame())
        assertFalse(gate.prepared())
    }

    @Test fun frameBeforeReadyAndRebufferOnlyOpenOnce() {
        val gate = StartGate()
        assertFalse(gate.frame())
        assertTrue(gate.prepared())
        gate.buffering()
        assertFalse(gate.ready)
        assertTrue(gate.opened)
        assertFalse(gate.prepared())
    }

    @Test fun interruptionBeforeFirstFrameRequiresFreshReady() {
        val gate = StartGate()
        assertFalse(gate.prepared())
        gate.buffering()
        assertFalse(gate.frame())
        assertTrue(gate.prepared())
        assertFalse(StartGate().opened)
    }

    @Test fun neighborsWrapAndExcludeDuplicates() {
        assertTrue(neighbors(0,1).isEmpty())
        assertEquals(listOf(1),neighbors(0,2))
        assertEquals(listOf(1,8),neighbors(0,9))
        assertEquals(listOf(0,7),neighbors(8,9))
    }

    @Test fun preloadingRespectsUserNetworkMemoryAndForegroundBuffer() {
        assertEquals(WarmLevel.OFF,warmLevel(false,true,false,9000,50000,2000))
        assertEquals(WarmLevel.OFF,warmLevel(true,false,false,9000,50000,2000))
        assertEquals(WarmLevel.OFF,warmLevel(true,true,true,9000,50000,2000))
        assertEquals(WarmLevel.OFF,warmLevel(true,true,false,1999,50000,2000))
        assertEquals(WarmLevel.PLAYLIST,warmLevel(true,true,false,2500,50000,2000))
        assertEquals(WarmLevel.PLAYLIST,warmLevel(true,true,false,7000,9000,6000))
        assertEquals(WarmLevel.SEGMENT,warmLevel(true,true,false,7000,15000,6000))
    }

    @Test fun rankingBalancesStartupResolutionAndStalls() {
        val metrics = listOf(quick,sharp)
        assertEquals(0,rankedLines(metrics,Preference.SMART,1,null,now).first())
        assertEquals(0,rankedLines(metrics,Preference.SMOOTH,1,null,now).first())
        assertEquals(1,rankedLines(metrics,Preference.QUALITY,0,null,now).first())
        assertEquals(1,rankedLines(listOf(quick.buffered(),sharp),Preference.SMOOTH,0,null,now).first())
    }

    @Test fun recentFailureDemotesEvenTheSharpestRouteButManualChoiceWins() {
        val metrics = listOf(quick,sharp.failed(now+1))
        assertEquals(listOf(0,1),rankedLines(metrics,Preference.QUALITY,1,null,now+5))
        assertEquals(listOf(1,0),rankedLines(metrics,Preference.SMART,0,1,now+5))
        assertEquals(1,rankedLines(metrics,Preference.QUALITY,0,null,now+DAY_MS*2).first())
    }

    @Test fun tieUsesSavedRouteAndStaleIndexFallsBack() {
        val unknown = List(3) { LineHealth() }
        assertEquals(listOf(2,0,1),rankedLines(unknown,Preference.SMART,2,null,now))
        assertEquals(listOf(0,1,2),rankedLines(unknown,Preference.SMART,9,null,now))
    }

    @Test fun fixedModeNeverFallsThroughToAnotherChannelUrl() {
        val order = rankedLines(listOf(quick,sharp),Preference.FIXED,1,null,now)
        val routes = Routes(order)
        assertEquals(1,routes.current)
        assertTrue(routes.retry())
        assertEquals(1,routes.current)
        assertFalse(routes.retry())
        assertEquals(listOf(0),rankedLines(listOf(quick,sharp),Preference.FIXED,1,0,now))
    }

    @Test fun fallbackFollowsRankedOrderAndStopsAfterTwoRounds() {
        val routes = Routes(listOf(2,0,1))
        val visited = mutableListOf(routes.current)
        while (routes.retry()) visited.add(routes.current)
        assertEquals(listOf(2,0,1,2,0,1),visited)
        routes.connected()
        assertTrue(routes.retry())
        assertEquals(2,routes.current)
    }

    @Test fun healthUsesSmoothedSamplesAndRecoversAfterSuccess() {
        val sample = quick.failed(now+1).buffered().throughput(6000).throughput(9000)
        assertEquals(7000,sample.kbps)
        val recovered = sample.ready(1000,1080,now+200).stable()
        assertEquals(600,recovered.latency)
        assertEquals(1080,recovered.height)
        assertEquals(0,recovered.stalls)
        assertEquals(0,recovered.failures)
        assertTrue(recovered.score(Preference.SMART,now+201) > sample.score(Preference.SMART,now+201))
    }

    @Test fun lateErrorCountsAgainstOneAttemptNotTwo() {
        val bad = LineHealth().ready(850,720,now).failed(now + 100,true)
        assertEquals(1L,bad.attempts)
        assertEquals(100,bad.failurePercent)
        val recovered = bad.ready(400,720,now+200)
        assertEquals(400,recovered.lastMs)
        assertEquals(700,recovered.latency)
        assertEquals(50,recovered.failurePercent)
        assertEquals(66,recovered.failed(now+300).failurePercent)
    }

    @Test fun ratiosAreCenteredWithinTheViewport() {
        assertEquals(1440 to 1080,pictureBounds(1920,1080,Picture.CLASSIC))
        assertEquals(1920 to 1080,pictureBounds(2400,1080,Picture.WIDE))
        assertEquals(1280 to 720,pictureBounds(1280,960,Picture.WIDE))
        for (mode in listOf(Picture.ZOOM,Picture.FILL,Picture.FIT))
            assertEquals(2400 to 1080,pictureBounds(2400,1080,mode))
    }
}
