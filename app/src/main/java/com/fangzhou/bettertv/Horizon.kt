package com.fangzhou.bettertv

import android.content.Context
import android.graphics.*
import android.text.TextPaint
import android.text.TextUtils
import android.view.*
import android.widget.Toast
import androidx.media3.common.Player
import java.text.SimpleDateFormat
import java.util.*
import kotlin.math.abs

// All layout coordinates use the same 1672 × 940 design space.
open class Horizon(context: Context) : View(context) {
    protected val pen = TextPaint(Paint.ANTI_ALIAS_FLAG)
    protected val white = Color.WHITE
    protected val dim = 0xffc4c6c8.toInt()
    protected val ink = 0xff080c10.toInt()
    protected val time = SimpleDateFormat("HH:mm", Locale.ROOT)
    private val clock = Date()
    private val heavy = Typeface.create("sans-serif-black", Typeface.NORMAL)
    private val regular = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    private val shade = LinearGradient(0f,0f,1010f,0f,
        intArrayOf(0xfe03090e.toInt(),0xf1040a10.toInt(),0xc506131b.toInt(),0),
        floatArrayOf(0f,.29f,.5f,1f),Shader.TileMode.CLAMP)
    private val bottom = LinearGradient(0f,480f,0f,940f,0,0xe8020a10.toInt(),Shader.TileMode.CLAMP)
    private val top = LinearGradient(0f,0f,0f,134f,0x55000000,0,Shader.TileMode.CLAMP)
    protected fun Canvas.txt(s: String,x: Int,y: Int,size: Int,color: Int=white,bold: Boolean=false,limit: Int=1600) {
        pen.color = color
        pen.textSize = size.toFloat()
        pen.typeface = if (bold) heavy else regular
        pen.isFakeBoldText = bold && s.any { it.code > 255 }
        val value = TextUtils.ellipsize(s,pen,limit.toFloat(),TextUtils.TruncateAt.END).toString()
        drawText(value,x.toFloat(),y-(pen.ascent()+pen.descent())/2,pen)
        pen.isFakeBoldText = false
    }
    protected fun Canvas.box(x:Int,y:Int,w:Int,h:Int,color:Int,r:Int=0) {
        pen.color = color
        drawRoundRect(x.toFloat(),y.toFloat(),(x+w).toFloat(),(y+h).toFloat(),r.toFloat(),r.toFloat(),pen)
    }
    override fun onDraw(canvas: Canvas) = with(canvas) {
        scale(width/1672f,height/940f)
        for (gradient in listOf(shade,bottom,top)) {
            pen.shader = gradient
            drawRect(0f,0f,1672f,940f,pen)
        }
        pen.shader = null
        save()
        translate(83f,48f)
        skew(-.45f,0f)
        box(0,0,11,29,white)
        box(17,0,11,29,white)
        restore()
        txt("Better TV",130,60,46,white,true)
        clock.time = System.currentTimeMillis()
        txt(time.format(clock),1518,60,37)
        drawMenu(this)
        postInvalidateDelayed(1000)
    }
    protected open fun drawMenu(c: Canvas) {}
}

class GuideView(
    context: Context,
    private val channels: List<Channel>,
    private val playing: () -> Int,
    private val favorites: MutableSet<String>,
    private val recent: () -> List<Int>,
    private val schedule: () -> Schedule,
    private val engine: () -> Player?,
    private val route: () -> String,
    private val problem: () -> String?,
    private val hasFrame: () -> Boolean,
    private val recording: () -> Replay?,
    private val history: (Int) -> Unit,
    private val preview: (Int) -> Unit,
    private val select: (Int) -> Unit,
    private val settings: () -> Unit,
    private val close: () -> Unit
) : Horizon(context) {
    private val groups = listOf("收藏","全部","最近") + channels.map { it.category }.distinct().filterNot { it in listOf("全部","收藏","最近") }
    private var group = 1
    var programmesOpen = false
        set(value) {
            field = value
            if (value) cancelPreview()
            invalidate()
        }
    private var inGroups = false
    private var rows = channels.indices.toList()
    private var cursor = playing()
    private var first = (cursor-5).coerceAtLeast(0)
    private var groupStart = 0
    private val code = Regex("""^(CCTV[- ]?\d+[+Kk]?|CGTN|DW|Apple|DASH)\s*[-·]?\s*(.*)$""",RegexOption.IGNORE_CASE)
    private val autoplay = Runnable {
        if (isAttachedToWindow && !inGroups && hasWindowFocus()) {
            rows.getOrNull(cursor)?.let(preview)
            invalidate()
        }
    }
    fun cancelPreview() { removeCallbacks(autoplay) }
    fun nearby(): List<Int> {
        val row = rows.indexOf(playing())
        return if (row < 0 || inGroups) emptyList()
            else listOfNotNull(rows.getOrNull(row+1),rows.getOrNull(row-1))
    }
    private fun queuePreview() {
        removeCallbacks(autoplay)
        if (rows.isNotEmpty()) postDelayed(autoplay,180L)
    }
    private fun enterChannels() {
        inGroups = false
        queuePreview()
        invalidate()
    }
    private fun choose(g: Int) {
        removeCallbacks(autoplay)
        group = g
        groupStart = (g-4).coerceAtLeast(0)
        // Freeze this ordering while browsing, even as previews update the saved history.
        rows = if (group == 2) recent() else channels.indices.filter {
            when (group) {
                0 -> channels[it].url in favorites
                1 -> true
                else -> channels[it].category == groups[group]
            }
        }
        cursor = rows.indexOf(playing()).coerceAtLeast(0)
        first = (cursor-5).coerceAtLeast(0)
        invalidate()
    }
    private fun move(delta: Int, repeats: Int = 0, touch: Boolean = false) {
        if (inGroups) choose((group+delta).coerceIn(groups.indices))
        else if (rows.isNotEmpty()) {
            val next = (cursor+delta*scrollStep(repeats)).coerceIn(rows.indices)
            if (next == cursor) return
            cursor = next
            first = first.coerceIn((cursor-6).coerceAtLeast(0),cursor)
            if (touch) queuePreview() else removeCallbacks(autoplay)
        }
        invalidate()
    }
    private fun activate() {
        if (inGroups) enterChannels()
        else rows.getOrNull(cursor)?.let(select)
    }
    private fun favorite() {
        val item = rows.getOrNull(cursor)?.let { channels[it] } ?: return
        val added = favorites.add(item.url)
        if (!added) favorites.remove(item.url)
        context.getSharedPreferences("tv",Context.MODE_PRIVATE).edit().putStringSet("likes",favorites.toSet()).apply()
        Toast.makeText(context,if (added) "已收藏 · ${item.name}" else "已取消收藏 · ${item.name}",Toast.LENGTH_SHORT).show()
        if (group == 0) choose(0)
        invalidate()
    }
    private var held = false
    private var pressed = false
    private val longPress = Runnable {
        if (pressed && !inGroups) { held = true; favorite() }
    }
    private fun down() {
        pressed = true
        held = false
        postDelayed(longPress,ViewConfiguration.getLongPressTimeout().toLong())
    }
    private fun up(accept: Boolean) {
        removeCallbacks(longPress)
        if (pressed && !held && accept) activate()
        pressed = false
    }
    override fun onDetachedFromWindow() {
        removeCallbacks(autoplay)
        up(false)
        super.onDetachedFromWindow()
    }
    fun handle(e: KeyEvent): Boolean {
        if (e.action == KeyEvent.ACTION_UP && e.keyCode in listOf(KeyEvent.KEYCODE_DPAD_UP,KeyEvent.KEYCODE_DPAD_DOWN)) {
            if (!inGroups && !e.isCanceled) queuePreview()
            return true
        }
        val ok = e.keyCode == KeyEvent.KEYCODE_ENTER || e.keyCode == KeyEvent.KEYCODE_DPAD_CENTER
        if (ok) {
            if (e.action == KeyEvent.ACTION_UP) up(!e.isCanceled)
            else if (e.repeatCount == 0) down()
            return true
        }
        if (e.action != KeyEvent.ACTION_DOWN) return false
        when(e.keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT -> {
                removeCallbacks(autoplay)
                inGroups = true
            }
            KeyEvent.KEYCODE_DPAD_RIGHT -> if (inGroups) enterChannels() else rows.getOrNull(cursor)?.let(history)
            KeyEvent.KEYCODE_GUIDE -> rows.getOrNull(cursor)?.let(history)
            KeyEvent.KEYCODE_DPAD_UP -> move(-1,e.repeatCount)
            KeyEvent.KEYCODE_DPAD_DOWN -> move(1,e.repeatCount)
            else -> return false
        }
        invalidate()
        return true
    }
    private var anchor = 0
    private var dragging = false
    override fun performClick(): Boolean {
        super.performClick()
        activate()
        return true
    }
    override fun onTouchEvent(e: MotionEvent): Boolean {
        val x = (e.x*1672/width).toInt()
        val y = (e.y*940/height).toInt()
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                removeCallbacks(autoplay)
                anchor = y
                dragging = false
                when {
                    y > 794 && x < 212 -> activate()
                    y > 794 && x < 438 -> if (!inGroups) favorite()
                    y > 794 && x < 606 -> settings()
                    y > 794 && x < 843 -> rows.getOrNull(cursor)?.let(history)
                    y in 144..628 && x < 226 -> {
                        inGroups = true
                        val g = groupStart + (y-144)/76
                        if (g in groups.indices) choose(g)
                    }
                    y in 142..630 && x in 226..752 -> {
                        inGroups = false
                        val row = first+(y-142)/70
                        if (row in rows.indices) { cursor = row; down() }
                    }
                    else -> close()
                }
            }
            MotionEvent.ACTION_MOVE -> if (abs(y-anchor) > 50) {
                dragging = true
                up(false)
                move(if (y > anchor) -1 else 1,touch = true)
                anchor = y
            }
            MotionEvent.ACTION_UP -> {
                val click = pressed && !held && !dragging
                up(false)
                if (click) performClick()
            }
            MotionEvent.ACTION_CANCEL -> up(false)
        }
        invalidate()
        return true
    }

    override fun drawMenu(c: Canvas) = with(c) {
        box(220,155,1,463,0x88ffffff.toInt())
        for (i in groupStart until minOf(groupStart+6,groups.size)) {
            val y = 176 + 76*(i-groupStart)
            val active = i == group
            if (active) box(74,y-19,5,38,white,3)
            if (active && inGroups) box(86,y-30,124,60,white,10)
            val size = if (groups[i].length <= 3) 35 else 26
            txt(groups[i],98,y,size,if (!active) dim else if (inGroups) ink else white,active,108)
        }
        if (rows.isEmpty()) txt(if (group == 2) "暂无观看记录" else "长按确认键收藏频道",256,176,30)
        for (r in first until minOf(first+7,rows.size)) {
            val i = rows[r]
            val y = 176 + (r-first)*70
            val chosen = cursor == r && !inGroups
            val color = if (chosen) ink else white
            if (chosen) box(238,y-31,499,63,white,11)
            txt("%02d".format(i+1),256,y,if(i<99)31 else 24,if(chosen) ink else dim,false,80)
            val ch = channels[i]
            val split = code.matchEntire(ch.name)
            if (split != null) {
                txt(split.groupValues[1],344,y,31,color,true,174)
                txt(split.groupValues[2],523,y,30,color,chosen,146)
            } else txt(ch.name,344,y,31,color,true,322)
            if (i == playing() && engine() != null) {
                for (bar in 0..3) box(680+bar*10,y+5-bar*6,6,8+bar*6,color)
            } else if (ch.url in favorites) txt("★",680,y,30,color)
        }
        box(70,848,55,31,white,6)
        txt("OK",80,863,21,ink,true)
        txt("全屏",139,862,25)
        box(241,848,103,31,white,6)
        txt("长按 OK",250,863,21,ink,true)
        txt("收藏",359,862,25)
        box(462,848,69,31,white,6)
        txt("菜单",472,863,21,ink,true)
        txt("设置",546,862,25)
        if (programmesOpen) return@with
        box(626,848,46,31,white,6)
        txt("→",637,862,23,ink,true)
        val archive = rows.getOrNull(cursor)?.let { ReplayCatalog.supports(channels[it]) } == true
        txt(if (archive) "节目回看" else "节目单",688,862,25)
        val replay = recording()
        val player = engine()
        val ch = channels[playing()]
        val now = System.currentTimeMillis()
        val shows = if (replay != null) emptyList() else schedule().upcoming(ch,now)
        val current = shows.firstOrNull()?.takeIf { it.start <= now }
        val next = shows.firstOrNull { it.start > now }
        val resolution = player?.videoSize?.height ?: 0
        val error = problem()
        val kind = when {
            error != null -> "播放失败"
            player == null -> "正在连接"
            !hasFrame() -> "正在连接"
            player.playbackState == Player.STATE_BUFFERING -> "正在加载"
            replay != null -> "回看"
            player.isCurrentMediaItemLive -> "直播"
            player.isPlaying -> "播放中"
            player.playbackState == Player.STATE_IDLE -> "线路不可用"
            player.playbackState == Player.STATE_ENDED -> "已结束"
            else -> "正在加载"
        }
        val meta = listOf(kind,if (current != null) ch.name else ch.category,if(resolution>0) "${resolution}P" else "",route()).filter { it.isNotEmpty() }
        box(851,653,13,13,white,7)
        txt(meta.joinToString("    /    "),881,658,25,white,false,720)
        val title = replay?.title ?: current?.title ?: player?.mediaMetadata?.title?.toString() ?: ch.name
        txt(title,851,727,if(title.length>12) 51 else 70,white,true,756)
        val upcoming = next?.let { "接下来  ${time.format(Date(it.start))}  ${it.title}" }
        val detail = error?.let { it.substringBefore(" · ") + " · 确认重试" }
            ?: current?.subtitle?.takeIf { it.isNotBlank() } ?: upcoming ?: if (ch.url in favorites) "已收藏" else ""
        txt(detail,854,796,31,white,false,748)
        val length = player?.duration ?: 0
        if (current != null || (length > 0 && player?.isCurrentMediaItemLive == false)) {
            val elapsed = current?.let { now-it.start } ?: player!!.currentPosition
            val duration = current?.let { it.end-it.start } ?: length
            fun stamp(ms:Long) = "%02d:%02d".format(ms/60000,ms/1000%60)
            txt(current?.let { time.format(Date(it.start)) } ?: stamp(elapsed),854,860,24)
            txt(current?.let { time.format(Date(it.end)) } ?: stamp(duration),1540,860,24)
            box(944,858,573,5,0x70ffffff,3)
            box(944,858,(573f*elapsed/duration).toInt().coerceIn(0,573),5,white,3)
        }
    }
}
