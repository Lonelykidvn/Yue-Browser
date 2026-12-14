package vn.tp.yue.ui

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Color
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import vn.tp.yue.R
import vn.tp.yue.data.YuePrefsClient
import java.io.File

/**
 * Flagship Yue (Nguyệt) × MagicOS 11 × Tịch Phong 0ms Native New Tab Page:
 * - Feather-soft Canvas Lunar Mist & Orbit Halo backdrop (0 KB PNG, <0.2ms draw)
 * - Centered Tịch Phong Lunar Crest (Crescent Moon + Flowing Wind) + refined `Yue` wordmark
 * - Elevated 52dp MagicOS 11 Search Capsule with crisp CENTER-scaled SVG Search / QR / Mic controls
 * - Airy 4-column 52dp Squircle Quick-Access Card Grid with per-site soft pastel tints
 * - Unified MagicOS 11 2-Column Protection Telemetry Card (Brave Shields + Secure DNS)
 */
class YueNtpView(
    context: Context,
    private val incognito: Boolean,
    private val callbacks: Callbacks
) : FrameLayout(context) {

    interface Callbacks {
        fun onSearchClicked()
        fun onVoiceClicked()
        fun onQrClicked()
        fun onShortcutClicked(url: String)
        fun onShieldsClicked()
        fun onDnsClicked()
        fun onCustomizeClicked()
    }

    private val wallpaperIv = ImageView(context).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
        visibility = View.GONE
    }
    private val scrimView = View(context).apply {
        setBackgroundColor(0x55000000)
        visibility = View.GONE
    }
    private val contentCol = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
    }
    private val scrollView = ScrollView(context).apply {
        isFillViewport = true
        isVerticalScrollBarEnabled = false
        clipToPadding = false
        addView(contentCol, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    }
    private var palette = YueTheme.resolve(context, incognito)
    private var cachedWpPath: String = ""
    private var cachedWpModified: Long = 0L
    private var cachedWpBitmap: android.graphics.Bitmap? = null

    init {
        addView(wallpaperIv, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(scrimView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(scrollView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    fun setContentPadding(topPx: Int, bottomPx: Int) {
        if (scrollView.paddingTop != topPx || scrollView.paddingBottom != bottomPx) {
            scrollView.setPadding(0, topPx, 0, bottomPx)
        }
    }

    fun render(newPalette: YueTheme.Palette, shortcuts: List<YuePrefsClient.ShortcutEntry>, blockedTotal: Long, dnsLabel: String) {
        palette = newPalette
        val showLogo = incognito || YuePrefsClient.getBool(context, YuePrefsClient.KEY_NTP_SHOW_LOGO, true)
        val showSearch = YuePrefsClient.getBool(context, YuePrefsClient.KEY_NTP_SHOW_SEARCH, true)
        val showShortcuts = !incognito && YuePrefsClient.getBool(context, YuePrefsClient.KEY_NTP_SHOW_SHORTCUTS, true)
        val showTelemetry = YuePrefsClient.getBool(context, YuePrefsClient.KEY_NTP_SHOW_TELEMETRY, true)
        val showHalo = YuePrefsClient.getBool(context, YuePrefsClient.KEY_NTP_SHOW_HALO, true)

        if (showHalo) {
            background = YueTheme.lunarSkyBackground(context, palette)
        } else {
            setBackgroundColor(palette.bg)
        }
        loadWallpaperIfConfigured()
        val hasWallpaper = wallpaperIv.visibility == View.VISIBLE
        val wpPrimary = if (hasWallpaper) 0xFFF8FAFC.toInt() else palette.textPrimary
        val wpSecondary = if (hasWallpaper) 0xFFDDE5EE.toInt() else palette.textSecondary

        contentCol.removeAllViews()
        (contentCol.layoutParams as? FrameLayout.LayoutParams)?.let { lp ->
            val targetW = YueTheme.responsiveWidthPx(context, 600f)
            if (lp.width != targetW || lp.gravity != Gravity.CENTER_HORIZONTAL) {
                lp.width = targetW
                lp.gravity = Gravity.CENTER_HORIZONTAL
                contentCol.layoutParams = lp
            }
        }
        val padH = YueTheme.dp(context, 18f)
        contentCol.setPadding(padH, YueTheme.dp(context, 12f), padH, YueTheme.dp(context, 28f))

        // Top-right subtle 1-tap Customize Homepage button (always accessible even when all widgets are hidden!)
        val topActionRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = YueTheme.dp(context, if (showLogo) 14f else 24f)
            }
        }
        val customizeBtn = ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER
            setImageDrawable(YueIcons.stroke(context, YueIcons.SETTINGS, wpSecondary, 18f))
            background = YueTheme.ripple(context, Color.TRANSPARENT, 18f, hasWallpaper || palette.isDark)
            alpha = if (hasWallpaper) 0.9f else 0.65f
            contentDescription = context.getString(R.string.ntp_customize)
            setOnClickListener { callbacks.onCustomizeClicked() }
        }
        topActionRow.addView(customizeBtn, LinearLayout.LayoutParams(YueTheme.dp(context, 38f), YueTheme.dp(context, 38f)))
        contentCol.addView(topActionRow)

        // 1. Centered Lunar Crest + Tịch Phong Brand Header (optional)
        if (showLogo) {
            val brandCol = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            }
            if (incognito) {
                val ic = ImageView(context).apply {
                    scaleType = ImageView.ScaleType.CENTER
                    setImageDrawable(YueIcons.stroke(context, YueIcons.INCOGNITO, palette.accent, 30f, 1.75f))
                    background = YueTheme.rounded(palette.surface, 20f, context, palette.divider, 0.8f)
                    elevation = YueTheme.dpF(context, 2f)
                }
                brandCol.addView(ic, LinearLayout.LayoutParams(YueTheme.dp(context, 58f), YueTheme.dp(context, 58f)))
                brandCol.addView(YueTheme.text(context, context.getString(R.string.incognito_banner_title), 19f, palette.textPrimary, medium = true).apply {
                    gravity = Gravity.CENTER
                    setPadding(0, YueTheme.dp(context, 14f), 0, YueTheme.dp(context, 6f))
                })
                brandCol.addView(YueTheme.text(context, context.getString(R.string.incognito_banner_desc), 13f, palette.textSecondary).apply {
                    gravity = Gravity.CENTER
                    setPadding(YueTheme.dp(context, 16f), 0, YueTheme.dp(context, 16f), YueTheme.dp(context, 24f))
                })
            } else {
                val crest = ImageView(context).apply {
                    scaleType = ImageView.ScaleType.CENTER
                    setImageDrawable(YueIcons.brandEmblem(context, palette.accent, 32f))
                    background = YueTheme.rounded(
                        palette.surface,
                        19f,
                        context,
                        YueTheme.withAlpha(palette.accent, if (palette.isDark) 75 else 50),
                        0.9f
                    )
                    elevation = YueTheme.dpF(context, 3f)
                }
                brandCol.addView(crest, LinearLayout.LayoutParams(YueTheme.dp(context, 56f), YueTheme.dp(context, 56f)))

                brandCol.addView(YueTheme.text(context, context.getString(R.string.app_name), 28f, wpPrimary, medium = true).apply {
                    letterSpacing = 0.06f
                    gravity = Gravity.CENTER
                    if (hasWallpaper) setShadowLayer(6f, 0f, 2f, 0x80000000.toInt())
                    setPadding(0, YueTheme.dp(context, 12f), 0, YueTheme.dp(context, 2f))
                })
                brandCol.addView(YueTheme.text(context, context.getString(R.string.app_subtitle).uppercase(), 10.5f, wpSecondary, medium = true).apply {
                    letterSpacing = 0.22f
                    alpha = if (hasWallpaper) 0.92f else 0.78f
                    gravity = Gravity.CENTER
                    if (hasWallpaper) setShadowLayer(4f, 0f, 1f, 0x80000000.toInt())
                    setPadding(0, 0, 0, YueTheme.dp(context, 24f))
                })
            }
            contentCol.addView(brandCol)
        }

        // 2. Elevated MagicOS 11 Search Capsule (optional)
        if (showSearch) {
            val pillRadiusPx = YueTheme.dpF(context, 26f)
            val searchPill = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = YueLiquid.ripplePanel(this, context, palette.surface, 26f, palette.isDark, 0.58f)
                outlineProvider = object : android.view.ViewOutlineProvider() {
                    override fun getOutline(view: View, outline: android.graphics.Outline) {
                        outline.setRoundRect(0, 0, view.width, view.height, pillRadiusPx)
                    }
                }
                elevation = YueTheme.dpF(context, if (palette.isDark) 2f else 3f)
                setPadding(YueTheme.dp(context, 16f), 0, YueTheme.dp(context, 6f), 0)
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, YueTheme.dp(context, 52f))
                setOnClickListener { callbacks.onSearchClicked() }
            }
            val searchIc = ImageView(context).apply {
                scaleType = ImageView.ScaleType.CENTER
                setImageDrawable(YueIcons.stroke(context, YueIcons.SEARCH, palette.accent, 18.5f))
            }
            val hintTv = YueTheme.text(context, context.getString(R.string.omnibox_hint), 14.5f, palette.textSecondary).apply {
                gravity = Gravity.CENTER_VERTICAL
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setPadding(YueTheme.dp(context, 11f), 0, YueTheme.dp(context, 6f), 0)
            }
            val qrBtn = ImageView(context).apply {
                scaleType = ImageView.ScaleType.CENTER
                setImageDrawable(YueIcons.stroke(context, YueIcons.QR, palette.textSecondary, 18.5f))
                background = YueTheme.ripple(context, Color.TRANSPARENT, 20f, palette.isDark)
                contentDescription = context.getString(R.string.qr_scanner)
                setOnClickListener { callbacks.onQrClicked() }
            }
            val micBtn = ImageView(context).apply {
                scaleType = ImageView.ScaleType.CENTER
                setImageDrawable(YueIcons.stroke(context, YueIcons.MIC, palette.textSecondary, 18.5f))
                background = YueTheme.ripple(context, Color.TRANSPARENT, 20f, palette.isDark)
                contentDescription = context.getString(R.string.voice_search)
                setOnClickListener { callbacks.onVoiceClicked() }
            }
            searchPill.addView(searchIc, LinearLayout.LayoutParams(YueTheme.dp(context, 22f), YueTheme.dp(context, 22f)))
            searchPill.addView(hintTv, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f))
            searchPill.addView(qrBtn, LinearLayout.LayoutParams(YueTheme.dp(context, 40f), YueTheme.dp(context, 40f)))
            searchPill.addView(micBtn, LinearLayout.LayoutParams(YueTheme.dp(context, 40f), YueTheme.dp(context, 40f)))
            contentCol.addView(searchPill)
        }

        // 3. MagicOS 11 Grouped Quick-Access Squircle Card (optional)
        if (showShortcuts) {
            val card = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                background = YueLiquid.panel(this, context, palette.surface, 22f, palette.isDark, 0.52f)
                elevation = YueTheme.dpF(context, if (palette.isDark) 1f else 1.5f)
                setPadding(YueTheme.dp(context, 10f), YueTheme.dp(context, 16f), YueTheme.dp(context, 10f), YueTheme.dp(context, 4f))
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = YueTheme.dp(context, if (showSearch) 18f else 4f)
                }
            }
            val cols = when {
                YueTheme.isExpandedScreen(context) -> 6
                YueTheme.isWideScreen(context) -> 5
                else -> 4
            }
            val totalItems = shortcuts.size + 1
            val rows = (totalItems + cols - 1) / cols
            for (r in 0 until rows) {
                val row = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    setPadding(0, 0, 0, YueTheme.dp(context, 12f))
                }
                for (c in 0 until cols) {
                    val idx = r * cols + c
                    val cell: View = when {
                        idx < shortcuts.size -> buildShortcutCell(shortcuts[idx], idx, blockedTotal, dnsLabel)
                        idx == shortcuts.size -> buildAddShortcutCell(blockedTotal, dnsLabel)
                        else -> View(context)
                    }
                    row.addView(cell, LinearLayout.LayoutParams(0, if (idx <= shortcuts.size) LinearLayout.LayoutParams.WRAP_CONTENT else 1, 1f))
                }
                card.addView(row)
            }
            contentCol.addView(card)
        }

        // 4. Unified MagicOS 11 × Brave Protection Telemetry Card (optional)
        if (showTelemetry) {
            val telemetryCard = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = YueLiquid.panel(this, context, palette.surface, 20f, palette.isDark, 0.52f)
                elevation = YueTheme.dpF(context, if (palette.isDark) 1f else 1.5f)
                clipToOutline = true
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = YueTheme.dp(context, 12f)
                }
            }
            telemetryCard.addView(
                buildTelemetrySlot(
                    YueIcons.SHIELD,
                    context.getString(R.string.shields),
                    context.getString(R.string.shields_summary_blocked, blockedTotal)
                ) { callbacks.onShieldsClicked() },
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            )
            telemetryCard.addView(View(context).apply {
                setBackgroundColor(palette.divider)
                alpha = 0.7f
                layoutParams = LinearLayout.LayoutParams(1, YueTheme.dp(context, 32f))
            })
            telemetryCard.addView(
                buildTelemetrySlot(
                    YueIcons.DNS,
                    context.getString(R.string.secure_dns),
                    dnsLabel
                ) { callbacks.onDnsClicked() },
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            )
            contentCol.addView(telemetryCard)
        }
    }

    private fun buildTelemetrySlot(iconPath: String, title: String, value: String, onClick: () -> Unit): LinearLayout {
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = YueTheme.ripple(context, Color.TRANSPARENT, 0f, palette.isDark)
            setPadding(YueTheme.dp(context, 14f), YueTheme.dp(context, 12f), YueTheme.dp(context, 12f), YueTheme.dp(context, 12f))
            addView(ImageView(context).apply {
                scaleType = ImageView.ScaleType.CENTER
                setImageDrawable(YueIcons.stroke(context, iconPath, palette.accent, 17f))
                background = YueTheme.rounded(palette.accentSoft, 11f, context)
            }, LinearLayout.LayoutParams(YueTheme.dp(context, 34f), YueTheme.dp(context, 34f)))
            val col = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(YueTheme.dp(context, 10f), 0, 0, 0)
                addView(YueTheme.text(context, title, 11.5f, palette.textSecondary).apply {
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                })
                addView(YueTheme.text(context, value, 13f, palette.textPrimary, medium = true).apply {
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                })
            }
            addView(col, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            setOnClickListener { onClick() }
        }
    }

    private fun loadWallpaperIfConfigured() {
        if (incognito) {
            wallpaperIv.visibility = View.GONE
            scrimView.visibility = View.GONE
            return
        }
        val path = YuePrefsClient.getString(context, YuePrefsClient.KEY_NTP_WALLPAPER, "")
        val file = if (path.isNotEmpty()) File(path) else null
        if (file != null && file.isFile) {
            val mtime = file.lastModified()
            val bmp = if (path == cachedWpPath && mtime == cachedWpModified && cachedWpBitmap != null) {
                cachedWpBitmap
            } else {
                val decoded = decodeDownsampledWallpaper(file.absolutePath)
                cachedWpPath = path
                cachedWpModified = mtime
                cachedWpBitmap = decoded
                decoded
            }
            if (bmp != null) {
                wallpaperIv.setImageBitmap(bmp)
                wallpaperIv.visibility = View.VISIBLE
                scrimView.visibility = View.VISIBLE
                return
            }
        }
        cachedWpPath = ""
        cachedWpModified = 0L
        cachedWpBitmap = null
        wallpaperIv.setImageDrawable(null)
        wallpaperIv.visibility = View.GONE
        scrimView.visibility = View.GONE
    }

    private fun decodeDownsampledWallpaper(path: String): android.graphics.Bitmap? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        val dm = context.resources.displayMetrics
        val targetW = dm.widthPixels.coerceAtLeast(720)
        val targetH = dm.heightPixels.coerceAtLeast(1280)
        var sample = 1
        while ((bounds.outWidth / (sample * 2)) >= targetW && (bounds.outHeight / (sample * 2)) >= targetH) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        BitmapFactory.decodeFile(path, opts)
    }.getOrNull()

    override fun onDetachedFromWindow() {
        wallpaperIv.setImageDrawable(null)
        cachedWpBitmap = null
        cachedWpPath = ""
        cachedWpModified = 0L
        super.onDetachedFromWindow()
    }

    private fun shortcutAccentFor(url: String, idx: Int): Int {
        val lower = url.lowercase()
        val dark = palette.isDark
        return when {
            lower.contains("google.") -> if (dark) 0xFF82B4FF.toInt() else 0xFF1E6CE5.toInt()
            lower.contains("youtube.") -> if (dark) 0xFFF28B82.toInt() else 0xFFD93025.toInt()
            lower.contains("vnexpress.") -> if (dark) 0xFFE691B3.toInt() else 0xFF9F224E.toInt()
            lower.contains("dantri.") -> if (dark) 0xFF6FD0A5.toInt() else 0xFF1C7C59.toInt()
            lower.contains("tinhte.") -> if (dark) 0xFF7BD1D8.toInt() else 0xFF1A6E7A.toInt()
            lower.contains("github.") -> if (dark) 0xFFC4B5F4.toInt() else 0xFF3A3F4B.toInt()
            else -> {
                val tones = if (dark) {
                    intArrayOf(0xFF7BD1D8.toInt(), 0xFF82B4FF.toInt(), 0xFF6FD0A5.toInt(), 0xFFC4B5F4.toInt())
                } else {
                    intArrayOf(0xFF1A6E7A.toInt(), 0xFF1E6CE5.toInt(), 0xFF1C7C59.toInt(), 0xFF63559B.toInt())
                }
                tones[idx % tones.size]
            }
        }
    }

    private fun buildShortcutCell(
        item: YuePrefsClient.ShortcutEntry,
        idx: Int,
        blockedTotal: Long,
        dnsLabel: String
    ): LinearLayout {
        val letter = item.title.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "Y"
        val tint = shortcutAccentFor(item.url, idx)
        val softFill = YueTheme.withAlpha(tint, if (palette.isDark) 34 else 24)
        val badge = TextView(context).apply {
            text = letter
            textSize = 18.5f
            setTextColor(tint)
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
            gravity = Gravity.CENTER
            background = YueTheme.rounded(softFill, 16f, context)
        }
        val label = YueTheme.text(context, item.title, 11.5f, palette.textPrimary).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            gravity = Gravity.CENTER
            setPadding(YueTheme.dp(context, 4f), YueTheme.dp(context, 6f), YueTheme.dp(context, 4f), 0)
        }
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = YueTheme.ripple(context, Color.TRANSPARENT, 14f, palette.isDark)
            setPadding(0, YueTheme.dp(context, 4f), 0, YueTheme.dp(context, 4f))
            addView(badge, LinearLayout.LayoutParams(YueTheme.dp(context, 48f), YueTheme.dp(context, 48f)))
            addView(label)
            setOnClickListener { callbacks.onShortcutClicked(item.url) }
            setOnLongClickListener {
                showEditShortcutDialog(item, blockedTotal, dnsLabel)
                true
            }
        }
    }

    private fun buildAddShortcutCell(blockedTotal: Long, dnsLabel: String): LinearLayout {
        val badge = ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER
            setImageDrawable(YueIcons.stroke(context, YueIcons.PLUS, palette.textSecondary, 19f))
            background = YueTheme.rounded(palette.pillBg, 16f, context)
        }
        val label = YueTheme.text(context, context.getString(R.string.add), 11.5f, palette.textSecondary).apply {
            maxLines = 1
            gravity = Gravity.CENTER
            setPadding(0, YueTheme.dp(context, 6f), 0, 0)
        }
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = YueTheme.ripple(context, Color.TRANSPARENT, 14f, palette.isDark)
            setPadding(0, YueTheme.dp(context, 4f), 0, YueTheme.dp(context, 4f))
            addView(badge, LinearLayout.LayoutParams(YueTheme.dp(context, 48f), YueTheme.dp(context, 48f)))
            addView(label)
            setOnClickListener { showEditShortcutDialog(null, blockedTotal, dnsLabel) }
        }
    }

    private fun showEditShortcutDialog(existing: YuePrefsClient.ShortcutEntry?, blockedTotal: Long, dnsLabel: String) {
        YueDialogs.showDualInput(
            ctx = context,
            title = if (existing == null) context.getString(R.string.add_shortcut) else context.getString(R.string.edit),
            hint1 = context.getString(R.string.shortcut_title),
            val1 = existing?.title ?: "",
            hint2 = context.getString(R.string.shortcut_url),
            val2 = existing?.url ?: "https://",
            positiveText = context.getString(R.string.save),
            neutralText = if (existing != null) context.getString(R.string.delete) else null,
            onNeutral = if (existing != null) {
                {
                    YuePrefsClient.deleteShortcut(context, existing.id)
                    render(palette, YuePrefsClient.loadShortcuts(context), blockedTotal, dnsLabel)
                }
            } else null,
            iconPath = YueIcons.BOOKMARK,
            palette = palette
        ) { rawTitle, rawUrl ->
            val t = rawTitle.trim()
            val rawU = rawUrl.trim()
            val u = if (rawU.equals("https://", ignoreCase = true) || rawU.equals("http://", ignoreCase = true)) "" else rawU
            if (t.isNotEmpty() && u.isNotEmpty()) {
                val normalized = if (u.contains("://")) u else "https://$u"
                YuePrefsClient.saveShortcut(context, existing?.id ?: -1L, t, normalized)
                render(palette, YuePrefsClient.loadShortcuts(context), blockedTotal, dnsLabel)
            }
        }
    }
}
