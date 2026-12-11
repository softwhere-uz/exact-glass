// exact-glass on Android: when live glass copies what is beneath it (GlassView's `live`), as plain decisions.
//
// Every copy is a `PixelCopy`, which HWUI's RenderThread serves between the app's frames: a readback of the window
// band and, over a native map, of the map's SurfaceView. Each one delays the next frame, and on a slow GPU (an
// emulator's, a busy phone's) a copy that runs every frame starves the frames and the input behind them until the
// system calls the app not responding. So the glass copies only what can have changed:
// - the window, after a window frame that drew (Exact's canvas, a sheet, a list), at most every `live` ms;
// - a SurfaceView only where it shows through the window's copy (the window holds a hole there; under an opaque
//   sheet it is hidden and costs nothing), at most every [SURFACE_MS] ms while it changes, slower once it is still;
// - nothing at all once the SurfaceView has stood still for a few seconds, or nothing woke the glass for
//   [LIVE_PARK_MS] (the glass parks): a native map's frames reach no listener, so the glass wakes on what moves a map,
//   a touch in the window (a pan, a pinch, a tap on Locate), the glass moving or new props; a window frame that drew
//   takes one copy without waking the clock (the glass's own redraw draws the window too).
//   A map left alone costs no copies however long it is shown, even one that never quite settles (a location dot
//   that pulses, which under the frost is a faint shimmer, cost two copies a second).
// Nothing here touches android.*, so test/kotlin checks it on a plain JVM.
package uz.softwhere.exactglass

object LivePlan {
    /** A SurfaceView is copied at most this often while it changes (30 a second): a moving map under the rim. */
    const val SURFACE_MS = 33L
    /** Gaps once its copies come back unchanged: three alike, then twenty alike (a map that starts to move again is followed within half a second). */
    const val SURFACE_STILL_MS = 250L
    const val SURFACE_IDLE_MS = 500L

    /** The gap before the next copy of a SurfaceView whose last [quiet] copies changed nothing. */
    fun surfaceGap(period: Long, quiet: Int): Long = when {
        quiet < 3 -> maxOf(period, SURFACE_MS)
        quiet < 20 -> SURFACE_STILL_MS
        else -> SURFACE_IDLE_MS
    }

    /** Frosted map glass (`surface`): the gap before its next copy of the map after [quiet] unchanged ones: `period` while
     * the map moves, then half a second, then a second (a map standing still under heavy frost needs no faster). */
    /** While a pan moves the map under still glass: how often the map is sampled to see whether it settled. */
    const val PAN_SAMPLE_MS = 120L
    const val PAN_SLOW_MS = 600L

    /** The gap before the next map sample while it keeps moving: [PAN_SAMPLE_MS] for a pan's first second, then
     * [PAN_SLOW_MS] (a map that never settles, such as a pulsing location dot, costs ~2 readbacks a second). */
    fun panGap(moving: Int): Long = if (moving < 8) PAN_SAMPLE_MS else PAN_SLOW_MS

    fun mapGap(period: Long, quiet: Int): Long = when {
        quiet < 3 -> period
        quiet < 20 -> 500L
        else -> 1000L
    }

    /** Unchanged copies in a row after which the glass over a SurfaceView parks (no copies until [wakes]): window glass
     * after 3 at 33 ms then 17 at 250 ms (~4.4 s still), frosted map glass after 3 at `period` then 9 at 500 ms
     * (~4.7 s still). */
    const val SURFACE_PARK = 20
    const val MAP_PARK = 12

    /** Nothing woke the glass for this long (no touch, move or props): it parks even if the map beneath
     * still changes. A fling or a camera animation after a touch ends well inside it. */
    const val LIVE_PARK_MS = 5000L

    /** Whether glass whose last [quiet] copies of the SurfaceView changed nothing ([park]: [SURFACE_PARK] or
     * [MAP_PARK]), or that nothing woke for [sinceWake] ms, has parked. */
    fun parked(quiet: Int, park: Int, sinceWake: Long = 0L): Boolean = quiet >= park || sinceWake >= LIVE_PARK_MS

    /** Whether a pointer event in the window wakes parked glass: a finger going down or moving (a pan, a pinch, a fling
     * starts), never its lifting or a hover, which move no map. [action] is `MotionEvent.getActionMasked()`. */
    fun wakes(action: Int): Boolean = action == ACTION_DOWN || action == ACTION_MOVE || action == ACTION_POINTER_DOWN

    // MotionEvent's action codes (android.view.MotionEvent), so the plan stays testable on a plain JVM.
    const val ACTION_DOWN = 0
    const val ACTION_UP = 1
    const val ACTION_MOVE = 2
    const val ACTION_CANCEL = 3
    const val ACTION_POINTER_DOWN = 5
    const val ACTION_HOVER_MOVE = 7

    /** The window band is copied again when the window drew since, the band moved, or there is no copy yet. */
    fun copyWindow(windowDrew: Boolean, haveCopy: Boolean, bandMoved: Boolean): Boolean = windowDrew || !haveCopy || bandMoved

    /** The SurfaceView beneath is copied when it shows through the window's copy and its gap has passed (or there is
     * no copy of it yet). [shows] null: not known yet (no window copy), counted as showing. */
    fun copySurface(under: Boolean, shows: Boolean?, due: Boolean, haveCopy: Boolean): Boolean =
        under && shows != false && (due || !haveCopy)

    /**
     * Whether the window's copy has a hole (a pixel not opaque) in the part ([left], [top], [right], [bottom], copy
     * pixels) where the SurfaceView lies: where the window is opaque over it (a sheet), the SurfaceView does not
     * show. A grid of [cols] × [rows] samples; [alphaAt] reads a pixel's alpha.
     */
    fun holes(left: Int, top: Int, right: Int, bottom: Int, alphaAt: (Int, Int) -> Int, cols: Int = 24, rows: Int = 6): Boolean {
        if (right <= left || bottom <= top) return false
        for (j in 0 until rows) for (i in 0 until cols) {
            val x = left + (right - 1 - left) * i / (cols - 1).coerceAtLeast(1)
            val y = top + (bottom - 1 - top) * j / (rows - 1).coerceAtLeast(1)
            if (alphaAt(x, y) < 250) return true
        }
        return false
    }
}
