package com.fangzhou.bettertv

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import java.io.ByteArrayOutputStream

class Logos(private val store: ChannelStore) {
    private val cache = object : LruCache<String,Bitmap>(2 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    fun get(url: String): Bitmap? {
        cache.get(url)?.let { return it }
        val data = store.fetch(url) { input,_ ->
            val bytes = ByteArrayOutputStream()
            val chunk = ByteArray(8192)
            while (true) {
                val count = input.read(chunk)
                if (count < 0) break
                require(bytes.size() + count <= 512 * 1024)
                bytes.write(chunk,0,count)
            }
            bytes.toByteArray()
        }
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(data,0,data.size,options)
        if (options.outWidth !in 1..2048 || options.outHeight !in 1..2048) return null
        options.inJustDecodeBounds = false
        while (maxOf(options.outWidth,options.outHeight) / options.inSampleSize.coerceAtLeast(1) > 256)
            options.inSampleSize = options.inSampleSize.coerceAtLeast(1) * 2
        return BitmapFactory.decodeByteArray(data,0,data.size,options)?.also { cache.put(url,it) }
    }
}
