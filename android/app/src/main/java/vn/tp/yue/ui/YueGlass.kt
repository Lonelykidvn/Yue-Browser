package vn.tp.yue.ui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.RippleDrawable

/**
 * Liquid-glass surfaces built from plain gradients (no bitmaps):
 * a translucent tinted fill that is lighter at the top-left, a soft specular sheen along the
 * top edge and a hairline rim. The blur itself comes from whatever sits behind the surface:
 * bottom sheets float over the activity that [YueMotion.recede] blurs, so they get real
 * backdrop blur; bars and cards over the page get the tint, sheen and rim only.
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

    /** Large glass surface: sheet, floating bar, card. [opacity] is the fill opacity at the top-left. */
    fun panel(ctx: Context, base: Int, radiusDp: Float, dark: Boolean, opacity: Float = 0.62f): Drawable {
        val radius = YueTheme.dpF(ctx, radiusDp)
        val lit = mix(base, Color.WHITE, if (dark) 0.12f else 0.40f)
        val fill = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(withOpacity(lit, opacity), withOpacity(base, (opacity - 0.14f).coerceAtLeast(0.2f)))
        ).apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radius
            setStroke(YueTheme.dp(ctx, 1f).coerceAtLeast(1), if (dark) 0x40FFFFFF else 0x26000000)
        }
        val sheen = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(if (dark) 0x2EFFFFFF else 0x73FFFFFF, 0x00FFFFFF, 0x00FFFFFF)
        ).apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radius
        }
        return LayerDrawable(arrayOf<Drawable>(fill, sheen))
    }

    /** [panel] with a touch ripple (used where the whole surface is tappable). */
    fun ripplePanel(ctx: Context, base: Int, radiusDp: Float, dark: Boolean, opacity: Float = 0.62f): Drawable {
        val rippleColor = if (dark) 0x26FFFFFF else 0x16000000
        val mask = YueTheme.rounded(Color.WHITE, radiusDp, ctx)
        return RippleDrawable(ColorStateList.valueOf(rippleColor), panel(ctx, base, radiusDp, dark, opacity), mask)
    }

    /** Small translucent tile or pill that sits on top of a glass panel. */
    fun chip(ctx: Context, base: Int, radiusDp: Float, dark: Boolean, opacity: Float = 0.55f): Drawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = YueTheme.dpF(ctx, radiusDp)
            setColor(withOpacity(base, opacity))
            setStroke(YueTheme.dp(ctx, 1f).coerceAtLeast(1), if (dark) 0x1FFFFFFF else 0x14000000)
        }
    }
}
