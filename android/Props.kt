// exact-glass on Android: what a `glass-view` tag's props say, read once per update into plain values.
//
// Exact hands a package view its props as a JSONObject whose values may be strings, numbers or bools (a Contract
// number can arrive as "12" or 12), so every read here is lenient: a value that does not parse is the default, never a
// crash. Colours are CSS's hex forms (#rgb, #rgba, #rrggbb, #rrggbbaa), rgb()/rgba() with 0-255 channels and a 0-1
// alpha, or `transparent`. Nothing here touches android.*, so test/kotlin checks it on a plain JVM.
package uz.softwhere.exactglass

/** Every prop of one `glass-view`, with the defaults the README documents. Lengths are in dp. */
data class GlassProps(
    /** The blur's standard deviation (CSS `blur()`'s length), in dp. 0 draws what is beneath sharp. */
    val blur: Float = 24f,
    /** CSS `saturate()` of what is beneath: 1 leaves it, 1.8 is iOS's vivid glass. */
    val saturation: Float = 1.8f,
    /** Laid over the blurred backdrop. */
    val tint: Int = DEFAULT_TINT,
    /** Painted instead of the backdrop and tint where there is no backdrop to blur (none captured yet, or the
     * host's placement could not be read): a solid stand-in, so content beneath never shows through sharp. */
    val fallback: Int = DEFAULT_FALLBACK,
    /** Black laid over the backdrop before the tint, 0-1: the scrim a modal sheet's own capture does not hold. */
    val dim: Float = 0f,
    val cornerRadius: Float = 0f,
    /** Which corners `cornerRadius` rounds: `all`, `top` (a bottom sheet) or `bottom`. */
    val corners: String = "all",
    /** The rim's colour; 0 draws none. */
    val rim: Int = 0,
    val rimWidth: Float = 1f,
    /** iOS only (UIKit's material); read here so an unknown value is not refused. */
    val material: String = "regular",
    /** A new value captures what is beneath again. */
    val snapshotKey: String = "",
    /** Android 13+: how far in from the edge the glass bends what is beneath, in dp (0: flat frosted glass). */
    val refraction: Float = 0f,
    /** Android 13+: the light caught along the edge, 0-1. */
    val highlight: Float = 0f,
    /** Android 13+: how much larger what is beneath shows through the glass, about its centre (1: not at all), as
     * a lens lifted over content magnifies it. */
    val magnify: Float = 1f,
    /** How clear the glass is inside its refraction band, 0-1: at 1 only the band (the bent, lit rim) draws and the
     * inside shows the live page beneath, as a moving lens over content that changes does (Android). */
    val clear: Float = 0f,
    /** Keeps the copy of what is beneath fresh, in ms between copies at most (0: one copy as the view arrives). A
     * copy is taken after a window frame that drew, and over a SurfaceView (a native map, whose frames the window never
     * hears of) where it shows through the window, on its own slower clock ([LivePlan]). It is redrawn only when the
     * copy changed. */
    val live: Float = 0f,
    /** Android 13+: the rim bends what lies just *outside* the glass into its edge (as a thick pane does with what is
     * around it) instead of what is under it, so the copy is never read inside the glass, where it would hold the
     * glass's own drawing (a tab bar's icons). */
    val outside: Boolean = false,
    /** With `live`: frost only the SurfaceView beneath the glass (a native map), never the window. The copy is the
     * glass's own box of the map, blurred and tinted, kept fresh on the SurfaceView's clock ([LivePlan.surfaceGap]):
     * iOS's frosted controls over a map, with no window readback and no copy of the glass's own drawing. */
    val surface: Boolean = false,
    /** A floating sheet card (iOS 26's medium sheet): the glass drawn this many dp in from the view's sides while
     * the sheet rests low, opening out to the view's full width as the sheet is raised to the screen's top
     * ([Card.open]). 0: the glass fills the view. */
    val card: Float = 0f,
    /** With `card`: how far above the view's foot the card's foot rests, in dp (the view reaches below the sheet so
     * that, opened, the glass runs to the screen's foot). It opens out to 0 with the card. */
    val cardFoot: Float = 0f,
    /** With `card`: the tint once the card has opened to the screen's top (iOS's sheet turns from clear glass at
     * its medium detent to a denser ground at its large one). Absent: `tint` throughout. */
    val tintOpen: Int? = null,
) {
    /** The radii of the top-left, top-right, bottom-right and bottom-left corners, in dp. */
    fun radii(): FloatArray {
        val r = cornerRadius.coerceAtLeast(0f)
        return when (corners) {
            "top" -> floatArrayOf(r, r, 0f, 0f)
            "bottom" -> floatArrayOf(0f, 0f, r, r)
            else -> floatArrayOf(r, r, r, r)
        }
    }

    companion object {
        /** iOS's light regular material at rest: white at 55 %. */
        const val DEFAULT_TINT = 0x8CFFFFFF.toInt()
        /** The tint made nearly opaque. */
        const val DEFAULT_FALLBACK = 0xF2F7F7F9.toInt()

        /** Props from a lenient reader (`JSONObject.opt` on Android, a map in the tests). */
        fun from(read: (String) -> Any?): GlassProps {
            val d = GlassProps()
            fun number(key: String, default: Float): Float {
                val v = read(key)
                val n = when (v) {
                    is Number -> v.toFloat()
                    is String -> v.trim().toFloatOrNull()
                    else -> null
                }
                return if (n == null || n.isNaN() || n.isInfinite()) default else n
            }
            fun text(key: String): String? = read(key)?.toString()?.trim()?.takeIf { it.isNotEmpty() && it != "null" }
            val tint = Colors.parse(text("tint")) ?: d.tint
            return GlassProps(
                blur = number("blurRadius", d.blur).coerceIn(0f, 200f),
                saturation = number("saturation", d.saturation).coerceIn(0f, 4f),
                tint = tint,
                fallback = Colors.parse(text("fallback")) ?: Colors.opaque(tint),
                dim = number("dim", d.dim).coerceIn(0f, 1f),
                cornerRadius = number("cornerRadius", d.cornerRadius).coerceAtLeast(0f),
                corners = text("corners")?.lowercase()?.takeIf { it == "top" || it == "bottom" } ?: "all",
                rim = Colors.parse(text("rim")) ?: 0,
                rimWidth = number("rimWidth", d.rimWidth).coerceIn(0f, 16f),
                material = text("material") ?: d.material,
                snapshotKey = text("snapshotKey") ?: "",
                refraction = number("refraction", d.refraction).coerceIn(0f, 64f),
                highlight = number("highlight", d.highlight).coerceIn(0f, 1f),
                magnify = number("magnify", d.magnify).coerceIn(1f, 4f),
                clear = number("clear", d.clear).coerceIn(0f, 1f),
                live = number("live", d.live).coerceIn(0f, 10_000f),
                outside = when (val v = read("outside")) { is Boolean -> v; is Number -> v.toFloat() > 0f; is String -> v.trim() == "true" || v.trim().toFloatOrNull()?.let { it > 0f } == true; else -> false },
                surface = when (val v = read("surface")) { is Boolean -> v; is Number -> v.toFloat() > 0f; is String -> v.trim() == "true" || v.trim().toFloatOrNull()?.let { it > 0f } == true; else -> false },
                card = number("card", d.card).coerceIn(0f, 64f),
                cardFoot = number("cardFoot", d.cardFoot).coerceIn(0f, 400f),
                tintOpen = Colors.parse(text("tintOpen")),
            )
        }
    }
}

/**
 * A floating sheet card that opens out as its sheet is raised: iOS 26 draws a sheet at its medium detent as a card in
 * from the screen's sides and foot, and at its large detent edge to edge, the margins following the sheet between.
 * Android's sheet says nothing of its detents to a view in it, so the card follows where the sheet's top is on screen.
 */
object Card {
    /** Where the opening starts, as a share of the screen below the status bar: just above a `medium` detent (half
     * of it, less the gesture bar's room), so a sheet resting there is a whole card. */
    const val START = 0.42f

    /** How far open the card is, 0-1, with the sheet's top at [top] on a screen [height] tall whose status bar ends
     * at [statusBottom] (pixels): 0 from [START] down, 1 at the status bar (the large detent), linear between, so the
     * margins and the tint follow the finger. */
    fun open(top: Float, statusBottom: Float, height: Float): Float {
        val start = statusBottom + (height - statusBottom) * START
        if (start <= statusBottom) return 1f
        return ((start - top) / (start - statusBottom)).coerceIn(0f, 1f)
    }

    /** [a] to [b] by [t], channel by channel. */
    fun mix(a: Int, b: Int, t: Float): Int {
        if (t <= 0f) return a
        if (t >= 1f) return b
        fun ch(s: Int) = ((((a ushr s) and 0xFF) * (1f - t) + ((b ushr s) and 0xFF) * t) + 0.5f).toInt()
        return (ch(24) shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }
}

/** CSS colours as ARGB ints. */
object Colors {
    fun parse(text: String?): Int? {
        val s = text?.trim()?.lowercase() ?: return null
        if (s == "transparent") return 0
        if (s.startsWith("#")) {
            val h = s.substring(1)
            if (h.any { Character.digit(it, 16) < 0 }) return null
            fun nib(i: Int) = Character.digit(h[i], 16)
            return when (h.length) {
                3, 4 -> argb(if (h.length == 4) nib(3) * 17 else 255, nib(0) * 17, nib(1) * 17, nib(2) * 17)
                6, 8 -> argb(if (h.length == 8) h.substring(6, 8).toInt(16) else 255, h.substring(0, 2).toInt(16), h.substring(2, 4).toInt(16), h.substring(4, 6).toInt(16))
                else -> null
            }
        }
        val open = s.indexOf('(')
        if ((s.startsWith("rgb(") || s.startsWith("rgba(")) && s.endsWith(")")) {
            val parts = s.substring(open + 1, s.length - 1).split(',', ' ', '/').map { it.trim() }.filter { it.isNotEmpty() }
            if (parts.size != 3 && parts.size != 4) return null
            fun channel(p: String): Int? = if (p.endsWith("%")) p.dropLast(1).toFloatOrNull()?.let { (it * 2.55f).toInt() } else p.toFloatOrNull()?.toInt()
            val r = channel(parts[0]) ?: return null
            val g = channel(parts[1]) ?: return null
            val b = channel(parts[2]) ?: return null
            val a = if (parts.size == 4) {
                val p = parts[3]
                (if (p.endsWith("%")) p.dropLast(1).toFloatOrNull()?.div(100f) else p.toFloatOrNull()) ?: return null
            } else 1f
            return argb((a.coerceIn(0f, 1f) * 255f + 0.5f).toInt(), r, g, b)
        }
        return null
    }

    fun argb(a: Int, r: Int, g: Int, b: Int): Int =
        (a.coerceIn(0, 255) shl 24) or (r.coerceIn(0, 255) shl 16) or (g.coerceIn(0, 255) shl 8) or b.coerceIn(0, 255)

    /** The colour at 95 % alpha (at least its own): a stand-in that hides what is beneath. */
    fun opaque(color: Int): Int {
        val a = (color ushr 24).coerceAtLeast(242)
        return (a shl 24) or (color and 0xFFFFFF)
    }
}
