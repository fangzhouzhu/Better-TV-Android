package com.fangzhou.bettertv

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.PixelCopy
import android.view.SurfaceView
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView

/** The cover is removed by the new item's first video frame, never by READY alone. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class VideoStage(context: Context) : FrameLayout(context) {
    val video = PlayerView(context).apply {
        useController = false
        isClickable = false
        isFocusable = false
        descendantFocusability = FOCUS_BLOCK_DESCENDANTS
        setKeepContentOnPlayerReset(true)
    }
    private val cover = ImageView(context).apply {
        isClickable = false
        setBackgroundColor(Color.BLACK)
    }
    private var generation = 0
    private var picture = Picture.FIT
    private val fallback = Runnable { backdrop() }

    init {
        setBackgroundColor(Color.BLACK)
        addView(video,LayoutParams(-1,-1,Gravity.CENTER))
        addView(cover,LayoutParams(-1,-1,Gravity.CENTER))
        backdrop()
    }

    fun applyPicture(value: Picture) {
        picture = value
        video.resizeMode = when (value) {
            Picture.FIT -> AspectRatioFrameLayout.RESIZE_MODE_FIT
            Picture.ZOOM -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
            else -> AspectRatioFrameLayout.RESIZE_MODE_FILL
        }
        requestLayout()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val (w,h) = pictureBounds(MeasureSpec.getSize(widthMeasureSpec),MeasureSpec.getSize(heightMeasureSpec),picture)
        video.layoutParams.width = if (w > 0) w else -1
        video.layoutParams.height = if (h > 0) h else -1
        super.onMeasure(widthMeasureSpec,heightMeasureSpec)
    }

    fun switching(canCopy: Boolean) {
        val token = ++generation
        removeCallbacks(fallback)
        postDelayed(fallback,2000)
        if (!canCopy || cover.visibility == VISIBLE) return
        val surface = video.videoSurfaceView as? SurfaceView ?: return
        if (Build.VERSION.SDK_INT < 24 || !surface.holder.surface.isValid || surface.width <= 0) return
        // Best effort only. Never block the UI waiting for a copy or a decoder.
        runCatching {
            val w = surface.width.coerceAtMost(640)
            val h = (surface.height.toLong() * w / surface.width).toInt().coerceIn(1,640)
            val frame = Bitmap.createBitmap(w,h,Bitmap.Config.RGB_565)
            PixelCopy.request(surface,frame,{ result ->
                if (token == generation && result == PixelCopy.SUCCESS) {
                    cover.scaleType = if (picture == Picture.ZOOM) ImageView.ScaleType.CENTER_CROP
                        else ImageView.ScaleType.FIT_CENTER
                    cover.setImageBitmap(frame)
                    cover.visibility = VISIBLE
                } else if (token == generation) backdrop()
            },Handler(Looper.getMainLooper()))
        }.onFailure { backdrop() }
    }

    fun backdrop() {
        generation++
        removeCallbacks(fallback)
        cover.scaleType = ImageView.ScaleType.CENTER_CROP
        cover.setImageResource(R.drawable.glacier)
        cover.visibility = VISIBLE
    }

    fun reveal() {
        generation++
        removeCallbacks(fallback)
        cover.visibility = GONE
        cover.setImageDrawable(null)
    }
}
