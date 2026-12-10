// The Android half's pure logic: props, colours, the blur's boxes, the blur and the saturation. Run by test/kotlin.sh.
import uz.softwhere.exactglass.Blur
import uz.softwhere.exactglass.Card
import uz.softwhere.exactglass.Colors
import uz.softwhere.exactglass.GlassProps
import uz.softwhere.exactglass.LivePlan
import kotlin.math.abs
import kotlin.system.exitProcess

private var failures = 0
private fun check(name: String, ok: Boolean, detail: () -> Any? = { "" }) {
    if (!ok) failures++
    println("${if (ok) "PASS" else "FAIL"} kotlin $name${if (ok) "" else ": ${detail()}"}")
}
private fun hex(c: Int?) = c?.let { "#%08X".format(it) } ?: "null"

fun main() {
    // Live glass: what is copied, and how often (the copies are what an emulator's GPU choked on, until ANRs).
    check("a SurfaceView is copied at most 30 times a second while it changes", LivePlan.surfaceGap(16, 0) == 33L && LivePlan.surfaceGap(50, 2) == 50L)
    check("a still SurfaceView slows to 4 then 2 copies a second", LivePlan.surfaceGap(16, 3) == 250L && LivePlan.surfaceGap(16, 19) == 250L && LivePlan.surfaceGap(16, 20) == 500L)
    check("the window is copied only after it drew, moved, or never was",
        !LivePlan.copyWindow(windowDrew = false, haveCopy = true, bandMoved = false) && LivePlan.copyWindow(true, true, false) &&
            LivePlan.copyWindow(false, false, false) && LivePlan.copyWindow(false, true, true))
    check("a SurfaceView hidden under an opaque window is never copied", !LivePlan.copySurface(under = true, shows = false, due = true, haveCopy = false))
    check("a showing SurfaceView is copied when due or never copied",
        LivePlan.copySurface(true, true, due = true, haveCopy = true) && LivePlan.copySurface(true, null, due = false, haveCopy = false) &&
            !LivePlan.copySurface(true, true, due = false, haveCopy = true) && !LivePlan.copySurface(false, true, true, false))
    val opaque = { _: Int, _: Int -> 255 }
    check("an opaque window over the part has no hole", !LivePlan.holes(0, 0, 540, 200, opaque))
    check("a hole anywhere on the sample grid is found", LivePlan.holes(0, 0, 540, 200, { x, y -> if (x > 500 && y > 150) 0 else 255 }))
    check("a translucent window shows what is beneath", LivePlan.holes(0, 0, 10, 10, { _, _ -> 128 }))
    check("an empty part has no hole", !LivePlan.holes(10, 10, 10, 40, { _, _ -> 0 }))

    // Colours.
    check("#rgb", Colors.parse("#fa0") == 0xFFFFAA00.toInt()) { hex(Colors.parse("#fa0")) }
    check("#rgba", Colors.parse("#fa08") == 0x88FFAA00.toInt()) { hex(Colors.parse("#fa08")) }
    check("#rrggbb", Colors.parse("#1C1C1E") == 0xFF1C1C1E.toInt()) { hex(Colors.parse("#1C1C1E")) }
    check("#rrggbbaa", Colors.parse("#FFFFFF8C") == 0x8CFFFFFF.toInt()) { hex(Colors.parse("#FFFFFF8C")) }
    check("rgba()", Colors.parse("rgba(10, 20, 30, 0.5)") == 0x800A141E.toInt()) { hex(Colors.parse("rgba(10, 20, 30, 0.5)")) }
    check("rgb() space form", Colors.parse("rgb(10 20 30 / 50%)") == 0x800A141E.toInt()) { hex(Colors.parse("rgb(10 20 30 / 50%)")) }
    check("transparent", Colors.parse("transparent") == 0)
    check("junk is none", Colors.parse("glass.tint") == null && Colors.parse("#12") == null && Colors.parse("#ggg") == null && Colors.parse("") == null)

    // Props: lenient, with the README's defaults.
    val d = GlassProps.from { null }
    check("defaults", d == GlassProps(fallback = Colors.opaque(GlassProps.DEFAULT_TINT))) { d }
    val p = GlassProps.from(mapOf("blurRadius" to "30", "tint" to "rgba(28,28,30,0.6)", "dim" to 0.32, "cornerRadius" to 28,
        "corners" to "TOP", "rim" to "#ffffff33", "rimWidth" to "nope", "snapshotKey" to "s1")::get)
    check("numbers as strings or numbers", p.blur == 30f && p.dim == 0.32f && p.cornerRadius == 28f) { p }
    check("an unparsable number is the default", p.rimWidth == 1f) { p.rimWidth }
    check("the fallback is the tint made nearly opaque", p.fallback == 0xF21C1C1E.toInt()) { hex(p.fallback) }
    check("an explicit fallback wins", GlassProps.from(mapOf("fallback" to "#EEF0F3")::get).fallback == 0xFFEEF0F3.toInt())
    check("corners top", p.radii().toList() == listOf(28f, 28f, 0f, 0f)) { p.radii().toList() }
    check("corners bottom", GlassProps(cornerRadius = 8f, corners = "bottom").radii().toList() == listOf(0f, 0f, 8f, 8f))
    check("unknown corners are all", GlassProps.from(mapOf("corners" to "left", "cornerRadius" to 4)::get).radii().toList() == listOf(4f, 4f, 4f, 4f))
    // A floating sheet card opens out as its sheet rises (iOS 26's medium card to its edge-to-edge large sheet).
    check("a card at the medium detent is whole", Card.open(top = 930f, statusBottom = 63f, height = 1920f) == 0f) { Card.open(930f, 63f, 1920f) }
    check("a card at the screen's top is open", Card.open(top = 63f, statusBottom = 63f, height = 1920f) == 1f)
    check("a card between follows the sheet", Card.open(top = 63f + 1857f * 0.21f, statusBottom = 63f, height = 1920f).let { abs(it - 0.5f) < 0.01f }) { Card.open(63f + 1857f * 0.21f, 63f, 1920f) }
    check("a card dragged above the top stays open", Card.open(top = 0f, statusBottom = 63f, height = 1920f) == 1f)
    check("the tint mixes channel by channel", Card.mix(0x80FFFFFF.toInt(), 0xFF000000.toInt(), 0.5f) == 0xC0808080.toInt()) { hex(Card.mix(0x80FFFFFF.toInt(), 0xFF000000.toInt(), 0.5f)) }
    check("card props", GlassProps.from(mapOf("card" to "8", "cardFoot" to 120, "tintOpen" to "#F9FAFCC7")::get).let { it.card == 8f && it.cardFoot == 120f && it.tintOpen == 0xC7F9FAFC.toInt() } && GlassProps().card == 0f && GlassProps().tintOpen == null)
    check("a lens: magnify and clear", GlassProps.from(mapOf("magnify" to "1.2", "clear" to 1)::get).let { it.magnify == 1.2f && it.clear == 1f })
    check("lens ranges are clamped and default flat", GlassProps.from(mapOf("magnify" to 0.5, "clear" to 7)::get).let { it.magnify == 1f && it.clear == 1f } && GlassProps().magnify == 1f && GlassProps().clear == 0f)
    check("ranges are clamped", GlassProps.from(mapOf("blurRadius" to -5, "dim" to 3, "saturation" to "NaN")::get).let { it.blur == 0f && it.dim == 1f && it.saturation == 1.8f })

    // The copy's scale: σ about three pixels in it, at most twelve times smaller.
    check("downscale", Blur.downscale(1f) == 1 && Blur.downscale(9f) == 3 && Blur.downscale(63f) == 12) { listOf(Blur.downscale(1f), Blur.downscale(9f), Blur.downscale(63f)) }

    // Three boxes whose variances sum to σ².
    for (sigma in listOf(2f, 2.5f, 5.25f, 12f)) {
        val v = Blur.boxes(sigma).sumOf { r -> val w = 2 * r + 1; (w * w - 1) / 12.0 }
        check("boxes for σ=$sigma", abs(v - sigma * sigma) / (sigma * sigma) < 0.2) { "${Blur.boxes(sigma).toList()} variance $v" }
    }

    // The blur: a flat image stays flat; a square spreads as a Gaussian of σ would spread it, symmetric and conserved.
    val w = 61; val h = 61
    val flat = IntArray(w * h) { 0xFF336699.toInt() }
    Blur.gaussian(flat, w, h, 4f)
    check("a flat image stays flat", flat.all { it == 0xFF336699.toInt() }) { hex(flat.first { it != 0xFF336699.toInt() }) }
    // A white square of 11 by 11 on black, blurred by σ=4.
    val dot = IntArray(w * h) { i -> if (i / w in 25..35 && i % w in 25..35) 0xFFFFFFFF.toInt() else 0xFF000000.toInt() }
    val before = dot.sumOf { (it shr 16) and 0xFF }
    Blur.gaussian(dot, w, h, 4f)
    val row = (0 until w).map { (dot[30 * w + it] shr 16) and 0xFF }
    val col = (0 until h).map { (dot[it * w + 30] shr 16) and 0xFF }
    check("the square's edge softens", row[30] in 160..200 && row[25] in 90..150 && row[18] in 1..40 && row[10] == 0) { row }
    check("it is symmetric, across and down (to rounding)", (0 until w).all { row[it] == row[w - 1 - it] && abs(row[it] - col[it]) <= 1 }) { "$row / $col" }
    val after = dot.sumOf { (it shr 16) and 0xFF }
    check("it keeps its light (rounded box sums)", abs(after - before) < before * 0.03) { "$before -> $after" }
    check("it keeps alpha opaque", dot.all { it ushr 24 == 0xFF })

    // Saturation: 0 is grey, 1 is unchanged, more is more vivid.
    val px = intArrayOf(0xFFCC3322.toInt())
    Blur.saturate(px, 1f)
    check("saturate(1) leaves it", px[0] == 0xFFCC3322.toInt()) { hex(px[0]) }
    Blur.saturate(px, 0f)
    val r = (px[0] shr 16) and 0xFF; val g = (px[0] shr 8) and 0xFF; val b = px[0] and 0xFF
    check("saturate(0) is grey", abs(r - g) <= 1 && abs(g - b) <= 1) { hex(px[0]) }
    val vivid = intArrayOf(0x80CC5544.toInt())
    Blur.saturate(vivid, 1.8f)
    check("saturate(1.8) spreads the channels and keeps alpha", ((vivid[0] shr 16) and 0xFF) > 0xCC && (vivid[0] and 0xFF) < 0x44 && vivid[0] ushr 24 == 0x80) { hex(vivid[0]) }

    if (failures > 0) { println("$failures kotlin check(s) failed"); exitProcess(1) }
    println("all kotlin checks pass")
}
