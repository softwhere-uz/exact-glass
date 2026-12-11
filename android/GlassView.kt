// exact-glass on Android: one `glass-view`, a frosted surface over what was on screen beneath it.
//
// Why a copy of the window. Exact draws a modal sheet itself, in the page's own surface, as a layer of its own over
// the page; its `backdrop-filter` blurs only what that layer drew, so a translucent sheet shows the page beneath it
// sharp. Android's window blurs (`FLAG_BLUR_BEHIND`, `setBackgroundBlurRadius`) blur what is behind a *window*, and
// the sheet is not one. A view inside the sheet cannot draw the live page either: the page's display list holds the
// sheet and so this view, and drawing it here would draw the view into itself. What a modal surface covers stands
// still while it is up (the page under a sheet is inert), so this view copies the window once as it arrives
// (`PixelCopy`, which holds what HWUI composited: Exact's canvas, a TextureView map, everything but a SurfaceView),
// before the frame that first draws the sheet, blurs that small copy once ([Blur]), and draws it each frame at the
// window position the sheet is at, so the backdrop stays put as the sheet slides and is dragged.
//
// Where the view is drawn. Exact places a module view's drawing itself (its own RenderNode in the page's stream), so
// the View's own position is not where it shows. The host's placement is read from Exact's `Natives.transform`
// (internal to its canvas module, so looked up by name: [Placement]); a host without it, or a copy that failed, gets
// the solid `fallback` colour instead of a wrong backdrop.
//
// Touches are declined, so the sheet's own drag and its content's taps work as without the view.
package uz.softwhere.exactglass

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.PixelCopy
import android.view.View
import android.view.ViewTreeObserver
import android.view.Window

internal class GlassView(context: Context, private val log: (String) -> Unit) : View(context) {
    private var props = GlassProps()
    /** The window as it was when the view arrived, small and unblurred, and the same blurred and saturated. */
    private var raw: Bitmap? = null
    private var blurred: Bitmap? = null
    /** The window's size when it was copied, in pixels, and the part of it the copy holds (all of it, or for clear
     * glass the band of rows around the view: a lens moves along its bar, never far up or down). */
    private var windowW = 0
    private var windowH = 0
    private val copyRect = android.graphics.Rect()
    private var capturedKey: String? = null
    private var capturing = false
    /** Bitmaps a `PixelCopy` is writing into right now. HWUI's RenderThread writes the copy later, so recycling one
     * of these before its callback aborts the whole app ("cannot access an invalid/free'd bitmap"): they are only
     * dropped then, in [settle]. */
    private val inFlight = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<Bitmap, Boolean>())
    private val retired = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<Bitmap, Boolean>())
    private var released = false
    private var blurredFor = Pair(-1f, -1f)

    private val placement = Placement(this)
    private val placed = Matrix()
    private val drawnAt = Matrix()
    private var placedKnown = false
    private val inverse = Matrix()
    private val origin = IntArray(2)
    private val path = Path()
    private val rect = RectF()
    private val image = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val density = context.resources.displayMetrics.density
    /** The Liquid Glass pass where AGSL runs (Android 13+) and the props ask for a lens or a highlight. */
    private val liquid: Liquid? get() {
        if (android.os.Build.VERSION.SDK_INT < 33 || liquidFailed || (props.refraction <= 0f && props.highlight <= 0f)) return null
        return liquidPass ?: try { Liquid().also { liquidPass = it } } catch (e: Throwable) {
            // A shader the device's AGSL refuses: the flat glass, said once.
            liquidFailed = true; log("glass-view: no Liquid Glass pass on this device ($e); drawing flat glass"); null
        }
    }
    private var liquidPass: Liquid? = null
    private var liquidFailed = false

    /** Where [moved] last saw the view placed. Kept apart from what onDraw drew: a view placed but not drawn (in a
     * closed dialog) or drawing its fallback never sets [placedKnown], and comparing against that asked for a frame
     * on every frame, so the window never went idle. */
    private val seenAt = Matrix()
    private var seenKnown = false

    /** Each window frame: where Exact placed the view last; a new place draws the backdrop at its new offset. */
    private val moved = ViewTreeObserver.OnPreDrawListener {
        if ((blurred != null || props.card > 0f) && placement.read(placed) && (!seenKnown || placed != seenAt)) {
            seenAt.set(placed); seenKnown = true
            invalidate()
            // Frosted map glass that moved (a sheet dragged over the map): copy its new box soon, not on the still clock.
            if (props.surface && props.live > 0f && !released) { surfaceQuiet = 0; wake(); soon() }
        }
        true
    }

    // `live`: the copy kept fresh (see [liveStep]). The window drew since the last copy; the copies are taken into
    // scratch bitmaps, put together in `back`, and swapped with the shown one when they changed.
    private val main = Handler(Looper.getMainLooper())
    private var windowDrew = true
    private val drew = ViewTreeObserver.OnDrawListener {
        windowDrew = true
        // The window drew: something on the page may have changed; copy at the next tick (at most every `live` ms).
        // Not a wake of a parked clock: the glass's own redraw after a copy draws the window too.
        if (props.live > 0f && !liveScheduled && !released) scheduleLive(props.live.toLong().coerceAtLeast(8L))
    }
    private val liveTick = Runnable { liveScheduled = false; liveStep() }
    private var liveScheduled = false
    private var signature = 0L
    private var back: Bitmap? = null
    private var scratchWindow: Bitmap? = null
    private var scratchSurface: Bitmap? = null
    /** The view's own box in the copy's pixels: never read for the signature (its drawing changes as it is redrawn). */
    private val selfInCopy = android.graphics.Rect()

    init {
        setWillNotDraw(false)
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        isClickable = false
        isFocusable = false
    }

    fun set(next: GlassProps) {
        val before = props
        props = next
        wake()
        if (next.live > 0f) {
            // Live glass copies on its own clock; a pause (live 0) keeps the last copy.
            if (isAttachedToWindow) scheduleLive(0)
        } else if (before.live > 0f) {
            main.removeCallbacks(liveTick); liveScheduled = false
        } else if (isAttachedToWindow && next.snapshotKey != capturedKey) capture()
        else if (before.blur != next.blur || before.saturation != next.saturation) reblur()
        invalidate()
    }

    fun release() {
        released = true
        main.removeCallbacks(liveTick); liveScheduled = false
        if (blurred !== raw) retire(blurred)
        blurred = null
        retire(raw); raw = null
        retire(back); back = null
        retire(scratchWindow); scratchWindow = null
        retire(scratchSurface); scratchSurface = null
    }

    /** Recycles [b] now, or once the `PixelCopy` writing into it is done. */
    private fun retire(b: Bitmap?) {
        if (b == null || b.isRecycled) return
        if (b in inFlight) retired.add(b) else b.recycle()
    }

    /** A `PixelCopy` into [b] is done: false if the view was released or [b] retired meanwhile (then it is recycled
     * here and the copy is not used). */
    private fun settle(b: Bitmap): Boolean {
        inFlight.remove(b)
        if (retired.remove(b)) { b.recycle(); return false }
        return !released
    }

    /** Asks for a copy into [dest], noting it in flight; false if PixelCopy refused at once. */
    private fun request(dest: Bitmap, ask: () -> Unit): Boolean {
        if (dest.isRecycled) return false
        inFlight.add(dest)
        return try { ask(); true } catch (e: IllegalArgumentException) { inFlight.remove(dest); false }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        viewTreeObserver.addOnPreDrawListener(moved)
        viewTreeObserver.addOnDrawListener(drew)
        activity(context)?.window?.let { Touches.watch(it, this) }
        wake()
        if (props.live > 0f) scheduleLive(0)
        else if (raw == null || props.snapshotKey != capturedKey) capture()
    }

    override fun onDetachedFromWindow() {
        viewTreeObserver.removeOnPreDrawListener(moved)
        viewTreeObserver.removeOnDrawListener(drew)
        Touches.unwatch(this)
        main.removeCallbacks(liveTick); liveScheduled = false
        super.onDetachedFromWindow()
    }

    private fun scheduleLive(delay: Long) {
        if (liveScheduled) { if (delay > 0) return; main.removeCallbacks(liveTick) }
        liveScheduled = true
        main.postDelayed(liveTick, delay)
    }

    /**
     * Live glass ([LivePlan]): the window band is copied after a window frame that drew (the draw listener wakes
     * this), at most every `live` ms; a SurfaceView beneath (a native map, whose frames the window never hears of)
     * only where it shows through the window's copy, at most every 33 ms while it changes and down to twice a second
     * while it stands still. A copy that changed nothing outside the glass is dropped, so the glass is not redrawn,
     * and a page that stands still with nothing showing through costs no copies at all.
     */
    private fun liveStep() {
        if (!isAttachedToWindow || props.live <= 0f || released) return
        if (windowVisibility != VISIBLE) return
        if (props.surface) { surfaceStep(); return }
        val period = props.live.toLong().coerceAtLeast(8L)
        if (capturing) { scheduleLive(period); return }
        val window = activity(context)?.window
        val decor = window?.peekDecorView()
        val region = if (decor != null && decor.width > 0 && decor.height > 0) band(decor.width, decor.height) else null
        if (window == null || region == null) { scheduleLive(maxOf(period, 100L)); return }
        val surface = surfaceUnder(decor!!, region)
        val now = android.os.SystemClock.uptimeMillis()
        val gap = LivePlan.surfaceGap(period, surfaceQuiet)
        val copyWindow = LivePlan.copyWindow(windowDrew, windowCopied, region != lastRegion)
        val surfaceDue = now - surfaceAt >= gap
        if (copyWindow || LivePlan.copySurface(surface != null, surfaceShows, surfaceDue, surfaceCopied && surface?.second == lastPart)) {
            windowDrew = false
            copyLive(window, decor.width, decor.height, region, surface, copyWindow)
        }
        // Wake again for the SurfaceView's clock only while one shows through and has not stood still long enough to
        // park; the window's frames, a touch and the glass moving wake us themselves.
        if (surface != null && surfaceShows != false && !LivePlan.parked(surfaceQuiet, LivePlan.SURFACE_PARK, now - wokeAt)) scheduleLive(maxOf(1L, gap - (now - surfaceAt)).coerceAtMost(gap))
    }
    private var windowCopied = false
    private var surfaceShows: Boolean? = null
    private var surfaceAt = 0L
    private var surfaceQuiet = 0
    private val lastRegion = android.graphics.Rect()
    private var lastPart: android.graphics.Rect? = null

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        // Hidden (the app went to the background, another activity covers it): no copies until it shows again.
        if (visibility != VISIBLE) { main.removeCallbacks(liveTick); liveScheduled = false }
        else if (props.live > 0f && isAttachedToWindow) { windowDrew = true; wake(); scheduleLive(0) }
    }

    /** The rows around the glass on screen (a lens or a bar moves along, never far up or down), or null before Exact
     * has placed it. Also notes where the glass itself is in them. */
    private fun band(w: Int, h: Int): android.graphics.Rect? {
        if (!placement.read(placed)) return null
        (parent as? View)?.getLocationInWindow(origin)
        val r = RectF(0f, 0f, width.toFloat(), height.toFloat())
        Matrix(placed).apply { postTranslate(origin[0].toFloat(), origin[1].toFloat()) }.mapRect(r)
        val margin = 48f * density
        val top = (r.top - margin).toInt().coerceIn(0, h - 1)
        val bottom = (r.bottom + margin).toInt().coerceIn(top + 1, h)
        selfInCopy.set(r.left.toInt() - 2, r.top.toInt() - top - 2, r.right.toInt() + 2, r.bottom.toInt() - top + 2)
        return android.graphics.Rect(0, top, w, bottom)
    }

    /** The largest visible SurfaceView that reaches into [region] (window pixels), if any. */
    private fun surfaceUnder(root: View, region: android.graphics.Rect, screen: Boolean = false): Pair<android.view.SurfaceView, android.graphics.Rect>? {
        var best: Pair<android.view.SurfaceView, android.graphics.Rect>? = null
        var bestArea = 0
        val at = IntArray(2)
        fun walk(v: View) {
            if (v.visibility != VISIBLE || v === this) return
            if (v is android.view.SurfaceView && v.width > 0 && v.height > 0) {
                if (screen) v.getLocationOnScreen(at) else v.getLocationInWindow(at)
                val r = android.graphics.Rect(at[0], at[1], at[0] + v.width, at[1] + v.height)
                if (r.intersect(region) && r.width() * r.height() > bestArea) { bestArea = r.width() * r.height(); best = v to r }
            }
            if (v is android.view.ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        walk(root)
        return best
    }

    /** Copies [region] of the window at half size when [withWindow] (else the last copy stands), then the
     * SurfaceView beneath where it shows through the window's hole, and puts them together. */
    private fun copyLive(window: Window, w: Int, h: Int, region: android.graphics.Rect, surface: Pair<android.view.SurfaceView, android.graphics.Rect>?, withWindow: Boolean) {
        val f = 2
        val bw = (region.width() / f).coerceAtLeast(1); val bh = (region.height() / f).coerceAtLeast(1)
        val win = scratchWindow?.takeIf { it.width == bw && it.height == bh }
            ?: try { Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888) } catch (e: Throwable) { log("glass-view: no memory for the live copy: $e"); return }
                .also { retire(scratchWindow); scratchWindow = it; windowCopied = false }
        val part = surface?.second
        capturing = true
        val copySurface = copy@{
            val now = android.os.SystemClock.uptimeMillis()
            val due = now - surfaceAt >= LivePlan.surfaceGap(props.live.toLong().coerceAtLeast(8L), surfaceQuiet)
            if (surface == null || !LivePlan.copySurface(true, surfaceShows, due, surfaceCopied && part == lastPart)) {
                capturing = false
                if (windowCopied && isAttachedToWindow) compose(win, w, h, region, f, if (surfaceCopied && part == lastPart) part else null, false)
                return@copy
            }
            val (view, p) = surface
            val sw = (p.width() / f).coerceAtLeast(1); val sh = (p.height() / f).coerceAtLeast(1)
            val sb = scratchSurface?.takeIf { it.width == sw && it.height == sh }
                ?: Bitmap.createBitmap(sw, sh, Bitmap.Config.ARGB_8888).also { retire(scratchSurface); scratchSurface = it; surfaceCopied = false }
            val at = IntArray(2); view.getLocationInWindow(at)
            val src = android.graphics.Rect(p).apply { offset(-at[0], -at[1]) }
            surfaceAt = now
            val asked = request(sb) {
                PixelCopy.request(view, src, sb, { result ->
                    capturing = false
                    if (!settle(sb)) return@request
                    surfaceCopied = result == PixelCopy.SUCCESS
                    lastPart = android.graphics.Rect(p)
                    if (windowCopied && isAttachedToWindow) compose(win, w, h, region, f, if (surfaceCopied) p else null, true)
                }, main)
            }
            if (!asked) { capturing = false; surfaceCopied = false }
        }
        if (!withWindow) { copySurface(); return }
        val asked = !released && request(win) {
            PixelCopy.request(window, region, win, { result ->
                if (!settle(win)) { capturing = false; return@request }
                windowCopied = result == PixelCopy.SUCCESS
                if (!windowCopied || !isAttachedToWindow) { capturing = false; return@request }
                lastRegion.set(region)
                // Where the window is opaque over the SurfaceView (a sheet over the map), it does not show: no copy of it.
                surfaceShows = part?.let { q ->
                    LivePlan.holes((q.left - region.left) / f, (q.top - region.top) / f, (q.right - region.left) / f, (q.bottom - region.top) / f,
                        { x, y -> win.getPixel(x.coerceIn(0, win.width - 1), y.coerceIn(0, win.height - 1)) ushr 24 })
                }
                copySurface()
            }, main)
        }
        if (!asked) capturing = false
    }
    private var surfaceCopied = false
    private val composePaint = Paint(Paint.FILTER_BITMAP_FLAG)

    /** A finger went down or moved in the window ([Touches]): parked glass over a SurfaceView copies again, as the
     * map beneath may be about to move (a pan, a pinch, Locate). Glass that is not parked is left to its clock. */
    internal fun touched() {
        val sinceWake = android.os.SystemClock.uptimeMillis() - wokeAt
        wake()
        if (released || props.live <= 0f || !isAttachedToWindow || windowVisibility != VISIBLE) return
        if (!LivePlan.parked(surfaceQuiet, if (props.surface) LivePlan.MAP_PARK else LivePlan.SURFACE_PARK, sinceWake)) return
        surfaceQuiet = 0; soon()
    }

    /** When something last could have moved the map or the glass (a touch, a move, new props, a window frame). */
    private var wokeAt = 0L
    private fun wake() { wokeAt = android.os.SystemClock.uptimeMillis() }

    /** The next live tick within a frame, whatever tick was planned. */
    private fun soon() {
        if (released) return
        main.removeCallbacks(liveTick); liveScheduled = true
        main.postDelayed(liveTick, 16L)
    }

    /**
     * `surface`: frosted glass over a native map. Only the SurfaceView beneath the glass's box (and its refraction
     * band) is copied, already downscaled for the blur, so the copy is small and holds none of the window's drawing;
     * it is blurred here (a few thousand pixels) and drawn under the tint. Copies follow [LivePlan.surfaceGap]: every
     * 33 ms while the map changes, 250 then 500 ms once it is still, and at once when the glass moves. Away from a
     * SurfaceView the glass draws its fallback.
     */
    private fun surfaceStep() {
        val period = props.live.toLong().coerceAtLeast(8L)
        if (capturing) { scheduleLive(period); return }
        val decor = activity(context)?.window?.peekDecorView()
        if (decor == null || !placement.read(placed)) { scheduleLive(100L); return }
        (parent as? View)?.getLocationOnScreen(origin)
        val r = RectF(0f, 0f, width.toFloat(), height.toFloat())
        Matrix(placed).apply { postTranslate(origin[0].toFloat(), origin[1].toFloat()) }.mapRect(r)
        val m = (props.refraction + 4f) * density
        val region = android.graphics.Rect((r.left - m).toInt(), (r.top - m).toInt(), (r.right + m).toInt(), (r.bottom + m).toInt())
        val surface = surfaceUnder(decor, region, screen = true)
        if (surface == null) {
            if (raw != null) { retire(raw); raw = null; blurred = null; invalidate() }
            scheduleLive(LivePlan.SURFACE_IDLE_MS); return
        }
        val (view, part) = surface
        val f = maxOf(2, Blur.downscale(props.blur * density))
        val sw = (part.width() / f).coerceAtLeast(1); val sh = (part.height() / f).coerceAtLeast(1)
        val sb = scratchSurface?.takeIf { it.width == sw && it.height == sh && !it.isRecycled }
            ?: try { Bitmap.createBitmap(sw, sh, Bitmap.Config.ARGB_8888) } catch (e: Throwable) { log("glass-view: no memory for the map copy: $e"); scheduleLive(500L); return }
                .also { retire(scratchSurface); scratchSurface = it }
        val at = IntArray(2); view.getLocationOnScreen(at)
        val src = android.graphics.Rect(part).apply { offset(-at[0], -at[1]) }
        capturing = true
        surfaceAt = android.os.SystemClock.uptimeMillis()
        val asked = request(sb) {
            PixelCopy.request(view, src, sb, { result ->
                capturing = false
                if (!settle(sb)) return@request
                if (result == PixelCopy.SUCCESS && isAttachedToWindow) frost(sb, part, f)
                // A map that stood still long enough parks the glass: no copies until a touch, a move or a frame wakes it.
                val sinceWake = android.os.SystemClock.uptimeMillis() - wokeAt
                if (props.live > 0f && isAttachedToWindow && !LivePlan.parked(if (panning) 0 else surfaceQuiet, LivePlan.MAP_PARK, sinceWake))
                    scheduleLive(if (panning) LivePlan.panGap(panSamples) else LivePlan.mapGap(period, surfaceQuiet))
            }, main)
        }
        if (!asked) { capturing = false; scheduleLive(100L) }
    }

    /** The map's copy [sb] of [part] (window pixels, at 1/[f]) blurred and shown, unless it is the one shown. */
    /** The last map sample's signature, shown or not, and whether the map moved between the last two samples. */
    private var sampled = 0L
    private var panning = false
    /** Samples in a row that found the map moving: a map that never settles (a pulsing location dot, an animated
     * layer) is then sampled every [LivePlan.PAN_SLOW_MS], not every [LivePlan.PAN_SAMPLE_MS]. */
    private var panSamples = 0

    private fun frost(sb: Bitmap, part: android.graphics.Rect, f: Int) {
        var sig = 1125899906842597L
        val cols = 24; val rows = 8
        for (j in 0 until rows) for (i in 0 until cols) {
            sig = 31 * sig + sb.getPixel((sb.width - 1) * i / (cols - 1), (sb.height - 1) * j / (rows - 1))
        }
        if (raw != null && sig == signature && copyRect == part) { surfaceQuiet++; sampled = sig; return }
        // The map is moving under a glass that stays put (a pan): keep the frost shown and redraw nothing until two
        // samples in a row match (the pan settled), so a pan costs small readbacks, not a window frame per copy.
        val moving = raw != null && copyRect == part && sig != sampled
        sampled = sig
        if (moving) {
            panSamples++
            // A pan's first second: hold the frost shown. A map that keeps moving past it (a pulsing location dot, a
            // pan held for long) is frosted on each slow sample, so the glass never stays stale.
            if (panSamples < 8) { surfaceQuiet = 0; panning = true; return }
        } else panSamples = 0
        panning = panSamples >= 8
        surfaceQuiet = 0; signature = sig
        val w = sb.width; val h = sb.height
        val pixels = IntArray(w * h)
        sb.getPixels(pixels, 0, w, 0, 0, w, h)
        Blur.saturate(pixels, props.saturation)
        Blur.gaussian(pixels, w, h, props.blur * density / f)
        val out = back?.takeIf { it.width == w && it.height == h && it.isMutable && it !== raw && !it.isRecycled && it !in inFlight }
            ?: Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(pixels, 0, w, 0, 0, w, h)
        val shown = raw
        raw = out; blurred = out; blurredFor = Pair(props.blur, props.saturation)
        back = shown
        copyRect.set(part)
        invalidate()
    }

    private fun compose(win: Bitmap, w: Int, h: Int, region: android.graphics.Rect, f: Int, part: android.graphics.Rect?, surfaceTick: Boolean) {
        val out = back?.takeIf { it.width == win.width && it.height == win.height && it !== raw }
            ?: Bitmap.createBitmap(win.width, win.height, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        val sb = scratchSurface
        out.eraseColor(0)
        if (part != null && surfaceShows != false && sb != null) {
            rect.set((part.left - region.left) / f.toFloat(), (part.top - region.top) / f.toFloat(), (part.right - region.left) / f.toFloat(), (part.bottom - region.top) / f.toFloat())
            c.drawBitmap(sb, null, rect, composePaint)
            c.drawBitmap(win, 0f, 0f, composePaint)
        } else {
            c.drawBitmap(win, 0f, 0f, null)
        }
        val sig = signatureOf(out, f)
        if (raw != null && sig == signature && copyRect == region) {
            if (surfaceTick) surfaceQuiet++
            back = out; return
        }
        if (surfaceTick) surfaceQuiet = 0
        signature = sig
        val shown = raw
        raw = out; blurred = out; blurredFor = Pair(props.blur, props.saturation)
        back = shown
        windowW = w; windowH = h
        copyRect.set(region)
        invalidate()
    }

    /** A hash of a grid of the copy's pixels outside the glass itself. */
    private fun signatureOf(b: Bitmap, f: Int): Long {
        var s = 1125899906842597L
        val cols = 40; val rows = 8
        for (j in 0 until rows) for (i in 0 until cols) {
            val x = (b.width - 1) * i / (cols - 1); val y = (b.height - 1) * j / (rows - 1)
            if (selfInCopy.contains(x * f, y * f)) continue
            s = 31 * s + b.getPixel(x, y)
        }
        return s
    }

    // Declined: the sequence goes to what is around and above the glass (LLP 1133.008 D8).
    override fun dispatchTouchEvent(event: MotionEvent): Boolean = false
    override fun onTouchEvent(event: MotionEvent): Boolean = false

    /** Copies the window as it was last shown. Issued as the view arrives, which is before Exact draws the frame
     * holding it, so the copy is the screen without the sheet. */
    private fun capture() {
        if (capturing) return
        val window = activity(context)?.window ?: run { log("glass-view: no activity window to copy; drawing the fallback colour"); return }
        val decor = window.peekDecorView() ?: return
        val w = decor.width; val h = decor.height
        if (w <= 0 || h <= 0) { post { if (isAttachedToWindow) capture() }; return }
        // Clear glass (a lens) copies only the rows around it, at full size: a lens draws the copy sharp and small,
        // and copying the whole window for it each time it lifts would cost a frame.
        val region = android.graphics.Rect(0, 0, w, h)
        if (props.clear > 0f && placement.read(placed)) {
            (parent as? View)?.getLocationInWindow(origin)
            val r = RectF(0f, 0f, width.toFloat(), height.toFloat())
            Matrix(placed).apply { postTranslate(origin[0].toFloat(), origin[1].toFloat()) }.mapRect(r)
            val margin = 48f * density
            region.set(0, (r.top - margin).toInt().coerceIn(0, h - 1), w, (r.bottom + margin).toInt().coerceIn(1, h))
        }
        val f = if (props.clear > 0f) 1 else Blur.downscale(props.blur * density)
        val bitmap = try { Bitmap.createBitmap((region.width() / f).coerceAtLeast(1), (region.height() / f).coerceAtLeast(1), Bitmap.Config.ARGB_8888) }
        catch (e: Throwable) { log("glass-view: no memory for the window copy: $e"); return }
        val key = props.snapshotKey
        capturing = true
        inFlight.add(bitmap)
        try {
            PixelCopy.request(window, region, bitmap, { result ->
                capturing = false
                if (!settle(bitmap)) { bitmap.recycle(); return@request }
                if (result != PixelCopy.SUCCESS) {
                    bitmap.recycle()
                    log("glass-view: PixelCopy refused the window ($result); drawing the fallback colour")
                    return@request
                }
                if (blurred !== raw) blurred?.recycle()
                blurred = null
                raw?.recycle()
                raw = bitmap
                windowW = w; windowH = h
                copyRect.set(region)
                capturedKey = key
                blurredFor = Pair(-1f, -1f)
                reblur()
                invalidate()
            }, Handler(Looper.getMainLooper()))
        } catch (e: IllegalArgumentException) {
            // A window with no surface yet (it is being made): copy at the next frame.
            capturing = false
            inFlight.remove(bitmap)
            bitmap.recycle()
            post { if (isAttachedToWindow) capture() }
        }
    }

    /** The copy blurred and saturated as the props say, kept until they change. */
    private fun reblur() {
        val source = raw ?: return
        val want = Pair(props.blur, props.saturation)
        if (blurred != null && blurredFor == want) return
        // Nothing to blur or saturate (a lens): the copy itself, with no pass over its pixels on the main thread.
        if (props.blur <= 0f && props.saturation == 1f) {
            if (blurred !== source) blurred?.takeIf { it !== raw }?.recycle()
            blurred = source; blurredFor = want; return
        }
        val f = copyRect.width().toFloat() / source.width
        val w = source.width; val h = source.height
        val pixels = IntArray(w * h)
        source.getPixels(pixels, 0, w, 0, 0, w, h)
        Blur.saturate(pixels, props.saturation)
        Blur.gaussian(pixels, w, h, props.blur * density / f)
        val out = blurred?.takeIf { it !== raw && it.width == w && it.height == h && it.isMutable } ?: Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(pixels, 0, w, 0, 0, w, h)
        if (out !== blurred && blurred !== raw) blurred?.recycle()
        blurred = out
        blurredFor = want
    }

    /** How far a `card` glass has opened out (0-1, [Card.open]), from where Exact drew it this frame. */
    private fun cardOpen(): Float {
        if (props.card <= 0f || !placement.read(placed)) return 0f
        (parent as? View)?.getLocationOnScreen(origin)
        val top = FloatArray(2).also { Matrix(placed).apply { postTranslate(origin[0].toFloat(), origin[1].toFloat()) }.mapPoints(it) }[1]
        val root = rootView ?: return 0f
        val status = if (android.os.Build.VERSION.SDK_INT >= 30)
            root.rootWindowInsets?.getInsets(android.view.WindowInsets.Type.statusBars())?.top ?: 0
        else @Suppress("DEPRECATION") (root.rootWindowInsets?.systemWindowInsetTop ?: 0)
        return Card.open(top, status.toFloat(), root.height.toFloat())
    }

    override fun onDraw(canvas: Canvas) {
        val vw = width.toFloat(); val vh = height.toFloat()
        if (vw <= 0f || vh <= 0f) return
        // A floating card: in from the sides and the foot at rest, opening out with the sheet (props.card).
        val open = cardOpen()
        val side = props.card * (1f - open) * density
        val foot = (props.cardFoot + props.card) * (1f - open) * density
        val w = (vw - 2f * side).coerceAtLeast(1f); val h = (vh - foot).coerceAtLeast(1f)
        val look = if (props.card > 0f && props.tintOpen != null) props.copy(tint = Card.mix(props.tint, props.tintOpen!!, open)) else props
        canvas.save()
        canvas.translate(side, 0f)
        drawGlass(canvas, w, h, side, look)
        canvas.restore()
    }

    /** The glass in (0, 0, [w], [h]) of a canvas moved [shift] px right of the view's own origin. */
    private fun drawGlass(canvas: Canvas, w: Float, h: Float, shift: Float, props: GlassProps) {
        val radii = props.radii()
        path.rewind()
        rect.set(0f, 0f, w, h)
        val corners = FloatArray(8) { radii[it / 2] * density }
        path.addRoundRect(rect, corners, Path.Direction.CW)
        val backdrop = blurred
        val known = backdrop != null && placement.read(placed)
        canvas.save()
        canvas.clipPath(path)
        // Map glass: the fallback under the copy, for any part of the glass the map does not reach.
        if (props.surface && known) { fill.color = props.fallback; canvas.drawRect(0f, 0f, w, h, fill) }
        if (known && backdrop != null) {
            drawnAt.set(placed); placedKnown = true
            // Exact's placement is in its reader's coordinates; the copy is in the window's.
            if (props.surface) (parent as? View)?.getLocationOnScreen(origin) else (parent as? View)?.getLocationInWindow(origin)
            val toWindow = Matrix(placed).apply { postTranslate(origin[0].toFloat(), origin[1].toFloat()); preTranslate(shift, 0f) }
            val lens = liquid
            if (toWindow.invert(inverse) && lens != null && lens.draw(canvas, backdrop, inverse, copyRect, w, h, corners, props, density)) {
                // Android 13+: the lens and the light at the edge, in one AGSL pass (Liquid.kt).
            } else if (props.clear >= 1f) {
                // Clear glass without the lens pass (before Android 13): the live page shows under the tint; the rim
                // is drawn below.
                fill.color = props.tint
                canvas.drawRect(0f, 0f, w, h, fill)
            } else if (toWindow.invert(inverse)) {
                canvas.save()
                canvas.concat(inverse)
                rect.set(copyRect)
                canvas.drawBitmap(backdrop, null, rect, image)
                canvas.restore()
                if (props.dim > 0f) { fill.color = (Math.round(props.dim * 255f) shl 24); canvas.drawRect(0f, 0f, w, h, fill) }
                fill.color = props.tint
                canvas.drawRect(0f, 0f, w, h, fill)
            } else drawFallback(canvas, w, h)
        } else drawFallback(canvas, w, h)
        canvas.restore()
        if (props.rim != 0 && props.rimWidth > 0f) {
            val sw = props.rimWidth * density
            stroke.color = props.rim
            stroke.strokeWidth = sw
            rect.set(sw / 2, sw / 2, w - sw / 2, h - sw / 2)
            val inset = FloatArray(8) { (radii[it / 2] * density - sw / 2).coerceAtLeast(0f) }
            path.rewind()
            path.addRoundRect(rect, inset, Path.Direction.CW)
            canvas.drawPath(path, stroke)
        }
    }

    private fun drawFallback(canvas: Canvas, w: Float, h: Float) {
        placedKnown = false
        // Clear glass shows the page through it (under its tint) until its copy lands, never a solid stand-in.
        if (props.clear >= 1f) { fill.color = props.tint; canvas.drawRect(0f, 0f, w, h, fill); return }
        fill.color = props.fallback
        canvas.drawRect(0f, 0f, w, h, fill)
    }

    private fun activity(c: Context?): Activity? = when (c) {
        is Activity -> c
        is ContextWrapper -> activity(c.baseContext)
        else -> null
    }
}

/**
 * Where Exact drew [view], in its reader's coordinates: `dev.exact.canvas.Natives.transform(View, Matrix)`, the
 * placement Exact itself maps touches with. It is `internal` to Exact's canvas module, which Kotlin compiles to a
 * public method named `transform$<module>`, kept by the canvas's ProGuard rules; it is found by that shape once.
 * Absent (another Exact), [read] says false and the view draws its fallback colour.
 */
internal class Placement(private val view: View) {
    private var method: java.lang.reflect.Method? = null
    private var looked = false

    fun read(out: Matrix): Boolean {
        val host = view.parent ?: return false
        if (!looked) {
            looked = true
            method = host.javaClass.methods.firstOrNull {
                (it.name == "transform" || it.name.startsWith("transform$")) && it.returnType == Boolean::class.javaPrimitiveType &&
                    it.parameterTypes.size == 2 && it.parameterTypes[0] == View::class.java && it.parameterTypes[1] == Matrix::class.java
            }
        }
        val m = method ?: return false
        return try { m.invoke(host, view, out) as? Boolean ?: false } catch (_: Throwable) { false }
    }
}

/**
 * The touches of the windows live glass is in, for waking parked glass ([GlassView.touched]): a native map moves under
 * a finger without the window drawing, so a touch is the one sign the glass can hear before the map's frames change.
 * The window's callback (the activity) is wrapped once per window, every call passed on unchanged; the glass only
 * listens, it never takes a touch. Main thread only.
 */
internal object Touches {
    private val glasses = java.util.WeakHashMap<GlassView, Unit>()
    private val hooked = java.util.WeakHashMap<Window, Unit>()

    fun watch(window: Window, glass: GlassView) {
        glasses[glass] = Unit
        if (hooked.containsKey(window)) return
        val inner = window.callback ?: return
        hooked[window] = Unit
        window.callback = java.lang.reflect.Proxy.newProxyInstance(
            Window.Callback::class.java.classLoader, arrayOf(Window.Callback::class.java)
        ) { _, method, args ->
            if (method.name == "dispatchTouchEvent" && glasses.isNotEmpty()) {
                val event = args?.getOrNull(0) as? MotionEvent
                if (event != null && LivePlan.wakes(event.actionMasked)) for (g in glasses.keys.toList()) g.touched()
            }
            try {
                if (args == null) method.invoke(inner) else method.invoke(inner, *args)
            } catch (e: java.lang.reflect.InvocationTargetException) {
                throw e.targetException ?: e
            }
        } as Window.Callback
    }

    fun unwatch(glass: GlassView) { glasses.remove(glass) }
}
