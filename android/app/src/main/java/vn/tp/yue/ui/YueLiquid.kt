package vn.tp.yue.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Outline
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.webkit.WebView
import android.widget.FrameLayout
import java.util.WeakHashMap

/**
 * Real liquid glass.
 *
 * Whatever sits behind a glass surface (wallpaper, the web page...) is re-recorded into a
 * [RenderNode], blurred, and (Android 13+) run through an AGSL shader that bends the picture near
 * the rim and splits the colours slightly, like a thick glass lens. [YueGlass.panel] is drawn on
 * top for the thin tint, rim light and sheen.
 *
 * Android 12 / 12L get blur without refraction. Older phones, low-RAM phones and battery saver
 * fall back to plain [YueGlass] surfaces. If anything looks wrong on your phone, set [ENABLED]
 * to false and rebuild.
 */
object YueLiquid {
    const val ENABLED = true

    // Tuning knobs (dp). Blur 0 = perfectly sharp glass; larger = frosted.
    const val BLUR_DP = 1.5f
    const val REFRACT_DEPTH_DP = 20f
    const val REFRACT_STRENGTH_DP = 26f
    const val SATURATION = 1.08f

    private fun canUse(ctx: Context): Boolean =
        ENABLED && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && YueMotion.allowBlur(ctx)

    /** Floating bottom bar. */
    fun bar(host: View, ctx: Context, base: Int, radiusDp: Float, dark: Boolean): Drawable {
        if (!canUse(ctx)) {
            return YueGlass.panel(ctx, base, radiusDp, dark, if (dark) 0.80f else 0.86f)
        }
        return LiquidBackdropDrawable(
            host = host,
            overlay = YueGlass.clearPanel(ctx, base, radiusDp, dark, if (dark) 0.12f else 0.16f),
            staticGlass = YueGlass.panel(ctx, base, radiusDp, dark, if (dark) 0.80f else 0.86f),
            radius = YueTheme.dpF(ctx, radiusDp),
            density = ctx.resources.displayMetrics.density
        )
    }

    /** Cards that sit over a wallpaper (home page). */
    fun panel(host: View, ctx: Context, base: Int, radiusDp: Float, dark: Boolean, opacity: Float = 0.52f): Drawable {
        if (!canUse(ctx)) return YueGlass.panel(ctx, base, radiusDp, dark, opacity)
        return LiquidBackdropDrawable(
            host = host,
            overlay = YueGlass.clearPanel(ctx, base, radiusDp, dark, (opacity * 0.16f).coerceIn(0.04f, 0.14f)),
            staticGlass = YueGlass.panel(ctx, base, radiusDp, dark, opacity),
            radius = YueTheme.dpF(ctx, radiusDp),
            density = ctx.resources.displayMetrics.density
        )
    }

    /** Re-sync every glass surface on each scroll step of [scroller] so refraction follows the list. */
    fun trackScroll(scroller: View) {
        LiquidSync.bindScroll(scroller)
    }

    /** [panel] with a touch ripple (whole surface tappable). */
    fun ripplePanel(host: View, ctx: Context, base: Int, radiusDp: Float, dark: Boolean, opacity: Float = 0.58f): Drawable {
        val rippleColor = if (dark) 0x26FFFFFF else 0x16000000
        val mask = YueTheme.rounded(Color.WHITE, radiusDp, ctx)
        return RippleDrawable(
            ColorStateList.valueOf(rippleColor),
            panel(host, ctx, base, radiusDp, dark, opacity),
            mask
        )
    }
}

/**
 * One shared clock for every glass surface: when anything on screen redraws (scroll, page load,
 * animation) all glass surfaces refresh together a moment later, then once more to settle. Redraws
 * caused by the refresh itself are ignored, so an idle screen costs nothing.
 */
private object LiquidSync {
    private val handler = Handler(Looper.getMainLooper())
    private val targets = ArrayList<View>()
    private val observers = WeakHashMap<ViewTreeObserver, Boolean>()
    private var lastFire = 0L
    private var pending = false

    private val listener = ViewTreeObserver.OnDrawListener {
        if (SystemClock.uptimeMillis() - lastFire < 60L) return@OnDrawListener
        schedule()
    }

    private val settle = Runnable { fire() }

    private val run = Runnable {
        pending = false
        fire()
        handler.postDelayed(settle, 140L)
    }

    private fun schedule() {
        if (pending) return
        pending = true
        handler.postDelayed(run, 40L)
    }

    private fun fire() {
        lastFire = SystemClock.uptimeMillis()
        for (i in targets.indices.reversed()) targets[i].invalidate()
    }

    fun bindScroll(scroller: View) {
        scroller.viewTreeObserver.addOnScrollChangedListener {
            if (SystemClock.uptimeMillis() - lastFire >= 12L) fire()
        }
    }

    fun attach(host: View) {
        if (!targets.contains(host)) targets.add(host)
        val vto = host.viewTreeObserver
        if (vto.isAlive && !observers.containsKey(vto)) {
            observers[vto] = true
            vto.addOnDrawListener(listener)
        }
    }

    fun detach(host: View) {
        targets.remove(host)
    }
}

@SuppressLint("NewApi")
private class LiquidBackdropDrawable(
    private val host: View,
    private val overlay: Drawable,
    private val staticGlass: Drawable,
    private val radius: Float,
    private val density: Float
) : Drawable() {

    private val node = RenderNode("yue-liquid")
    private val clip = Path()
    private val loc = IntArray(2)
    private val srcLoc = IntArray(2)

    private var sources: List<View> = emptyList()
    private var backdropParent: ViewGroup? = null
    private var effectW = -1
    private var effectH = -1

    // While a web page is behind the glass we do NOT re-record the WebView into the RenderNode
    // (that was the cause of the flicker). Plain frosted glass is drawn instead.
    private var webBehind = false
    private var lastWebCheck = 0L

    private val attachListener = object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) {
            LiquidSync.attach(host)
        }

        override fun onViewDetachedFromWindow(v: View) {
            LiquidSync.detach(host)
        }
    }

    init {
        host.addOnAttachStateChangeListener(attachListener)
        if (host.isAttachedToWindow) LiquidSync.attach(host)
    }

    override fun onBoundsChange(bounds: Rect) {
        super.onBoundsChange(bounds)
        clip.reset()
        clip.addRoundRect(RectF(bounds), radius, radius, Path.Direction.CW)
        effectW = -1
        effectH = -1
        overlay.setBounds(bounds)
        staticGlass.setBounds(bounds)
    }

    override fun draw(canvas: Canvas) {
        val w = bounds.width()
        val h = bounds.height()
        if (w <= 0 || h <= 0) return
        if (canvas.isHardwareAccelerated && isWebBehind()) {
            staticGlass.draw(canvas)
            return
        }
        if (canvas.isHardwareAccelerated) {
            try {
                drawBackdrop(canvas, w, h)
            } catch (_: Throwable) {
                // Never let the glass break the screen; the overlay below still draws.
            }
        }
        overlay.draw(canvas)
    }

    private fun drawBackdrop(canvas: Canvas, w: Int, h: Int) {
        val list = resolveSources()
        if (list.isEmpty()) return

        host.getLocationInWindow(loc)
        if (w != effectW || h != effectH) rebuildEffect(w, h)

        node.setPosition(0, 0, w, h)
        val rec = node.beginRecording(w, h)
        try {
            val par = backdropParent
            val pbg = par?.background
            if (par != null && pbg != null && par.isAttachedToWindow) {
                par.getLocationInWindow(srcLoc)
                val sv = rec.save()
                rec.translate((srcLoc[0] - loc[0]).toFloat(), (srcLoc[1] - loc[1]).toFloat())
                pbg.setBounds(0, 0, par.width, par.height)
                pbg.draw(rec)
                rec.restoreToCount(sv)
            }
            for (s in list) {
                if (s.visibility != View.VISIBLE || !s.isAttachedToWindow) continue
                if (s.width <= 0 || s.height <= 0) continue
                s.getLocationInWindow(srcLoc)
                val save = rec.save()
                rec.translate((srcLoc[0] - loc[0]).toFloat(), (srcLoc[1] - loc[1]).toFloat())
                s.draw(rec)
                rec.restoreToCount(save)
            }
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
        val blurPx = (YueLiquid.BLUR_DP * density).coerceAtLeast(0.5f)
        val blur = RenderEffect.createBlurEffect(blurPx, blurPx, Shader.TileMode.CLAMP)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            node.setRenderEffect(LiquidShader.effect(blur, w, h, radius, density))
        } else {
            node.setRenderEffect(blur)
        }
    }

    /** True while a visible WebView sits behind this glass (a page is open, not the home page). */
    private fun isWebBehind(): Boolean {
        val now = SystemClock.uptimeMillis()
        if (now - lastWebCheck < 200L) return webBehind
        lastWebCheck = now
        val list = resolveSources()
        val now2 = list.any { containsLiveWeb(it, 0) }
        if (now2 != webBehind) {
            webBehind = now2
            invalidateSelf()
        }
        return webBehind
    }

    private fun containsLiveWeb(v: View, depth: Int): Boolean {
        if (v.visibility != View.VISIBLE) return false
        if (v is WebView) return true
        if (depth >= 6 || v !is ViewGroup) return false
        for (i in 0 until v.childCount) {
            if (containsLiveWeb(v.getChildAt(i), depth + 1)) return true
        }
        return false
    }

    /**
     * What sits behind the glass: every earlier sibling (wallpaper, scrim, the web page...) of the
     * ancestor that lives in the nearest FrameLayout with more than one child.
     */
    private fun resolveSources(): List<View> {
        if (sources.isNotEmpty() && sources.all { it.isAttachedToWindow }) return sources
        var v: View = host
        while (true) {
            val p = v.parent as? ViewGroup ?: return emptyList()
            if (p is FrameLayout && p.childCount >= 2) {
                val idx = p.indexOfChild(v)
                if (idx > 0) {
                    val list = ArrayList<View>(idx)
                    for (i in 0 until idx) list.add(p.getChildAt(i))
                    backdropParent = p
                    sources = list
                    return list
                }
            }
            v = p
        }
    }

    override fun setAlpha(alpha: Int) {
        overlay.alpha = alpha
        staticGlass.alpha = alpha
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
        staticGlass.colorFilter = colorFilter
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
        rs.setFloatUniform("depth", YueLiquid.REFRACT_DEPTH_DP * density)
        rs.setFloatUniform("strength", YueLiquid.REFRACT_STRENGTH_DP * density)
        rs.setFloatUniform("sat", YueLiquid.SATURATION)
        val refraction = RenderEffect.createRuntimeShaderEffect(rs, "content")
        return RenderEffect.createChainEffect(refraction, blur)
    }
}
