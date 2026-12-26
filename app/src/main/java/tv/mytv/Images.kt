package tv.mytv

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.widget.ImageView
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/** A tiny image loader: two threads, a 12 MB memory cache, 16-bit bitmaps to halve memory. */
object Images {
    private val cache = object : LruCache<String, Bitmap>(12 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
    private val pool = Executors.newFixedThreadPool(2)
    private val main = Handler(Looper.getMainLooper())

    fun into(view: ImageView, url: String) {
        view.tag = url
        cache.get(url)?.let { view.setImageBitmap(it); return }
        pool.execute {
            val b = fetch(url)
            if (b != null) cache.put(url, b)
            main.post { if (view.tag == url && b != null) view.setImageBitmap(b) }
        }
    }

    fun bitmap(url: String, done: (Bitmap?) -> Unit) {
        cache.get(url)?.let { done(it); return }
        pool.execute {
            val b = fetch(url)
            main.post { done(b) }
        }
    }

    /**
     * Decodes a local photo no larger than needed for a [maxW] wide screen. [fullColor] keeps 32-bit
     * color, for pictures with smooth skies that would show bands in 16-bit.
     */
    fun file(f: File, maxW: Int, fullColor: Boolean = false, done: (Bitmap?) -> Unit) {
        pool.execute {
            val b = try {
                val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(f.path, o)
                var sample = 1
                while (o.outWidth / (sample * 2) >= maxW) sample *= 2
                BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply {
                    inSampleSize = sample
                    inPreferredConfig = if (fullColor) Bitmap.Config.ARGB_8888 else Bitmap.Config.RGB_565
                })
            } catch (_: Throwable) { null }
            main.post { done(b) }
        }
    }

    private fun fetch(url: String): Bitmap? = try {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 8000
        c.readTimeout = 10000
        try {
            if (c.responseCode !in 200..299) null
            else c.inputStream.use {
                BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.RGB_565 })
            }
        } finally { c.disconnect() }
    } catch (_: Throwable) { null }
}
