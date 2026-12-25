package com.fangzhou.bettertv

import android.content.Context
import android.graphics.*
import android.text.TextPaint
import android.text.TextUtils
import android.view.View
import java.text.SimpleDateFormat
import java.util.*

class ChannelCard(context: Context) : View(context) {
    private val pen = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val clock = SimpleDateFormat("HH:mm",Locale.ROOT)
    private val time = Date()
    private val logoBox = RectF()
    private var logo: Bitmap? = null
    fun updateLogo(image: Bitmap?) {
        logo = image
        invalidate()
    }
    private fun stamp(value: Long): String {
        time.time = value
        return clock.format(time)
    }
    private val shade = LinearGradient(0f,510f,0f,940f,0,0xf5040c14.toInt(),Shader.TileMode.CLAMP)
    private var title = ""
    private var number = ""
    private var meta = ""
    private var shows = NowNext(null,null)
    private var fallback = ""
    private val dismiss = Runnable { hideCard() }

    init { visibility = GONE }

    fun show(index: Int, channel: Channel, favorite: Boolean, resolution: Int,
             line: String, schedule: Schedule, metadata: String?) {
        title = channel.name
        number = "%02d".format(Locale.ROOT,index + 1)
        meta = listOf(if (favorite) "★ 已收藏" else "",channel.category,
            if (resolution > 0) "${resolution}P" else "",line).filter { it.isNotBlank() }.joinToString("   /   ")
        shows = schedule.nowNext(channel,System.currentTimeMillis())
        fallback = metadata?.takeIf { it.isNotBlank() && it != title } ?: "上下换台    ·    确认选台    ·    数字键直达频道"
        removeCallbacks(dismiss)
        visibility = VISIBLE
        invalidate()
        postDelayed(dismiss,3000)
    }

    fun hideCard() {
        removeCallbacks(dismiss)
        visibility = GONE
    }

    override fun onDraw(canvas: Canvas) = with(canvas) {
        scale(width/1672f,height/940f)
        pen.shader = shade
        drawRect(0f,510f,1672f,940f,pen)
        pen.shader = null
        fun line(value: String,x: Float,y: Float,size: Float,limit: Float,bold: Boolean = false,color: Int = Color.WHITE) {
            pen.textSize = size
            pen.color = color
            pen.typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            drawText(TextUtils.ellipsize(value,pen,limit,TextUtils.TruncateAt.END).toString(),x,y,pen)
        }
        val current = shows.current
        val baseline = if (current == null) 779f else 675f
        pen.color = Color.WHITE
        drawRoundRect(70f,baseline-44,180f,baseline+12,11f,11f,pen)
        pen.textAlign = Paint.Align.CENTER
        line(number,125f,baseline-3,36f,104f,true,0xff071018.toInt())
        pen.textAlign = Paint.Align.LEFT
        var left = 204f
        logo?.let { image ->
            val scale = minOf(116f / image.width,60f / image.height)
            val top = baseline - 16f - scale * image.height / 2
            logoBox.set(left,top,left + scale * image.width,top + scale * image.height)
            drawBitmap(image,null,logoBox,null)
            left = logoBox.right + 20f
        }
        line(title,left,baseline,46f,934f-left,true)
        pen.textAlign = Paint.Align.RIGHT
        line(meta,1598f,baseline,28f,630f)
        pen.textAlign = Paint.Align.LEFT
        if (current != null) {
            line(current.title,70f,750f,41f,1510f,true)
            line(stamp(current.start),70f,807f,28f,105f)
            line(stamp(current.end),1512f,807f,28f,115f)
            pen.color = 0x55ffffff
            drawRoundRect(185f,793f,1483f,800f,4f,4f,pen)
            pen.color = Color.WHITE
            val progress = shows.fraction(System.currentTimeMillis()) ?: 0f
            drawRoundRect(185f,793f,185f+1298f*progress,800f,4f,4f,pen)
        }
        val next = shows.next
        val detail = if (next != null) "接下来    ${stamp(next.start)}    ${next.title}"
            else current?.subtitle?.takeIf { it.isNotBlank() } ?: fallback
        line(detail,70f,868f,30f,1510f,color=0xffdce5eb.toInt())
    }
}
