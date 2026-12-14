package vn.tp.yue.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Outline
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.os.Build
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.FrameLayout

/**
 * Real liquid glass for the floating bottom bar.
 *
 * The page that sits behind the bar is re-recorded into a [RenderNode], blurred, and (Android 13+)
 * run through an AGSL shader that bends the picture near the rim and splits the colours slightly,
 * like a thick glass lens. [YueGlass.panel] is drawn on top for the tint, rim light and sheen.
 *
 * Android 12 / 12L get blur without refraction. Older phones, low-RAM phones and battery saver
 * fall back to the plain [YueGlass.panel] look. If anything looks wrong on your phone, set
 * [ENABLED] to false and rebuild.
 */
object YueLiquid {
    const val ENABLED = true

    fun bar(host: View, ctx: Context, base: Int, radiusDp: Float, dark: Boolean): Drawable {
        val canUse = ENABLED &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            YueMotion.allowBlur(ctx)
        if (!canUse) {
            return YueGlass.panel(ctx, base, radiusDp, dark, if (dark) 0.80f else 0.86f)
        }
        val overlay = YueGlass.panel(ctx, base, radiusDp, dark, if (dark) 0.30f else 0.40f)
        return LiquidBackdropDrawable(
            host = host,
            overlay = overlay,
            radius = YueTheme.dpF(ctx, radiusDp),
            density = ctx.resources.displayMetrics.density
        )
    }
}

@SuppressLint("NewApi")
private class LiquidBackdropDrawable(
    private val host: View,
    private val overlay: Drawable,
    private val radius: Float,
    private val density: Float
) : Drawable() {

    private val node = RenderNode("yue-liquid")
    private val clip = Path()
    private val loc = IntArray(2)
    private val srcLoc = IntArray(2)

    private var source: View? = null
    private var effectW = -1
    private var effectH = -1
    private var expectOwnDraw = false
    private var pending = false
    private var observer: ViewTreeObserver? = null

    private val settle = Runnable {
        expectOwnDraw = true
        host.invalidate()
    }

    private val refresh = Runnable {
        pending = false
        expectOwnDraw = true
        host.invalidate()
        // One settling redraw so the glass never stays one step behind the page.
        host.postDelayed(settle, 120L)
    }

    private val drawListener = ViewTreeObserver.OnDrawListener {
        if (expectOwnDraw) {
            expectOwnDraw = false
            return@OnDrawListener
        }
        if (!pending) {
            pending = true
            host.postDelayed(refresh, 40L)
        }
    }

    private val attachListener = object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) {
            registerObserver()
        }

        override fun onViewDetachedFromWindow(v: View) {
            unregisterObserver()
            host.removeCallbacks(refresh)
            host.removeCallbacks(settle)
            pending = false
        }
    }

    init {
        host.addOnAttachStateChangeListener(attachListener)
        if (host.isAttachedToWindow) registerObserver()
    }

    private fun registerObserver() {
        unregisterObserver()
        val vto = host.viewTreeObserver
        if (vto.isAlive) {
            vto.addOnDrawListener(drawListener)
            observer = vto
        }
    }

    private fun unregisterObserver() {
        val vto = observer
        if (vto != null && vto.isAlive) vto.removeOnDrawListener(drawListener)
        observer = null
    }

    override fun onBoundsChange(bounds: android.graphics.Rect) {
        super.onBoundsChange(bounds)
        clip.reset()
        clip.addRoundRect(RectF(bounds), radius, radius, Path.Direction.CW)
        effectW = -1
        effectH = -1
        overlay.setBounds(bounds)
    }

    override fun draw(canvas: Canvas) {
        val w = bounds.width()
        val h = bounds.height()
        if (w <= 0 || h <= 0) return
        if (canvas.isHardwareAccelerated) {
            try {
                drawBackdrop(canvas, w, h)
            } catch (_: Throwable) {
                // Never let the glass break the toolbar; the overlay below still draws.
            }
        }
        overlay.draw(canvas)
    }

    private fun drawBackdrop(canvas: Canvas, w: Int, h: Int) {
        val src = resolveSource() ?: return
        if (!src.isAttachedToWindow || src.width <= 0 || src.height <= 0) return

        host.getLocationInWindow(loc)
        src.getLocationInWindow(srcLoc)
        val dx = (loc[0] - srcLoc[0]).toFloat()
        val dy = (loc[1] - srcLoc[1]).toFloat()

        if (w != effectW || h != effectH) rebuildEffect(w, h)

        node.setPosition(0, 0, w, h)
        val rec = node.beginRecording(w, h)
        try {
            rec.translate(-dx, -dy)
            src.draw(rec)
        } finally {
            node.endRecording()
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            canvas.drawRenderNode(node)
        } else {
            val save = canvas.save()
            canvas.clipPath(clip)
            canvas.drawRenderNode(node)
            canvas.restoreToCount(save)
        }
    }

    private fun rebuildEffect(w: Int, h: Int) {
        effectW = w
        effectH = h
        val blurPx = 9f * density
        val blur = RenderEffect.createBlurEffect(blurPx, blurPx, Shader.TileMode.CLAMP)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            node.setRenderEffect(LiquidShader.effect(blur, w, h, radius, density))
        } else {
            node.setRenderEffect(blur)
        }
    }

    /** The page behind the bar is the first child of the frame that holds the bar's slot. */
    private fun resolveSource(): View? {
        source?.let { if (it.isAttachedToWindow) return it }
        var v: View = host
        while (true) {
            val p = v.parent as? ViewGroup ?: return null
            if (p is FrameLayout && p.childCount >= 2) {
                val first = p.getChildAt(0)
                if (first !== v) {
                    source = first
                    return first
                }
            }
            v = p
        }
    }

    override fun setAlpha(alpha: Int) {
        overlay.alpha = alpha
        node.setAlpha(alpha / 255f)
        invalidateSelf()
    }

    override fun getAlpha(): Int = overlay.alpha

    override fun getOutline(outline: Outline) {
        outline.setRoundRect(bounds, radius)
        outline.alpha = 0.9f
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        overlay.colorFilter = colorFilter
        invalidateSelf()
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

@SuppressLint("NewApi")
private object LiquidShader {
    private const val AGSL = """
uniform shader content;
uniform float2 size;
uniform float radius;
uniform float depth;
uniform float strength;
uniform float sat;

float sdRR(float2 p, float2 hb, float r) {
    float2 q = abs(p) - hb + float2(r);
    return min(max(q.x, q.y), 0.0) + length(max(q, float2(0.0))) - r;
}

half4 main(float2 frag) {
    float2 hb = size * 0.5;
    float2 p = frag - hb;
    float d = sdRR(p, hb, radius);
    float aa = clamp(0.5 - d, 0.0, 1.0);
    if (aa <= 0.0) {
        return half4(0.0);
    }
    float2 ex = float2(1.0, 0.0);
    float2 ey = float2(0.0, 1.0);
    float2 g = float2(
        sdRR(p + ex, hb, radius) - sdRR(p - ex, hb, radius),
        sdRR(p + ey, hb, radius) - sdRR(p - ey, hb, radius));
    float gl = max(length(g), 0.0001);
    float2 n = g / gl;
    float t = clamp(-d / depth, 0.0, 1.0);
    float bend = pow(1.0 - t, 2.5);
    float2 off = -n * bend * strength;
    half4 cr = content.eval(frag + off);
    half4 cg = content.eval(frag + off * 1.15);
    half4 cb = content.eval(frag + off * 1.3);
    half3 col = half3(cr.r, cg.g, cb.b);
    half a = (cr.a + cg.a + cb.a) / 3.0;
    half l = dot(col, half3(0.299, 0.587, 0.114));
    col = mix(half3(l), col, half(sat));
    return half4(col, a) * half(aa);
}
"""

    fun effect(blur: RenderEffect, w: Int, h: Int, radius: Float, density: Float): RenderEffect {
        val rs = RuntimeShader(AGSL)
        rs.setFloatUniform("size", w.toFloat(), h.toFloat())
        rs.setFloatUniform("radius", radius)
        rs.setFloatUniform("depth", 16f * density)
        rs.setFloatUniform("strength", 20f * density)
        rs.setFloatUniform("sat", 1.35f)
        val refraction = RenderEffect.createRuntimeShaderEffect(rs, "content")
        return RenderEffect.createChainEffect(refraction, blur)
    }
}
