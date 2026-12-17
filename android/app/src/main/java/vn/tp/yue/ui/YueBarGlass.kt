package vn.tp.yue.ui

import android.content.Context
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

/**
 * Flat, full-width glass for toolbars that are docked to a screen edge (every layout except the
 * floating Yue UI bar): a thin tint, a faint sheen and one bright hairline on the edge that faces
 * the page.
 */
object YueBarGlass {

    /** [edgeOnTop] = true for a bar at the bottom of the screen (its top edge faces the page). */
    fun surface(ctx: Context, base: Int, dark: Boolean, edgeOnTop: Boolean, opacity: Float): Drawable {
        val o = opacity.coerceIn(0f, 1f)
        val lit = mix(base, Color.WHITE, if (dark) 0.08f else 0.30f)
        return BarSurface(
            rim = YueTheme.dpF(ctx, 1f).coerceAtLeast(1f),
            fillNear = YueTheme.withAlpha(lit, (o * 255f).toInt()),
            fillFar = YueTheme.withAlpha(base, (o * 0.85f * 255f).toInt()),
            rimColor = if (dark) Color.argb(200, 255, 255, 255) else Color.argb(60, 0, 0, 0),
            sheen = if (dark) Color.argb(34, 255, 255, 255) else Color.argb(90, 255, 255, 255),
            edgeOnTop = edgeOnTop
        )
    }

    private fun mix(from: Int, to: Int, t: Float): Int {
        val k = t.coerceIn(0f, 1f)
        val inv = 1f - k
        val r = (Color.red(from) * inv + Color.red(to) * k).toInt().coerceIn(0, 255)
        val g = (Color.green(from) * inv + Color.green(to) * k).toInt().coerceIn(0, 255)
        val b = (Color.blue(from) * inv + Color.blue(to) * k).toInt().coerceIn(0, 255)
        return Color.rgb(r, g, b)
    }

    private class BarSurface(
        private val rim: Float,
        private val fillNear: Int,
        private val fillFar: Int,
        private val rimColor: Int,
        private val sheen: Int,
        private val edgeOnTop: Boolean
    ) : Drawable() {
        private val box = RectF()
        private val rimBox = RectF()
        private val sheenBox = RectF()
        private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val sheenPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private var alphaValue = 255

        override fun onBoundsChange(bounds: Rect) {
            super.onBoundsChange(bounds)
            box.set(bounds.left.toFloat(), bounds.top.toFloat(), bounds.right.toFloat(), bounds.bottom.toFloat())
            if (box.width() <= 0f || box.height() <= 0f) return
            val near = if (edgeOnTop) box.top else box.bottom
            val far = if (edgeOnTop) box.bottom else box.top
            fillPaint.shader = LinearGradient(0f, near, 0f, far, fillNear, fillFar, Shader.TileMode.CLAMP)

            val sheenEnd = near + (far - near) * 0.55f
            sheenBox.set(box.left, minOf(near, sheenEnd), box.right, maxOf(near, sheenEnd))
            sheenPaint.shader = LinearGradient(
                0f, near, 0f, sheenEnd,
                sheen, Color.argb(0, 255, 255, 255), Shader.TileMode.CLAMP
            )

            val rimTop = if (edgeOnTop) box.top else box.bottom - rim
            rimBox.set(box.left, rimTop, box.right, rimTop + rim)
            val soft = Color.argb(
                (Color.alpha(rimColor) * 0.25f).toInt(),
                Color.red(rimColor), Color.green(rimColor), Color.blue(rimColor)
            )
            rimPaint.shader = LinearGradient(
                box.left, 0f, box.right, 0f,
                intArrayOf(soft, rimColor, rimColor, soft),
                floatArrayOf(0f, 0.18f, 0.82f, 1f),
                Shader.TileMode.CLAMP
            )
        }

        override fun draw(canvas: Canvas) {
            if (box.width() <= 0f || box.height() <= 0f) return
            fillPaint.alpha = alphaValue
            sheenPaint.alpha = alphaValue
            rimPaint.alpha = alphaValue
            canvas.drawRect(box, fillPaint)
            canvas.drawRect(sheenBox, sheenPaint)
            canvas.drawRect(rimBox, rimPaint)
        }

        override fun setAlpha(alpha: Int) {
            alphaValue = alpha.coerceIn(0, 255)
            invalidateSelf()
        }

        override fun getAlpha(): Int = alphaValue

        override fun getOutline(outline: Outline) {
            outline.setRect(bounds)
            outline.alpha = 0.9f
        }

        override fun setColorFilter(colorFilter: ColorFilter?) {
            fillPaint.colorFilter = colorFilter
            sheenPaint.colorFilter = colorFilter
            rimPaint.colorFilter = colorFilter
            invalidateSelf()
        }

        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }
}
