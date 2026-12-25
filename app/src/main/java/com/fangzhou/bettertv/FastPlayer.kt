package com.fangzhou.bettertv

import android.app.ActivityManager
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.media3.common.MediaItem
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.preload.DefaultPreloadManager
import androidx.media3.exoplayer.source.preload.DefaultPreloadManager.Status

/** One decoder. The preload manager owns only manifests and compressed samples. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class FastPlayer(context: Context) {
    private val network = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    private val memory = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
    private val handler = Handler(Looper.getMainLooper())
    private val expire = Runnable { discardNeighbors() }
    private var sequence = 0L
    private var active: MediaItem? = null
    private val waiting = mutableMapOf<String,MediaItem>()
    private var expires = 0L
    val hasNeighbors get() = waiting.isNotEmpty() && SystemClock.elapsedRealtime() < expires
    @Volatile private var target = Status(Status.STAGE_SOURCE_PREPARED)
    private val builder = DefaultPreloadManager.Builder(context) { target }
        .setRenderersFactory(DefaultRenderersFactory(context).setEnableDecoderFallback(true))
        .setMediaSourceFactory(DefaultMediaSourceFactory(DefaultDataSource.Factory(context,
            DefaultHttpDataSource.Factory().setConnectTimeoutMs(5000).setReadTimeoutMs(7000))))
        .setLoadControl(DefaultLoadControl.Builder()
            .setBufferDurationsMs(8000,24000,600,1800).build())
    private val manager = builder.build()
    val engine = builder.buildExoPlayer()

    fun budget(bandwidth: Long): WarmLevel {
        if (memory.isLowRamDevice) return WarmLevel.OFF
        val caps = network.getNetworkCapabilities(network.activeNetwork) ?: return WarmLevel.OFF
        val allowed = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) &&
            (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET))
        val info = ActivityManager.MemoryInfo().also(memory::getMemoryInfo)
        return warmLevel(true,allowed,info.lowMemory,engine.totalBufferedDuration,
            bandwidth,(engine.videoFormat?.bitrate ?: 0).toLong() / 1000)
    }

    private fun item(url: String) = MediaItem.Builder().setUri(url).setMediaId((++sequence).toString()).build()

    fun warm(urls: List<String>, level: WarmLevel) {
        discardNeighbors(false)
        if (level == WarmLevel.OFF) return
        target = if (level == WarmLevel.SEGMENT) Status(Status.STAGE_LOADED_FOR_DURATION_MS,600L)
            else Status(Status.STAGE_SOURCE_PREPARED)
        urls.distinct().filter { it.startsWith("https://") &&
            it.substringBefore('?').endsWith(".m3u8",true) }.take(2).forEachIndexed { i,url ->
            val candidate = item(url)
            waiting[url] = candidate
            manager.add(candidate,i+1)
        }
        if (waiting.isNotEmpty()) {
            manager.setCurrentPlayingIndex(0)
            manager.invalidate()
            expires = SystemClock.elapsedRealtime() + 15000
            handler.postDelayed(expire,15000)
        }
    }

    fun discardNeighbors(refresh: Boolean = true) {
        handler.removeCallbacks(expire)
        if (waiting.isEmpty()) return
        waiting.values.forEach { manager.remove(it) }
        waiting.clear()
        if (refresh) manager.invalidate()
    }

    fun switch(url: String, resumeAt: Long, allowWarm: Boolean): String {
        val candidate = if (allowWarm && SystemClock.elapsedRealtime() < expires) waiting.remove(url) else null
        discardNeighbors(false)
        val old = active
        val source = candidate?.let(manager::getMediaSource)
        val next = candidate ?: item(url)
        if (source != null) engine.setMediaSource(source)
        else if (resumeAt > 0) engine.setMediaItem(next,resumeAt)
        else engine.setMediaItem(next)
        active = candidate
        if (old != null) manager.remove(old)
        return next.mediaId
    }

    // Rebuild the preload queue only after ExoPlayer takes ownership of the selected source.
    fun afterPrepare() { manager.invalidate() }

    fun release() {
        handler.removeCallbacks(expire)
        manager.release()
        engine.release()
    }
}
