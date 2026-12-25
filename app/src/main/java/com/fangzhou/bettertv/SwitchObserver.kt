package com.fangzhou.bettertv

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.source.LoadEventInfo
import androidx.media3.exoplayer.source.MediaLoadData

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
fun playbackReason(error: PlaybackException): String {
    val http = (error.cause as? HttpDataSource.InvalidResponseCodeException)?.responseCode
    return when (http) {
        401,403 -> "访问受限（$http）"
        404,410 -> "播放地址已失效"
        in 500..599 -> "服务暂不可用"
        else -> when (error.errorCode) {
            PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW -> "已超出直播窗口"
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT -> "网络连接超时"
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED -> "无法连接网络"
            PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS -> "服务器拒绝请求"
            in 3000..3999 -> "媒体格式或清单异常"
            in 4000..4999 -> "设备解码失败"
            in 6000..6999 -> "内容受保护"
            else -> "播放失败"
        }
    }
}

/** Ignore delayed renderer and transfer callbacks from previous channel switches. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class SwitchObserver(
    private val engine: ExoPlayer,
    private val stage: VideoStage,
    private val lines: LineStore,
    private val ready: (Boolean) -> Unit,
    private val buffering: () -> Unit,
    private val fail: (String) -> Unit,
    private val ended: () -> Unit
) : Player.Listener, AnalyticsListener {
    private val main = Handler(Looper.getMainLooper())
    private var mediaId = ""
    private var line: String? = null
    private var health = LineHealth()
    private var startMs = 0L
    private var firstMs = 0
    private var gate = StartGate()
    private var audioOnly = false
    val visible get() = mediaId.isNotEmpty() && gate.opened
    val rate get() = health.kbps.toLong()
    private val deadline = Runnable { abort(if (gate.ready) "等待画面超时" else "缓冲超时") }

    init {
        engine.addListener(this)
        engine.addAnalyticsListener(this)
    }

    fun begin(id: String, url: String?, start: Long) {
        mediaId = id
        line = url
        health = url?.let(lines::read) ?: LineHealth()
        startMs = start
        firstMs = 0
        gate = StartGate()
        audioOnly = false
        main.postDelayed(deadline,if (url == null) 15000 else 9000)
    }

    fun clear() {
        main.removeCallbacksAndMessages(null)
        line?.let { lines.save(it,health) }
        mediaId = ""
        line = null
    }

    fun stable() {
        if (visible && engine.isPlaying) health = health.stable()
    }

    private fun abort(reason: String) {
        if (mediaId.isEmpty()) return
        health = health.failed(System.currentTimeMillis(),gate.opened)
        clear()
        fail(reason)
    }

    private fun matches(event: AnalyticsListener.EventTime): Boolean {
        if (mediaId.isEmpty() || event.windowIndex !in 0 until event.timeline.windowCount) return false
        return event.timeline.getWindow(event.windowIndex,Timeline.Window()).mediaItem.mediaId == mediaId
    }

    override fun onLoadCompleted(eventTime: AnalyticsListener.EventTime, loadEventInfo: LoadEventInfo,
                                 mediaLoadData: MediaLoadData) {
        if (line == null || mediaLoadData.dataType != C.DATA_TYPE_MEDIA || !matches(eventTime)) return
        val ms = loadEventInfo.loadDurationMs
        if (ms > 0 && loadEventInfo.bytesLoaded >= 32768)
            health = health.throughput((loadEventInfo.bytesLoaded * 8 / ms).coerceAtMost(500000).toInt())
    }

    override fun onVideoSizeChanged(eventTime: AnalyticsListener.EventTime, videoSize: androidx.media3.common.VideoSize) {
        if (visible && videoSize.height > 0 && matches(eventTime)) health = health.copy(height = videoSize.height)
    }

    override fun onRenderedFirstFrame(eventTime: AnalyticsListener.EventTime, output: Any, renderTimeMs: Long) {
        if (!matches(eventTime) || gate.rendered) return
        firstMs = (SystemClock.elapsedRealtime() - startMs).toInt()
        if (gate.frame()) opened()
    }

    private fun opened() {
        main.removeCallbacks(deadline)
        if (audioOnly) stage.backdrop() else stage.reveal()
        health = health.ready(firstMs,engine.videoSize.height,System.currentTimeMillis())
        line?.let { lines.save(it,health) }
        ready(true)
    }

    override fun onPlaybackStateChanged(playbackState: Int) {
        if (mediaId.isEmpty() || engine.currentMediaItem?.mediaId != mediaId) return
        when (playbackState) {
            Player.STATE_IDLE -> Unit
            Player.STATE_READY -> {
                if (gate.opened) {
                    gate.prepared()
                    main.removeCallbacks(deadline)
                    ready(false)
                    return
                }
                val tracks = engine.currentTracks
                if (!tracks.isTypeSelected(C.TRACK_TYPE_VIDEO)) {
                    if (tracks.containsType(C.TRACK_TYPE_VIDEO)) {
                        val id = mediaId
                        main.post { if (id == mediaId) abort("设备不支持此视频编码") }
                        return
                    }
                    if (tracks.isTypeSelected(C.TRACK_TYPE_AUDIO)) {
                        audioOnly = true
                        firstMs = (SystemClock.elapsedRealtime() - startMs).toInt()
                        gate.frame()
                    }
                }
                if (gate.prepared()) opened()
            }
            Player.STATE_BUFFERING -> {
                if (gate.opened) {
                    if (engine.isCurrentMediaItemLive && engine.playWhenReady) health = health.buffered()
                    main.removeCallbacks(deadline)
                    main.postDelayed(deadline,12000)
                }
                gate.buffering()
                buffering()
            }
            Player.STATE_ENDED -> {
                main.removeCallbacks(deadline)
                if (engine.isCurrentMediaItemLive || !gate.opened) main.post { abort("直播流已中断") }
                else ended()
            }
        }
    }

    override fun onPlayerError(error: PlaybackException) {
        main.post { if (engine.playerError === error) abort(playbackReason(error)) }
    }
}
