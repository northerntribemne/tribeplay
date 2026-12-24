package kb.desktop.tools

import org.jetbrains.skia.Data
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Surface
import org.jetbrains.skia.svg.SVGDOM
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Pravi PNG-ove i Windows .ico iz icons/icon.svg. Args: iconsDir desktopResDir coreResDir */
fun main(args: Array<String>) {
    val iconsDir = File(args[0])
    val resDir = File(args[1]).apply { mkdirs() }
    val coreRes = File(args[2]).apply { mkdirs() }
    val svg = File(iconsDir, "icon.svg").readBytes()

    fun render(size: Int): ByteArray {
        val dom = SVGDOM(Data.makeFromBytes(svg))
        val surface = Surface.makeRasterN32Premul(size, size)
        val c = surface.canvas
        c.scale(size / 512f, size / 512f)
        dom.setContainerSize(512f, 512f)
        dom.render(c)
        return surface.makeImageSnapshot().encodeToData(EncodedImageFormat.PNG)!!.bytes
    }

    val sizes = listOf(16, 20, 24, 32, 40, 48, 64, 128, 256)
    val pngs = sizes.associateWith { render(it) }
    File(iconsDir, "icon-512.png").writeBytes(render(512))
    File(iconsDir, "icon-1024.png").writeBytes(render(1024))
    File(resDir, "icon.png").writeBytes(render(256))
    File(coreRes, "dlna-icon.png").writeBytes(render(120))

    // ICO: zaglavlje + direktorijum + PNG blokovi
    val out = ByteArrayOutputStream()
    val head = ByteBuffer.allocate(6 + 16 * sizes.size).order(ByteOrder.LITTLE_ENDIAN)
    head.putShort(0); head.putShort(1); head.putShort(sizes.size.toShort())
    var offset = 6 + 16 * sizes.size
    for (s in sizes) {
        val b = pngs.getValue(s)
        head.put((if (s >= 256) 0 else s).toByte()); head.put((if (s >= 256) 0 else s).toByte())
        head.put(0); head.put(0)
        head.putShort(1); head.putShort(32)
        head.putInt(b.size); head.putInt(offset)
        offset += b.size
    }
    out.write(head.array())
    sizes.forEach { out.write(pngs.getValue(it)) }
    File(iconsDir, "icon.ico").writeBytes(out.toByteArray())

    // Android TV: launcher ikone + baner 320×180 (xhdpi)
    if (args.size > 3) {
        val tvRes = File(args[3])
        mapOf("mdpi" to 48, "hdpi" to 72, "xhdpi" to 96, "xxhdpi" to 144, "xxxhdpi" to 192).forEach { (d, s) ->
            File(tvRes, "mipmap-$d").apply { mkdirs() }.resolve("ic_launcher.png").writeBytes(render(s))
        }
        File(tvRes, "drawable-xhdpi").apply { mkdirs() }.resolve("banner.png").writeBytes(banner(svg, 320, 180))
        File(iconsDir, "tv-banner-preview.png").writeBytes(banner(svg, 640, 360))
    }
    println("Ikone napravljene u ${iconsDir.absolutePath}")
}

/** Baner za Google TV: tamna podloga, ikona lijevo, naziv desno. */
private fun banner(svg: ByteArray, w: Int, h: Int): ByteArray {
    val k = w / 320f
    val surface = Surface.makeRasterN32Premul(w, h)
    val c = surface.canvas
    val bg = org.jetbrains.skia.Paint().apply {
        shader = org.jetbrains.skia.Shader.makeLinearGradient(0f, 0f, w.toFloat(), h.toFloat(), intArrayOf(0xFF232A3B.toInt(), 0xFF0C0F16.toInt()))
    }
    c.drawRect(org.jetbrains.skia.Rect.makeWH(w.toFloat(), h.toFloat()), bg)
    // ikona bez sopstvene pozadine: samo kućica (iscrtamo cijelu ikonu, mala je)
    c.save()
    c.translate(22f * k, 40f * k)
    c.scale(100f * k / 512f, 100f * k / 512f)
    val dom = SVGDOM(Data.makeFromBytes(svg))
    dom.setContainerSize(512f, 512f)
    dom.render(c)
    c.restore()
    val fm = org.jetbrains.skia.FontMgr.default
    val bold = fm.matchFamilyStyle("Segoe UI", org.jetbrains.skia.FontStyle.BOLD) ?: fm.legacyMakeTypeface("", org.jetbrains.skia.FontStyle.BOLD)
    val reg = fm.matchFamilyStyle("Segoe UI", org.jetbrains.skia.FontStyle.NORMAL) ?: fm.legacyMakeTypeface("", org.jetbrains.skia.FontStyle.NORMAL)
    val white = org.jetbrains.skia.Paint().apply { color = 0xFFF1F3F7.toInt(); isAntiAlias = true }
    val amber = org.jetbrains.skia.Paint().apply { color = 0xFFF4A940.toInt(); isAntiAlias = true }
    c.drawString("Tribe", 138f * k, 86f * k, org.jetbrains.skia.Font(bold, 34f * k), white)
    c.drawString("Play", 138f * k, 122f * k, org.jetbrains.skia.Font(bold, 34f * k), amber)
    c.drawString("media server", 139f * k, 146f * k, org.jetbrains.skia.Font(reg, 14f * k), org.jetbrains.skia.Paint().apply { color = 0xFF8A93A5.toInt(); isAntiAlias = true })
    return surface.makeImageSnapshot().encodeToData(EncodedImageFormat.PNG)!!.bytes
}
