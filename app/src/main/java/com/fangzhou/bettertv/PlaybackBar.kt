package com.fangzhou.bettertv

import android.content.Context
import android.graphics.Color
import android.view.Gravity
import android.widget.*
import androidx.media3.common.Player

// Constructed by MainActivity with player and navigation callbacks, never inflated from XML.
@android.annotation.SuppressLint("ViewConstructor")
class PlaybackBar(
    context: Context,
    private val engine: () -> Player?,
    private val recording: () -> Replay?,
    style: (TextView) -> Unit,
    list: () -> Unit,
    history: () -> Unit,
    picture: () -> Unit,
    live: () -> Unit
) : LinearLayout(context) {
    private val title = TextView(context)
    private val seek = SeekBar(context)
    private val toggle: TextView
    private val edge: TextView
    private var dragging = false
    private val tick = Runnable { refresh() }
    private val timeout = Runnable { hideBar() }

    init {
        orientation = VERTICAL
        val pad = (14 * resources.displayMetrics.density).toInt()
        setPadding(pad,pad,pad,pad)
        setBackgroundColor(0xe008111a.toInt())
        title.setTextColor(Color.WHITE)
        title.textSize = 16f
        title.maxLines = 2
        addView(title)
        addView(seek,-1,-2)
        val actions = LinearLayout(context).apply { gravity = Gravity.CENTER }
        fun button(name: String, click: () -> Unit): TextView {
            val view = TextView(context).apply {
                text = name
                textSize = 16f
                style(this)
                setPadding(pad,0,pad,0)
                setOnClickListener { click() }
            }
            actions.addView(view)
            return view
        }
        toggle = button("暂停") { pauseOrPlay() }
        edge = button("回到直播") { hideBar(); live() }
        button("节目单") { hideBar(); history() }
        button("频道") { hideBar(); list() }
        button("比例") { hideBar(); picture() }
        button("收起") { hideBar() }
        addView(actions)
        visibility = GONE
        seek.max = 10000
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onStartTrackingTouch(bar: SeekBar) {
                dragging = true
                removeCallbacks(timeout)
            }
            override fun onStopTrackingTouch(bar: SeekBar) {
                dragging = false
                jump(bar.progress)
            }
            override fun onProgressChanged(bar: SeekBar, value: Int, user: Boolean) {
                if (user && !dragging) jump(value)
            }
        })
    }

    private fun jump(value: Int) {
        val p = engine() ?: return
        if (p.isCurrentMediaItemSeekable && p.duration > 0) p.seekTo(p.duration * value / seek.max)
        extend()
    }

    fun pauseOrPlay() {
        val p = engine() ?: return
        if (p.playbackState == Player.STATE_ENDED) {
            p.seekToDefaultPosition()
            p.play()
        } else if (p.playWhenReady) p.pause() else p.play()
        showBar()
    }

    fun skip(delta: Long) {
        val p = engine() ?: return
        if (p.isCurrentMediaItemSeekable && p.duration > 0)
            p.seekTo((p.currentPosition + delta).coerceIn(0,p.duration))
        if (visibility == VISIBLE) showBar() else {
            visibility = VISIBLE
            refresh()
            seek.requestFocus()
            extend()
        }
    }

    fun extend() {
        removeCallbacks(timeout)
        if (!dragging) postDelayed(timeout,6500)
    }

    fun showBar() {
        val hidden = visibility != VISIBLE
        visibility = VISIBLE
        if (hidden) toggle.requestFocus()
        extend()
        refresh()
    }

    fun hideBar() {
        removeCallbacks(tick)
        removeCallbacks(timeout)
        dragging = false
        visibility = GONE
    }

    private fun refresh() {
        removeCallbacks(tick)
        val p = engine() ?: return
        val replay = recording()
        val canSeek = p.isCurrentMediaItemSeekable && p.duration > 0
        seek.visibility = if (canSeek) VISIBLE else GONE
        if (canSeek && !dragging) seek.progress = (p.currentPosition * seek.max / p.duration).toInt()
        edge.visibility = if (replay != null || p.isCurrentMediaItemLive && canSeek) VISIBLE else GONE
        toggle.text = when {
            p.playbackState == Player.STATE_ENDED -> "重播"
            p.playWhenReady -> "暂停"
            else -> "继续"
        }
        fun stamp(ms: Long) = "%02d:%02d".format(ms/60000,ms/1000%60)
        val prefix = when {
            replay != null -> "回看    " + replay.title
            p.isCurrentMediaItemLive -> if (canSeek) "直播时移" else "直播"
            else -> "播放"
        }
        title.text = if (canSeek) "$prefix     ${stamp(p.currentPosition)}  /  ${stamp(p.duration)}" else prefix
        postDelayed(tick,500)
    }
}
