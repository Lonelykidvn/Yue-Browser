package vn.tp.yue.ui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.graphics.drawable.RippleDrawable

/**
 * Liquid-glass surfaces drawn with gradients only (no bitmaps, no extra permissions):
 * a translucent tinted fill, a bright rim that lights up the opposite corners and fades in the
 * middle, a lens-shaped specular highlight under the top edge, a soft bounce light along the
 * bottom edge and a faint inner glow that gives the glass some thickness.
 * Bottom sheets float over the activity that [YueMotion.recede] blurs, so they also get a real
 * backdrop blur; bars and cards over the page get the tint and lighting only.
 */
object YueGlass {
    private fun mix(from: Int, to: Int, t: Float): Int {
        val k = t.coerceIn(0f, 1f)
        val inv = 1f - k
        val r = (Color.red(from) * inv + Color.red(to) * k).toInt().coerceIn(0, 255)
        val g = (Color.green(from) * inv + Color.green(to) * k).toInt().coerceIn(0, 255)
        val b = (Color.blue(from) * inv + Color.blue(to) * k).toInt().coerceIn(0, 255)
        return Color.rgb(r, g, b)
    }

    private fun withOpacity(color: Int, opacity: Float): Int =
        YueTheme.withAlpha(color, (opacity.coerceIn(0f, 1f) * 255f).toInt())

    /**
     * Crystal-clear glass: callers keep passing their old opacities, but the fill is thinned a lot
     * so the picture behind stays visible. Nearly opaque requests (fallback bars on phones that
     * cannot blur) are only thinned a little so text on top of web pages stays readable.
     */
    private fun clear(opacity: Float): Float =
        if (opacity >= 0.75f) opacity * 0.70f else (opacity * 0.38f).coerceAtLeast(0.10f)

    private fun white(alpha: Int): Int = Color.argb(alpha.coerceIn(0, 255), 255, 255, 255)

    private fun black(alpha: Int): Int = Color.argb(alpha.coerceIn(0, 255), 0, 0, 0)

    /** Large glass surface: sheet, floating bar, card. [opacity] is the fill opacity at the top-left. */
    fun panel(ctx: Context, base: Int, radiusDp: Float, dark: Boolean, opacity: Float = 0.62f): Drawable {
        val o = clear(opacity)
        val lit = mix(base, Color.WHITE, if (dark) 0.10f else 0.30f)
        return GlassDrawable(
            radius = YueTheme.dpF(ctx, radiusDp),
            rim = YueTheme.dpF(ctx, 1.3f).coerceAtLeast(1f),
            fillTop = withOpacity(lit, o),
            fillBottom = withOpacity(base, o * 0.55f),
            rimBright = if (dark) white(225) else white(250),
            rimDim = if (dark) white(50) else black(40),
            sheenTop = if (dark) white(34) else white(80),
            sheenFraction = 0.34f,
            bounce = if (dark) white(20) else white(36),
            innerGlow = white(0)
        )
    }

    /**
     * Crystal-clear glass for surfaces that already show a (nearly unblurred) picture behind them:
     * almost no tint, a crisp bright rim and a faint sheen. [tint] is the fill opacity at the top-left.
     */
    fun clearPanel(ctx: Context, base: Int, radiusDp: Float, dark: Boolean, tint: Float = 0.08f): Drawable {
        val lit = mix(base, Color.WHITE, if (dark) 0.08f else 0.25f)
        return GlassDrawable(
            radius = YueTheme.dpF(ctx, radiusDp),
            rim = YueTheme.dpF(ctx, 1.2f).coerceAtLeast(1f),
            fillTop = withOpacity(lit, tint),
            fillBottom = withOpacity(base, tint * 0.5f),
            rimBright = if (dark) white(235) else white(255),
            rimDim = if (dark) white(70) else black(46),
            sheenTop = if (dark) white(20) else white(46),
            sheenFraction = 0.22f,
            bounce = if (dark) white(10) else white(20),
            innerGlow = white(0)
        )
    }

    /** [panel] with a touch ripple (used where the whole surface is tappable). */
    fun ripplePanel(ctx: Context, base: Int, radiusDp: Float, dark: Boolean, opacity: Float = 0.62f): Drawable {
        val rippleColor = if (dark) 0x26FFFFFF else 0x16000000
        val mask = YueTheme.rounded(Color.WHITE, radiusDp, ctx)
        return RippleDrawable(ColorStateList.valueOf(rippleColor), panel(ctx, base, radiusDp, dark, opacity), mask)
    }

    /** Small translucent tile or pill that sits on top of a glass panel. */
    fun chip(ctx: Context, base: Int, radiusDp: Float, dark: Boolean, opacity: Float = 0.55f): Drawable {
        val o = (opacity * 0.5f).coerceAtLeast(0.10f)
        val lit = mix(base, Color.WHITE, if (dark) 0.08f else 0.22f)
        return GlassDrawable(
            radius = YueTheme.dpF(ctx, radiusDp),
            rim = YueTheme.dpF(ctx, 1f).coerceAtLeast(1f),
            fillTop = withOpacity(lit, o),
            fillBottom = withOpacity(base, o * 0.6f),
            rimBright = if (dark) white(170) else white(225),
            rimDim = if (dark) white(34) else black(30),
            sheenTop = if (dark) white(30) else white(70),
            sheenFraction = 0.34f,
            bounce = if (dark) white(16) else white(30),
            innerGlow = white(0)
        )
    }

    private fun scaleAlpha(color: Int, factor: Float): Int =
        Color.argb(
            (Color.alpha(color) * factor).toInt().coerceIn(0, 255),
            Color.red(color), Color.green(color), Color.blue(color)
        )

    private class GlassDrawable(
        private val radius: Float,
        private val rim: Float,
        private val fillTop: Int,
        private val fillBottom: Int,
        private val rimBright: Int,
        private val rimDim: Int,
        private val sheenTop: Int,
        private val sheenFraction: Float,
        private val bounce: Int,
        private val innerGlow: Int
    ) : Drawable() {
        private val box = RectF()
        private val rimBox = RectF()
        private val glowBox = RectF()
        private val sheenBox = RectF()
        private val bounceBox = RectF()

        private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = rim
        }
        private val edgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = rim
        }
        private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = rim * 1.6f
        }
        private val sheenPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val bouncePaint = Paint(Paint.ANTI_ALIAS_FLAG)

        private var sheenRadius = 0f
        private var bounceRadius = 0f
        private var alphaValue = 255

        override fun onBoundsChange(bounds: Rect) {
            super.onBoundsChange(bounds)
            box.set(bounds.left.toFloat(), bounds.top.toFloat(), bounds.right.toFloat(), bounds.bottom.toFloat())
            if (box.width() <= 0f || box.height() <= 0f) return
            val clear = white(0)

            // Tinted body: brighter at the top-left, calmer toward the bottom.
            val reach = minOf(box.width(), box.height() * 2f)
            fillPaint.shader = LinearGradient(
                box.left, box.top, box.left + reach, box.bottom,
                fillTop, fillBottom, Shader.TileMode.CLAMP
            )

            // Rim: bright in the two opposite corners, almost gone in the middle.
            rimBox.set(box)
            rimBox.inset(rim / 2f, rim / 2f)
            rimPaint.shader = LinearGradient(
                box.left, box.top, box.right, box.bottom,
                intArrayOf(rimBright, rimDim, rimDim, rimBright),
                floatArrayOf(0f, 0.32f, 0.68f, 1f),
                Shader.TileMode.CLAMP
            )
            // Second rim pass keeps the top edge and the bottom edge faintly lit along their length.
            edgePaint.shader = LinearGradient(
                0f, box.top, 0f, box.bottom,
                intArrayOf(scaleAlpha(rimBright, 0.55f), clear, clear, scaleAlpha(rimBright, 0.30f)),
                floatArrayOf(0f, 0.35f, 0.7f, 1f),
                Shader.TileMode.CLAMP
            )

            // Inner glow: a thin soft line just inside the rim to suggest thickness.
            val gi = rim * 2.6f
            glowBox.set(box)
            glowBox.inset(gi, gi)
            glowPaint.shader = LinearGradient(
                0f, box.top, 0f, box.bottom,
                intArrayOf(innerGlow, clear, clear, scaleAlpha(innerGlow, 0.6f)),
                floatArrayOf(0f, 0.4f, 0.65f, 1f),
                Shader.TileMode.CLAMP
            )

            // Lens-shaped specular highlight under the top edge.
            val inset = radius * 0.35f + rim * 2f
            val sheenBottom = box.top + box.height() * sheenFraction
            sheenBox.set(box.left + inset, box.top + rim * 1.6f, box.right - inset, sheenBottom)
            sheenRadius = (radius - inset * 0.5f).coerceAtLeast(0f)
            sheenPaint.shader = LinearGradient(
                0f, sheenBox.top, 0f, sheenBox.bottom,
                sheenTop, clear, Shader.TileMode.CLAMP
            )

            // Bounce light collected along the bottom edge.
            val bounceTop = box.bottom - box.height() * 0.24f
            bounceBox.set(box.left + inset, bounceTop, box.right - inset, box.bottom - rim * 1.6f)
            bounceRadius = (radius - inset * 0.5f).coerceAtLeast(0f)
            bouncePaint.shader = LinearGradient(
                0f, bounceBox.top, 0f, bounceBox.bottom,
                clear, bounce, Shader.TileMode.CLAMP
            )
        }

        override fun draw(canvas: Canvas) {
            if (box.width() <= 0f || box.height() <= 0f) return
            val a = alphaValue
            fillPaint.alpha = a
            rimPaint.alpha = a
            edgePaint.alpha = a
            glowPaint.alpha = a
            sheenPaint.alpha = a
            bouncePaint.alpha = a

            canvas.drawRoundRect(box, radius, radius, fillPaint)
            if (sheenBox.height() > 0f && sheenBox.width() > 0f) {
                canvas.drawRoundRect(sheenBox, sheenRadius, sheenRadius, sheenPaint)
            }
            if (bounceBox.height() > 0f && bounceBox.width() > 0f) {
                canvas.drawRoundRect(bounceBox, bounceRadius, bounceRadius, bouncePaint)
            }
            val glowRadius = (radius - rim * 2.6f).coerceAtLeast(0f)
            if (glowBox.width() > 0f && glowBox.height() > 0f) {
                canvas.drawRoundRect(glowBox, glowRadius, glowRadius, glowPaint)
            }
            val rimRadius = (radius - rim / 2f).coerceAtLeast(0f)
            canvas.drawRoundRect(rimBox, rimRadius, rimRadius, rimPaint)
            canvas.drawRoundRect(rimBox, rimRadius, rimRadius, edgePaint)
        }

        override fun setAlpha(alpha: Int) {
            alphaValue = alpha.coerceIn(0, 255)
            invalidateSelf()
        }

        override fun getAlpha(): Int = alphaValue

        override fun getOutline(outline: Outline) {
            outline.setRoundRect(bounds, radius)
            outline.alpha = 0.9f
        }

        override fun setColorFilter(colorFilter: ColorFilter?) {
            fillPaint.colorFilter = colorFilter
            rimPaint.colorFilter = colorFilter
            edgePaint.colorFilter = colorFilter
            glowPaint.colorFilter = colorFilter
            sheenPaint.colorFilter = colorFilter
            bouncePaint.colorFilter = colorFilter
            invalidateSelf()
        }

        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }
}
