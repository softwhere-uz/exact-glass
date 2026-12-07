// exact-glass on Android 13 and later: the Liquid Glass pass. One AGSL RuntimeShader draws the blurred copy of
// what is beneath through a lens at the glass's rounded edge, then the dim, the tint and the light the edge catches.
//
// The lens: within `refraction` dp of the edge (by the rounded rectangle's signed distance), each pixel samples the
// backdrop pulled in along the edge's normal, by up to half that band and more the nearer the edge, as a thick pane
// bends what lies under its rim; deeper in, the glass is flat and samples straight down. The light: a highlight
// along the edge, brightest where the edge faces the top left, and a fainter one opposite, as iOS 26's glass shows.
// `magnify` samples the copy scaled about the glass's centre (a lifted lens), and `clear` fades the copy out past the
// band, so a lens over live content shows that content through its middle and bends only its rim.
// Written here from the geometry; no shader code is borrowed. Before Android 13 (no RuntimeShader), or with both
// props 0, GlassView draws the flat frosted glass instead.
package uz.softwhere.exactglass

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.graphics.Shader


@android.annotation.TargetApi(33)
internal class Liquid {
    private val shader = RuntimeShader(SOURCE)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val local = Matrix()
    private var bound: Bitmap? = null
    private var backdropShader: BitmapShader? = null

    /** Draws the glass into (0, 0, [w], [h]), already clipped to its shape; false if it cannot. */
    fun draw(canvas: Canvas, backdrop: Bitmap, windowToLocal: Matrix, copy: android.graphics.Rect, w: Float, h: Float,
             corners: FloatArray, props: GlassProps, density: Float): Boolean {
        if (backdrop.isRecycled) return false
        val source = backdropShader?.takeIf { bound === backdrop }
            ?: BitmapShader(backdrop, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).also {
                it.filterMode = BitmapShader.FILTER_MODE_LINEAR
                backdropShader = it; bound = backdrop
            }
        // The copy's pixels to the window's (it may be smaller, and only a band of rows), then the window's to this view's.
        local.set(windowToLocal)
        local.preTranslate(copy.left.toFloat(), copy.top.toFloat())
        local.preScale(copy.width().toFloat() / backdrop.width, copy.height().toFloat() / backdrop.height)
        source.setLocalMatrix(local)
        shader.setInputShader("backdrop", source)
        shader.setFloatUniform("size", w, h)
        // Corners: top-left, top-right, bottom-right, bottom-left (each pair of the 8 radii is x, y; x is taken).
        shader.setFloatUniform("radii", corners[0], corners[2], corners[4], corners[6])
        shader.setFloatUniform("band", (props.refraction * density).coerceAtLeast(0.001f))
        shader.setFloatUniform("bend", if (props.refraction > 0f) 0.5f else 0f)
        shader.setFloatUniform("highlight", props.highlight)
        shader.setFloatUniform("dim", props.dim)
        shader.setFloatUniform("magnify", props.magnify)
        shader.setFloatUniform("clear", props.clear)
        // Outside: the rim mirrors what lies from 1.5 dp to 1.5 dp + 2.2 bands beyond the edge, and the light is a thin
        // line (2 dp) at the edge rather than the whole band.
        shader.setFloatUniform("outside", if (props.outside) 1f else 0f)
        shader.setFloatUniform("gap", 1.5f * density)
        shader.setFloatUniform("span", 1.2f)
        shader.setFloatUniform("shine", if (props.outside) (2f * density).coerceAtMost(props.refraction * density).coerceAtLeast(0.001f) else (props.refraction * density).coerceAtLeast(0.001f))
        val t = props.tint
        shader.setFloatUniform("tint", ((t shr 16) and 0xFF) / 255f, ((t shr 8) and 0xFF) / 255f, (t and 0xFF) / 255f, (t ushr 24) / 255f)
        paint.shader = shader
        canvas.drawRect(0f, 0f, w, h, paint)
        return true
    }

    companion object {
        const val SOURCE = """
uniform shader backdrop;
uniform float2 size;
uniform float4 radii;
uniform float band;
uniform float bend;
uniform float highlight;
uniform float dim;
uniform float4 tint;
uniform float magnify;
uniform float clear;
uniform float outside;
uniform float gap;
uniform float span;
uniform float shine;

// Signed distance to the rounded rectangle (negative inside), p from its centre, y down.
float box(float2 p) {
    float2 hs = size * 0.5;
    float r = p.x > 0.0 ? (p.y > 0.0 ? radii.z : radii.y) : (p.y > 0.0 ? radii.w : radii.x);
    r = min(r, min(hs.x, hs.y));
    float2 q = abs(p) - hs + r;
    return min(max(q.x, q.y), 0.0) + length(max(q, 0.0)) - r;
}

half4 main(float2 at) {
    float2 p = at - size * 0.5;
    float d = box(p);
    // The edge's outward normal, from the distance's slope.
    float e = 0.75;
    float2 n = float2(box(p + float2(e, 0.0)) - box(p - float2(e, 0.0)), box(p + float2(0.0, e)) - box(p - float2(0.0, e)));
    float len = length(n);
    n = len > 0.0001 ? n / len : float2(0.0, -1.0);
    // 1 at the edge, 0 a band in.
    float rim = clamp(1.0 + d / band, 0.0, 1.0);
    float2 from;
    if (outside > 0.5) {
        // What lies beyond the edge, mirrored in: the edge shows what is just past it (gap), each point deeper in what
        // lies (1 + span) times as far out, as a pane's rounded edge reflects and bends what is around it (iOS 26's
        // tab bar shows the rows above and below it upside down in its rim).
        from = at + n * (gap + max(-d, 0.0) * (1.0 + span));
    } else {
        float pull = bend * band * rim * rim;
        // A lens magnifies what it is lifted over, about its centre.
        from = size * 0.5 + ((at - n * pull) - size * 0.5) / magnify;
    }
    half4 c = backdrop.eval(from);
    c.rgb = c.rgb * (1.0 - dim);
    c.rgb = mix(c.rgb, half3(tint.rgb), tint.a);
    // The light: brightest where the edge faces the top left, fainter opposite, within `shine` of the edge.
    float glint = clamp(1.0 + d / shine, 0.0, 1.0);
    float lit = pow(glint, outside > 0.5 ? 1.5 : 3.0) * highlight;
    float face = max(dot(n, normalize(float2(-0.55, -0.85))), 0.0);
    float back = max(dot(n, normalize(float2(0.55, 0.85))), 0.0) * (outside > 0.5 ? 0.5 : 0.35);
    // An outside rim (a bar) is a thin line all round, as iOS 26's: a floor of light everywhere along it.
    float light = lit * ((outside > 0.5 ? 0.3 : 0.0) + face + back);
    // Clear glass: past the band the copy fades out and the live page shows through, under the tint alone.
    float a = 1.0 - clear * (1.0 - smoothstep(0.0, 0.35, rim));
    half3 rgb = c.rgb * a + half3(tint.rgb) * tint.a * (1.0 - a);
    float alpha = a + tint.a * (1.0 - a);
    rgb = min(rgb + half3(light), half3(1.0));
    alpha = max(alpha, min(1.0, light * 2.0));
    return half4(rgb, alpha);
}
"""
    }
}
