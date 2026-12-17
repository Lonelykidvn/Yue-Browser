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
import kotlin.math.abs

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

    // Live glass over a running web page (Android 13+). Instead of re-drawing the WebView into a
    // second layer (which flickered), the page container itself refracts the pixels under the bar.
    // Set to false to fall back to plain frosted glass while a page is open.
    const val LIVE_WEB_GLASS = true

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

    /** Full-width bar docked to a screen edge (top or bottom toolbar of the non-floating layouts). */
    fun slot(host: View, ctx: Context, base: Int, dark: Boolean, atTop: Boolean): Drawable {
        val staticBar = YueBarGlass.surface(ctx, base, dark, !atTop, if (dark) 0.80f else 0.88f)
        if (!canUse(ctx)) return staticBar
        return LiquidBackdropDrawable(
            host = host,
            overlay = YueBarGlass.surface(ctx, base, dark, !atTop, if (dark) 0.16f else 0.24f),
            staticGlass = staticBar,
            radius = 0f,
            density = ctx.resources.displayMetrics.density,
            liveWeb = false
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

/** One glass surface at a time may own the refraction effect of a given page container. */
private val liveOwners = WeakHashMap<View, Any>()

@SuppressLint("NewApi")
private class LiquidBackdropDrawable(
    private val host: View,
    private val overlay: Drawable,
    private val staticGlass: Drawable,
    private val radius: Float,
    private val density: Float,
    private val liveWeb: Boolean = true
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
    private var webSource: View? = null

    private val liveOk = YueLiquid.LIVE_WEB_GLASS && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
    private var liveTarget: View? = null
    private val liveRect = FloatArray(6) { -1f }
    private var lastLiveApply = 0L

    private val preDraw = ViewTreeObserver.OnPreDrawListener {
        if (webBehind && liveOk) syncLiveWeb(false)
        true
    }

    private val attachListener = object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) {
            LiquidSync.attach(host)
            if (host.viewTreeObserver.isAlive) host.viewTreeObserver.addOnPreDrawListener(preDraw)
        }

        override fun onViewDetachedFromWindow(v: View) {
            LiquidSync.detach(host)
            if (host.viewTreeObserver.isAlive) host.viewTreeObserver.removeOnPreDrawListener(preDraw)
            releaseLiveWeb()
        }
    }

    init {
        host.addOnAttachStateChangeListener(attachListener)
        if (host.isAttachedToWindow) {
            LiquidSync.attach(host)
            if (host.viewTreeObserver.isAlive) host.viewTreeObserver.addOnPreDrawListener(preDraw)
        }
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
            if (liveWeb && liveOk && claimLive()) {
                syncLiveWeb(true)
                overlay.draw(canvas) // tint, rim light and sheen; the page itself does the refraction
            } else {
                staticGlass.draw(canvas)
            }
            return
        }
        if (liveTarget != null) releaseLiveWeb()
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
        webSource = list.firstOrNull { containsLiveWeb(it, 0) }
        val now2 = webSource != null
        if (now2 != webBehind) {
            webBehind = now2
            if (!now2) releaseLiveWeb()
            invalidateSelf()
        }
        return webBehind
    }

    private fun claimLive(): Boolean {
        val t = webSource ?: return false
        val owner = liveOwners[t]
        if (owner != null && owner !== this) return false
        liveOwners[t] = this
        return true
    }

    /** Point the page container's refraction at wherever this glass currently is. */
    private fun syncLiveWeb(force: Boolean) {
        val t = webSource ?: return
        if (!t.isAttachedToWindow || !host.isAttachedToWindow) return
        if (host.visibility != View.VISIBLE || host.alpha <= 0.02f) {
            releaseLiveWeb()
            return
        }
        val b = bounds
        if (b.width() <= 0 || b.height() <= 0 || t.width <= 0 || t.height <= 0) return
        if (liveOwners[t] !== this) return
        host.getLocationInWindow(loc)
        t.getLocationInWindow(srcLoc)
        val ox = (loc[0] - srcLoc[0] + b.left).toFloat()
        val oy = (loc[1] - srcLoc[1] + b.top).toFloat()
        val w = b.width().toFloat()
        val h = b.height().toFloat()
        val cw = t.width.toFloat()
        val ch = t.height.toFloat()
        val r = liveRect
        val now = SystemClock.uptimeMillis()
        val same = liveTarget === t && abs(r[0] - ox) < 0.5f && abs(r[1] - oy) < 0.5f &&
            abs(r[2] - w) < 0.5f && abs(r[3] - h) < 0.5f && abs(r[4] - cw) < 0.5f && abs(r[5] - ch) < 0.5f
        // Something else (a sheet animation) may have replaced the container's effect: re-assert now and then.
        if (same && !(force && now - lastLiveApply > 1000L)) return
        r[0] = ox; r[1] = oy; r[2] = w; r[3] = h; r[4] = cw; r[5] = ch
        liveTarget = t
        lastLiveApply = now
        t.setRenderEffect(LiveWebShader.effect(ox, oy, w, h, cw, ch, radius, density))
    }

    private fun releaseLiveWeb() {
        val t = liveTarget
        if (t != null) {
            if (liveOwners[t] === this) {
                liveOwners.remove(t)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) t.setRenderEffect(null)
            }
        }
        liveTarget = null
        liveRect.fill(-1f)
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

/**
 * Refracts the page container's own pixels inside the glass rectangle (no second copy of the
 * WebView is ever drawn). Outside the rectangle the page passes through untouched.
 */
@SuppressLint("NewApi")
private object LiveWebShader {
    private const val AGSL = """
uniform shader content;
uniform float2 origin;
uniform float2 size;
uniform float2 bounds;
uniform float radius;
uniform float depth;
uniform float strength;
uniform float sat;
uniform float blur;

float sdRR(float2 p, float2 hb, float r) {
    float2 q = abs(p) - hb + float2(r);
    return min(max(q.x, q.y), 0.0) + length(max(q, float2(0.0))) - r;
}

half4 tap(float2 p) {
    return content.eval(clamp(p, float2(0.5), bounds - float2(0.5)));
}

half4 soft(float2 p) {
    half4 c = tap(p);
    c += tap(p + float2(blur, blur));
    c += tap(p + float2(-blur, blur));
    c += tap(p + float2(blur, -blur));
    c += tap(p + float2(-blur, -blur));
    return c * 0.2;
}

half4 main(float2 frag) {
    float2 hb = size * 0.5;
    float2 p = frag - origin - hb;
    float d = sdRR(p, hb, radius);
    if (d > 0.5) {
        return content.eval(frag);
    }
    float aa = clamp(0.5 - d, 0.0, 1.0);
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
    half4 cr = soft(frag + off);
    half4 cg = soft(frag + off * 1.15);
    half4 cb = soft(frag + off * 1.3);
    half3 col = half3(cr.r, cg.g, cb.b);
    half l = dot(col, half3(0.299, 0.587, 0.114));
    col = mix(half3(l), col, half(sat));
    return mix(content.eval(frag), half4(col, 1.0), half(aa));
}
"""

    fun effect(ox: Float, oy: Float, w: Float, h: Float, cw: Float, ch: Float, radius: Float, density: Float): RenderEffect {
        val rs = RuntimeShader(AGSL)
        rs.setFloatUniform("origin", ox, oy)
        rs.setFloatUniform("size", w, h)
        rs.setFloatUniform("bounds", cw, ch)
        rs.setFloatUniform("radius", radius)
        rs.setFloatUniform("depth", YueLiquid.REFRACT_DEPTH_DP * density)
        rs.setFloatUniform("strength", YueLiquid.REFRACT_STRENGTH_DP * density)
        rs.setFloatUniform("sat", YueLiquid.SATURATION)
        rs.setFloatUniform("blur", YueLiquid.BLUR_DP * density)
        return RenderEffect.createRuntimeShaderEffect(rs, "content")
    }
}
