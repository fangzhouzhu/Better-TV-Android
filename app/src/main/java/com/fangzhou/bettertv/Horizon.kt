package com.fangzhou.bettertv

import android.content.Context
import android.graphics.*
import android.view.View
import kotlin.math.sin
import kotlin.random.Random

/** Scalable landscape for the first launch and import screen. */
class Horizon(context: Context) : View(context) {
    private val brush = Paint(Paint.ANTI_ALIAS_FLAG)
    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val rng = Random(17)
        brush.shader = LinearGradient(0f, 0f, 0f, h,
            intArrayOf(0xff122b58.toInt(), 0xff4e81ae.toInt(), 0xffffae86.toInt(), 0xff1d6287.toInt()),
            floatArrayOf(0f, .35f, .61f, 1f), Shader.TileMode.CLAMP)
        c.drawPaint(brush)
        brush.shader = null
        brush.color = 0x70ffffff
        repeat(74) { c.drawCircle(w*rng.nextFloat(), h*.32f*rng.nextFloat(), h*.0015f, brush) }
        brush.color = 0xffffe8ba.toInt()
        c.drawCircle(w*.777f, h*.448f, h*.103f, brush)
        fun ridge(y: Float, color: Int, phase: Float) {
            val path = Path()
            path.moveTo(0f, h)
            var jitter = 0f
            for (i in 0..400) {
                val x = i/400f
                jitter = .9f*jitter + (rng.nextFloat()-.5f)*.008f
                path.lineTo(x*w, h*(y+.067f*sin(x*15+phase)+.026f*sin(x*39+phase)+jitter))
            }
            path.lineTo(w,h)
            path.close()
            brush.color = color
            c.drawPath(path,brush)
        }
        ridge(.56f,0xff746c88.toInt(), 2f)
        ridge(.63f,0xff304f76.toInt(), 1f)
        brush.shader = LinearGradient(0f,h*.65f,0f,h,0xff6594ae.toInt(),0xff123050.toInt(),Shader.TileMode.CLAMP)
        c.drawRect(0f,h*.65f,w,h,brush)
        brush.shader = null
        repeat(240) {
            val t = rng.nextFloat()
            val x = w*.777f + (rng.nextFloat()-.5f)*h*(.12f+t*.36f)
            val y = h*(.65f+t*.35f)
            brush.color = 0x55ffce9b
            c.drawRect(x,y,x+h*rng.nextFloat()*.043f,y+h*.002f,brush)
        }
        ridge(.86f,0xff112e4a.toInt(), 2f)
        ridge(.93f,0xff091f36.toInt(), .3f)
        brush.shader = LinearGradient(0f,0f,w*.8f,0f,
            intArrayOf(0xff081b30.toInt(),0xf00b213a.toInt(),0x00000000),
            floatArrayOf(0f,.45f,1f),Shader.TileMode.CLAMP)
        c.drawPaint(brush)
    }
}
