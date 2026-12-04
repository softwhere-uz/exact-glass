// exact-glass on Android: the blur, on the CPU, over a small copy of the window.
//
// The window beneath is copied once at a fraction of its size ([Blur.downscale]), saturated, then blurred by three box
// passes each way, which approximate a Gaussian (W3C Filter Effects 1 §15.2's box approximation; boxes from Kutskir's
// "fastest Gaussian blur"). Drawn back scaled up with bilinear filtering, the copy reads as a wide blur at a few
// hundredths of a millisecond a frame: nothing is blurred again while the sheet moves, only drawn at a new offset.
// Nothing here touches android.*, so test/kotlin checks it on a plain JVM.
package uz.softwhere.exactglass

import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sqrt

object Blur {
    /** How many times smaller than the window the copy is for a blur of [sigmaPx] device pixels: σ about 3 pixels
     * in the copy, at most 12 times smaller (a 1080 by 2400 window is then 90 by 200). */
    fun downscale(sigmaPx: Float): Int = (sigmaPx / 3f).toInt().coerceIn(1, 12)

    /** The radii of [n] box passes whose sum approximates a Gaussian of [sigma] pixels. */
    fun boxes(sigma: Float, n: Int = 3): IntArray {
        if (sigma <= 0f) return IntArray(n)
        val ideal = sqrt(12.0 * sigma * sigma / n + 1)
        var wl = floor(ideal).toInt()
        if (wl % 2 == 0) wl--
        val wu = wl + 2
        val m = ((12.0 * sigma * sigma - n * wl * wl - 4.0 * n * wl - 3.0 * n) / (-4.0 * wl - 4)).roundToInt()
        return IntArray(n) { i -> ((if (i < m) wl else wu) - 1) / 2 }
    }

    /** Blurs [pixels] (ARGB, [w] by [h], row-major) in place by a Gaussian of [sigma] pixels; edges are clamped. */
    fun gaussian(pixels: IntArray, w: Int, h: Int, sigma: Float) {
        if (w <= 0 || h <= 0 || sigma <= 0f) return
        val scratch = IntArray(pixels.size)
        for (r in boxes(sigma)) {
            if (r <= 0) continue
            boxPass(pixels, scratch, w, h, r, horizontal = true)
            boxPass(scratch, pixels, w, h, r, horizontal = false)
        }
    }

    /** One box pass of radius [r] from [src] into [dst], along rows or columns. */
    private fun boxPass(src: IntArray, dst: IntArray, w: Int, h: Int, r: Int, horizontal: Boolean) {
        val lines = if (horizontal) h else w
        val length = if (horizontal) w else h
        val span = 2 * r + 1
        for (line in 0 until lines) {
            fun at(i: Int): Int {
                val k = i.coerceIn(0, length - 1)
                return if (horizontal) line * w + k else k * w + line
            }
            var a = 0; var red = 0; var green = 0; var blue = 0
            for (i in -r..r) {
                val c = src[at(i)]
                a += c ushr 24; red += (c shr 16) and 0xFF; green += (c shr 8) and 0xFF; blue += c and 0xFF
            }
            for (i in 0 until length) {
                val half = span / 2
                dst[at(i)] = (((a + half) / span) shl 24) or (((red + half) / span) shl 16) or (((green + half) / span) shl 8) or ((blue + half) / span)
                val out = src[at(i - r)]
                val inn = src[at(i + r + 1)]
                a += (inn ushr 24) - (out ushr 24)
                red += ((inn shr 16) and 0xFF) - ((out shr 16) and 0xFF)
                green += ((inn shr 8) and 0xFF) - ((out shr 8) and 0xFF)
                blue += (inn and 0xFF) - (out and 0xFF)
            }
        }
    }

    /** CSS `saturate(s)` on [pixels] in place (Filter Effects 1's matrix, in sRGB as browsers apply it). */
    fun saturate(pixels: IntArray, s: Float) {
        if (s == 1f) return
        val m = floatArrayOf(
            0.213f + 0.787f * s, 0.715f - 0.715f * s, 0.072f - 0.072f * s,
            0.213f - 0.213f * s, 0.715f + 0.285f * s, 0.072f - 0.072f * s,
            0.213f - 0.213f * s, 0.715f - 0.715f * s, 0.072f + 0.928f * s,
        )
        for (i in pixels.indices) {
            val c = pixels[i]
            val r = (c shr 16) and 0xFF; val g = (c shr 8) and 0xFF; val b = c and 0xFF
            fun ch(k: Int) = (m[k] * r + m[k + 1] * g + m[k + 2] * b + 0.5f).toInt().coerceIn(0, 255)
            pixels[i] = (c and 0xFF000000.toInt()) or (ch(0) shl 16) or (ch(3) shl 8) or ch(6)
        }
    }
}
