package com.fangzhou.bettertv

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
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
    private val time = TextView(context)
    private val seek = SeekBar(context)
    private val toggle: TextView
    private val edge: TextView
    private var dragging = false
    private val tick = Runnable { refresh() }
    private val timeout = Runnable { hideBar() }

    init {
        orientation = VERTICAL
        fun dp(n: Int) = (n * resources.displayMetrics.density + 0.5f).toInt()
        val compact = resources.configuration.screenWidthDp < 760
        val inset = dp(if (compact) 10 else 32)
        setPadding(inset,dp(6),inset,dp(10))
        background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(0xb007101a.toInt(),0xf007101a.toInt()))
        addView(seek,-1,dp(28))
        val actions = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        title.setTextColor(Color.WHITE)
        title.textSize = if (compact) 14f else 16f
        title.setSingleLine()
        title.ellipsize = TextUtils.TruncateAt.END
        time.textSize = if (compact) 13f else 15f
        time.setTextColor(0xffd5e1ec.toInt())
        time.setSingleLine()
        time.setPadding(dp(10),0,dp(12),0)
        actions.addView(title,LayoutParams(0,-2,1f))
        actions.addView(time)
        val gap = dp(if (compact) 2 else 6)
        val pad = dp(if (compact) 7 else 15)
        fun button(name: String, click: () -> Unit): TextView {
            val view = TextView(context).apply {
                text = name
                textSize = if (compact) 14f else 16f
                style(this)
                gravity = Gravity.CENTER
                includeFontPadding = false
                setSingleLine()
                minHeight = dp(if (resources.configuration.smallestScreenWidthDp < 600) 44 else 36)
                setPadding(pad,0,pad,0)
                setOnClickListener { click() }
            }
            actions.addView(view,LayoutParams(-2,-2).apply { marginStart = gap })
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
        title.text = prefix
        time.visibility = if (canSeek) VISIBLE else GONE
        if (canSeek) time.text = context.getString(R.string.playback_time,
            stamp(p.currentPosition.coerceIn(0,p.duration)),stamp(p.duration))
        postDelayed(tick,500)
    }
}
