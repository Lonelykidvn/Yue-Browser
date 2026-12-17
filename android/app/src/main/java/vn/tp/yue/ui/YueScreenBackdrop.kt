package vn.tp.yue.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.ScrollView
import vn.tp.yue.data.YuePrefsClient
import java.io.File

/**
 * Gives full-screen pages (Settings, History, Bookmarks, Downloads) something to refract: a
 * wallpaper (the same one as the home page, dark theme only) or the soft lunar-sky gradient sits
 * behind the page, and the page content is drawn on top with a transparent background.
 *
 * Use [wrap] in place of `setContentView(root)` and [glass] for cards.
 */
object YueScreenBackdrop {

    fun wrap(ctx: Context, palette: YueTheme.Palette, content: View): View {
        val frame = FrameLayout(ctx)
        val bmp = if (palette.isDark) loadWallpaper(ctx) else null
        if (bmp != null) {
            frame.addView(
                ImageView(ctx).apply {
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    setImageBitmap(bmp)
                },
                FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            )
            frame.addView(
                View(ctx).apply { setBackgroundColor(Color.argb(96, 0, 0, 0)) },
                FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            )
        } else {
            frame.addView(
                View(ctx).apply { background = YueTheme.lunarSkyBackground(ctx, palette) },
                FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            )
        }
        frame.addView(
            content,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )
        // Keep the glass in step with the content while the lists scroll.
        trackScrollViews(content)
        return frame
    }

    /** Card / row-group background: real liquid glass, falling back to frosted glass on weak phones. */
    fun glass(
        host: View,
        ctx: Context,
        palette: YueTheme.Palette,
        radiusDp: Float,
        opacity: Float = 0.58f,
        ripple: Boolean = false
    ): Drawable {
        val base = YueTheme.settingsCard(palette)
        return if (ripple) {
            YueLiquid.ripplePanel(host, ctx, base, radiusDp, palette.isDark, opacity)
        } else {
            YueLiquid.panel(host, ctx, base, radiusDp, palette.isDark, opacity)
        }
    }

    private fun trackScrollViews(v: View) {
        if (v is ScrollView) YueLiquid.trackScroll(v)
        if (v is ViewGroup) {
            for (i in 0 until v.childCount) trackScrollViews(v.getChildAt(i))
        }
    }

    private fun loadWallpaper(ctx: Context): Bitmap? = runCatching {
        val path = YuePrefsClient.getString(ctx, YuePrefsClient.KEY_NTP_WALLPAPER, "")
        if (path.isEmpty()) return@runCatching null
        val file = File(path)
        if (!file.isFile) return@runCatching null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        val dm = ctx.resources.displayMetrics
        val targetW = dm.widthPixels.coerceAtLeast(720)
        val targetH = dm.heightPixels.coerceAtLeast(1280)
        var sample = 1
        while ((bounds.outWidth / (sample * 2)) >= targetW && (bounds.outHeight / (sample * 2)) >= targetH) {
            sample *= 2
        }
        BitmapFactory.decodeFile(file.absolutePath, BitmapFactory.Options().apply { inSampleSize = sample })
    }.getOrNull()
}
