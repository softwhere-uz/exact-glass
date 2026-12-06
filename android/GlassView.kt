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

    /** Each window frame: where Exact placed the view last; a new place draws the backdrop at its new offset. */
    private val moved = ViewTreeObserver.OnPreDrawListener {
        if (blurred != null && placement.read(placed) && (!placedKnown || placed != drawnAt)) invalidate()
        true
    }

    init {
        setWillNotDraw(false)
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        isClickable = false
        isFocusable = false
    }

    fun set(next: GlassProps) {
        val before = props
        props = next
        if (isAttachedToWindow && next.snapshotKey != capturedKey) capture()
        else if (before.blur != next.blur || before.saturation != next.saturation) reblur()
        invalidate()
    }

    fun release() {
        if (blurred !== raw) blurred?.recycle()
        blurred = null
        raw?.recycle(); raw = null
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        viewTreeObserver.addOnPreDrawListener(moved)
        if (raw == null || props.snapshotKey != capturedKey) capture()
    }

    override fun onDetachedFromWindow() {
        viewTreeObserver.removeOnPreDrawListener(moved)
        super.onDetachedFromWindow()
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
        try {
            PixelCopy.request(window, region, bitmap, { result ->
                capturing = false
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

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val radii = props.radii()
        path.rewind()
        rect.set(0f, 0f, w, h)
        val corners = FloatArray(8) { radii[it / 2] * density }
        path.addRoundRect(rect, corners, Path.Direction.CW)
        val backdrop = blurred
        val known = backdrop != null && placement.read(placed)
        canvas.save()
        canvas.clipPath(path)
        if (known && backdrop != null) {
            drawnAt.set(placed); placedKnown = true
            // Exact's placement is in its reader's coordinates; the copy is in the window's.
            (parent as? View)?.getLocationInWindow(origin)
            val toWindow = Matrix(placed).apply { postTranslate(origin[0].toFloat(), origin[1].toFloat()) }
            val lens = liquid
            if (toWindow.invert(inverse) && lens != null && lens.draw(canvas, backdrop, inverse, copyRect, w, h, corners, props, density)) {
                // Android 13+: the lens and the light at the edge, in one AGSL pass (Liquid.kt).
            } else if (props.clear >= 1f) {
                // Clear glass without the lens pass (before Android 13): the live page shows; the rim is drawn below.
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
        // Clear glass shows the page through it until its copy lands, never a solid stand-in.
        if (props.clear >= 1f) return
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
