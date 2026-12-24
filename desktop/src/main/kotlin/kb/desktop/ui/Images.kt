package kb.desktop.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jetbrains.skia.Image as SkImage
import org.jetbrains.skia.Rect
import org.jetbrains.skia.SamplingMode
import org.jetbrains.skia.Surface
import java.io.File

/** Učitavanje slika (lokalni keš ili URL) sa smanjivanjem i LRU kešom u memoriji. */
object ImageCache {
    var imagesDir: File = File(".")
    private val http = OkHttpClient()
    private val cache = object : LinkedHashMap<String, ImageBitmap>(128, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ImageBitmap>?) = size > 160
    }

    private fun key(src: String, maxW: Int) = "$src@$maxW"

    @Synchronized
    fun peek(src: String, maxW: Int): ImageBitmap? = cache[key(src, maxW)]

    fun load(src: String, maxW: Int): ImageBitmap? {
        peek(src, maxW)?.let { return it }
        val bytes = try {
            if (src.startsWith("http")) http.newCall(Request.Builder().url(src).build()).execute().use {
                if (it.isSuccessful) it.body!!.bytes() else null
            } else File(imagesDir, src).takeIf { it.isFile }?.readBytes()
        } catch (e: Exception) {
            null
        } ?: return null
        val img = runCatching { SkImage.makeFromEncoded(bytes) }.getOrNull() ?: return null
        val out = if (img.width > maxW) {
            val h = (img.height * maxW.toFloat() / img.width).toInt().coerceAtLeast(1)
            val s = Surface.makeRasterN32Premul(maxW, h)
            s.canvas.drawImageRect(
                img, Rect.makeWH(img.width.toFloat(), img.height.toFloat()), Rect.makeWH(maxW.toFloat(), h.toFloat()),
                SamplingMode.CATMULL_ROM, null, true
            )
            s.makeImageSnapshot()
        } else img
        val bmp = out.toComposeImageBitmap()
        synchronized(this) { cache[key(src, maxW)] = bmp }
        return bmp
    }
}

@Composable
fun KbImage(
    src: String?,
    maxWidth: Int,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    placeholder: @Composable () -> Unit = {},
) {
    val bmp by produceState(src?.let { ImageCache.peek(it, maxWidth) }, src, maxWidth) {
        if (value == null && src != null) value = withContext(Dispatchers.IO) { ImageCache.load(src, maxWidth) }
    }
    val b = bmp
    if (b != null) Image(b, null, modifier, contentScale = contentScale)
    else Box(modifier) { placeholder() }
}
