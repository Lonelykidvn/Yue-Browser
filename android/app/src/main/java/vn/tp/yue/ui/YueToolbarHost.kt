package vn.tp.yue.ui

import android.content.Context
import android.graphics.Color
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import vn.tp.yue.R
import vn.tp.yue.core.TabManager
import kotlin.math.abs

/**
 * Multi-layout Toolbar Host supporting all 6 non-overlapping modern browser presets:
 * - TICH_PHONG_ZEN (5): floating 50dp rounded bottom dock (26dp pill radius, maximizing viewport)
 * - VIA_CLASSIC (0): compact 54dp single-row bottom bar (Back/Home · 40dp Omnibox · Tab · Menu)
 * - CHROME_MODERN (1): 54dp top address bar (Home · 40dp Omnibox · Tab · Menu)
 * - BRAVE_COMPACT (2): split dual-bar (54dp full-width Omnibox with active Shield badge + 48dp 5-button bottom nav)
 * - FIREFOX_CLEAN (3): dual bottom cluster (48dp full-width Omnibox above 46dp 5-button nav bar, empty top)
 * - VIVALDI_TABS (4): 36dp top horizontal Tab Strip + 54dp top address bar
 */
class YueToolbarHost(
    context: Context,
    private val callbacks: Callbacks
) {
    interface Callbacks {
        fun onBackClicked()
        fun onForwardClicked()
        fun onHomeClicked()
        fun onOmniboxClicked()
        fun onSecurityBadgeClicked()
        fun onPipChipClicked()
        fun onReloadOrStopClicked()
        fun onTabSwitcherClicked()
        fun onTabSwitcherLongClicked()
        fun onSelectTabIndex(index: Int)
        fun onCloseTabIndex(index: Int)
        fun onNewTabClicked()
        fun onMenuClicked(anchor: View)
        fun onMenuLongClicked()
        fun onHomeLongClicked()
        fun onBackLongClicked()
        fun onCopyCurrentUrl()
        fun onSwipeTabDelta(delta: Int)
    }

    val topSlot = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    val bottomSlot = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private var scrollHidden = false

    private var preset: BrowserLayoutPreset = BrowserLayoutPreset.DEFAULT

    /** In these presets the Back button turns into Home when there is no history to go back to. */
    fun backDoublesAsHome(): Boolean =
        preset == BrowserLayoutPreset.VIA_CLASSIC || preset == BrowserLayoutPreset.TICH_PHONG_ZEN
    private var palette: YueTheme.Palette = YueTheme.resolve(context, false)

    private var backBtn: ImageView? = null
    private var fwdBtn: ImageView? = null
    private var homeBtn: ImageView? = null
    private var securityIcon: ImageView? = null
    private var addressTv: TextView? = null
    private var pipChipBtn: ImageView? = null
    private var reloadBtn: ImageView? = null
    private var tabCountTv: TextView? = null
    private var menuBtn: ImageView? = null
    private var progressFill: View? = null
    private var progressTrack: FrameLayout? = null
    private var tabStripScroll: HorizontalScrollView? = null
    private var tabStripRow: LinearLayout? = null

    private var swipeStartX = 0f
    private var swipeStartY = 0f

    fun rebuild(ctx: Context, newPreset: BrowserLayoutPreset, newPalette: YueTheme.Palette) {
        preset = newPreset
        palette = newPalette
        topSlot.removeAllViews()
        bottomSlot.removeAllViews()
        backBtn = null
        fwdBtn = null
        homeBtn = null
        securityIcon = null
        addressTv = null
        pipChipBtn = null
        reloadBtn = null
        tabCountTv = null
        menuBtn = null
        tabStripScroll = null
        tabStripRow = null

        val progress = buildProgressBar(ctx)

        when (preset) {
                        BrowserLayoutPreset.VIA_CLASSIC -> {
                bottomSlot.background = YueLiquid.slot(bottomSlot, ctx, palette.toolbarBg, palette.isDark, atTop = false)
                bottomSlot.addView(buildDivider(ctx))
                bottomSlot.addView(progress)
                bottomSlot.addView(buildSingleRowBar(ctx, bottomStyle = true, floating = false))
            }
            BrowserLayoutPreset.CHROME_MODERN -> {
                topSlot.background = YueLiquid.slot(topSlot, ctx, palette.toolbarBg, palette.isDark, atTop = true)
                topSlot.addView(buildSingleRowBar(ctx, bottomStyle = false, floating = false))
                topSlot.addView(progress)
                topSlot.addView(buildDivider(ctx))
            }
            BrowserLayoutPreset.BRAVE_COMPACT -> {
                topSlot.background = YueLiquid.slot(topSlot, ctx, palette.toolbarBg, palette.isDark, atTop = true)
                topSlot.addView(buildFullWidthOmniboxRow(ctx, heightDp = 54f, pillHeightDp = 40f))
                topSlot.addView(progress)
                topSlot.addView(buildDivider(ctx))
                bottomSlot.background = YueLiquid.slot(bottomSlot, ctx, palette.toolbarBg, palette.isDark, atTop = false)
                bottomSlot.addView(buildDivider(ctx))
                bottomSlot.addView(buildBraveBottomNav(ctx, heightDp = 48f))
            }
            BrowserLayoutPreset.FIREFOX_CLEAN -> {
                bottomSlot.background = YueLiquid.slot(bottomSlot, ctx, palette.toolbarBg, palette.isDark, atTop = false)
                bottomSlot.addView(buildDivider(ctx))
                bottomSlot.addView(progress)
                bottomSlot.addView(buildFullWidthOmniboxRow(ctx, heightDp = 48f, pillHeightDp = 38f))
                bottomSlot.addView(buildDivider(ctx))
                bottomSlot.addView(buildBraveBottomNav(ctx, heightDp = 46f))
            }
            BrowserLayoutPreset.VIVALDI_TABS -> {
                topSlot.background = YueLiquid.slot(topSlot, ctx, palette.toolbarBg, palette.isDark, atTop = true)
                topSlot.addView(buildVivaldiTabStrip(ctx))
                topSlot.addView(buildDivider(ctx))
                topSlot.addView(buildSingleRowBar(ctx, bottomStyle = false, floating = false))
                topSlot.addView(progress)
                topSlot.addView(buildDivider(ctx))
            }
            BrowserLayoutPreset.TICH_PHONG_ZEN -> {
                bottomSlot.setBackgroundColor(Color.TRANSPARENT)
                bottomSlot.addView(buildSingleRowBar(ctx, bottomStyle = true, floating = true))
                val zenProg = progress.apply {
                    (layoutParams as? LinearLayout.LayoutParams)?.apply {
                        leftMargin = YueTheme.dp(ctx, 28f)
                        rightMargin = YueTheme.dp(ctx, 28f)
                        bottomMargin = YueTheme.dp(ctx, 2f)
                    }
                    visibility = View.GONE
                }
                bottomSlot.addView(zenProg, 0)
            }
        }
    }

    private fun buildVivaldiTabStrip(ctx: Context): LinearLayout {
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(YueTheme.dp(ctx, 6f), YueTheme.dp(ctx, 4f), YueTheme.dp(ctx, 6f), YueTheme.dp(ctx, 2f))
        }
        tabStripRow = row
        val hScroll = HorizontalScrollView(ctx).apply {
            isHorizontalScrollBarEnabled = false
            addView(row)
        }
        tabStripScroll = hScroll
        val addBtn = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.CENTER
            setImageDrawable(YueIcons.stroke(ctx, YueIcons.PLUS, palette.textSecondary, 16f))
            background = YueTheme.ripple(ctx, Color.TRANSPARENT, 14f, palette.isDark)
            layoutParams = LinearLayout.LayoutParams(YueTheme.dp(ctx, 36f), YueTheme.dp(ctx, 36f))
            setOnClickListener { callbacks.onNewTabClicked() }
        }
        return LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
                        setBackgroundColor(Color.TRANSPARENT)
            addView(hScroll, LinearLayout.LayoutParams(0, YueTheme.dp(ctx, 36f), 1f))
            addView(addBtn)
        }
    }

    fun updateTabStrip(ctx: Context, tabs: List<TabManager.BrowserTab>, activeIndex: Int) {
        val row = tabStripRow ?: return
        row.removeAllViews()
        var activeView: View? = null
        val canClose = tabs.size > 1
        tabs.forEachIndexed { idx, tab ->
            val isActive = idx == activeIndex
            val label = tab.title.ifBlank { if (tab.isNtp) ctx.getString(R.string.new_tab) else tab.url }.take(18)
            val pill = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = YueTheme.ripple(ctx, if (isActive) palette.accentSoft else palette.pillBg, 12f, palette.isDark)
                setPadding(
                    YueTheme.dp(ctx, 10f),
                    YueTheme.dp(ctx, 4f),
                    YueTheme.dp(ctx, if (canClose) 5f else 10f),
                    YueTheme.dp(ctx, 4f)
                )
                setOnClickListener { callbacks.onSelectTabIndex(idx) }
            }
            pill.addView(YueTheme.text(ctx, label, 11.5f, if (isActive) palette.accent else palette.textSecondary, medium = isActive).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            })
            if (canClose) {
                pill.addView(ImageView(ctx).apply {
                    scaleType = ImageView.ScaleType.CENTER
                    setImageDrawable(YueIcons.stroke(ctx, YueIcons.CLOSE, if (isActive) palette.accent else palette.textSecondary, 11.5f))
                    contentDescription = ctx.getString(R.string.close)
                    background = YueTheme.ripple(ctx, Color.TRANSPARENT, 13f, palette.isDark)
                    setOnClickListener { callbacks.onCloseTabIndex(idx) }
                }, LinearLayout.LayoutParams(YueTheme.dp(ctx, 26f), YueTheme.dp(ctx, 26f)).apply {
                    marginStart = YueTheme.dp(ctx, 2f)
                })
            }
            if (isActive) activeView = pill
            row.addView(pill, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                marginEnd = YueTheme.dp(ctx, 6f)
            })
        }
        val scroll = tabStripScroll ?: return
        val target = activeView ?: return
        scroll.post {
            val maxScroll = (row.width - scroll.width).coerceAtLeast(0)
            val goal = (target.left - (scroll.width - target.width) / 2).coerceIn(0, maxScroll)
            scroll.smoothScrollTo(goal, 0)
        }
    }

    private fun buildProgressBar(ctx: Context): FrameLayout {
        val fill = View(ctx).apply { setBackgroundColor(palette.accent) }
        val track = FrameLayout(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, YueTheme.dp(ctx, 2f))
            addView(fill, FrameLayout.LayoutParams(0, FrameLayout.LayoutParams.MATCH_PARENT))
            visibility = View.INVISIBLE
        }
        progressFill = fill
        progressTrack = track
        return track
    }

    private fun buildDivider(ctx: Context): View = View(ctx).apply {
        setBackgroundColor(palette.divider)
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1)
    }

    private fun buildSingleRowBar(ctx: Context, bottomStyle: Boolean, floating: Boolean): LinearLayout {
        val heightDp = if (floating) 50f else 54f
        val bar = createSwipeToolbarRow(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            val hPad = YueTheme.dp(ctx, if (floating) 8f else 6f)
            setPadding(hPad, 0, hPad, 0)
            if (floating) {
                background = YueLiquid.bar(this, ctx, palette.toolbarBg, 26f, palette.isDark)
                elevation = YueTheme.dpF(ctx, 10f)
            }
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, YueTheme.dp(ctx, heightDp)).apply {
                if (floating) {
                    val m = YueTheme.dp(ctx, 14f)
                    setMargins(m, YueTheme.dp(ctx, 2f), m, YueTheme.dp(ctx, 10f))
                }
            }
        }

        if (bottomStyle) {
            backBtn = makeIconBtn(ctx, YueIcons.BACK, ctx.getString(R.string.back), { callbacks.onBackLongClicked() }) { callbacks.onBackClicked() }
            bar.addView(backBtn)
        } else {
            if (preset == BrowserLayoutPreset.VIVALDI_TABS && YueTheme.isWideScreen(ctx)) {
                backBtn = makeIconBtn(ctx, YueIcons.BACK, ctx.getString(R.string.back), { callbacks.onBackLongClicked() }) { callbacks.onBackClicked() }
                bar.addView(backBtn)
                fwdBtn = makeIconBtn(ctx, YueIcons.FORWARD, ctx.getString(R.string.forward)) { callbacks.onForwardClicked() }
                bar.addView(fwdBtn)
            }
            homeBtn = makeIconBtn(ctx, YueIcons.HOME, ctx.getString(R.string.home), { callbacks.onHomeLongClicked() }) { callbacks.onHomeClicked() }
            bar.addView(homeBtn)
        }

        val pillH = if (floating) 36f else 40f
        bar.addView(buildOmniboxPill(ctx, compact = floating), LinearLayout.LayoutParams(0, YueTheme.dp(ctx, pillH), 1f).apply {
            marginStart = YueTheme.dp(ctx, 4f)
            marginEnd = YueTheme.dp(ctx, 4f)
        })

        bar.addView(buildTabCounterBtn(ctx))
        val menuIcon = if (bottomStyle) YueIcons.MENU else YueIcons.MORE_VERT
        menuBtn = makeIconBtn(ctx, menuIcon, ctx.getString(R.string.settings), { callbacks.onMenuLongClicked() }) { v -> callbacks.onMenuClicked(v) }
        bar.addView(menuBtn)
        return bar
    }

    private fun buildFullWidthOmniboxRow(ctx: Context, heightDp: Float, pillHeightDp: Float): LinearLayout {
        val bar = createSwipeToolbarRow(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, YueTheme.dp(ctx, heightDp))
            setPadding(YueTheme.dp(ctx, 10f), 0, YueTheme.dp(ctx, 10f), 0)
        }
        bar.addView(buildOmniboxPill(ctx, compact = false), LinearLayout.LayoutParams(0, YueTheme.dp(ctx, pillHeightDp), 1f))
        return bar
    }

    private fun buildBraveBottomNav(ctx: Context, heightDp: Float = 48f): LinearLayout {
        val nav = createSwipeToolbarRow(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, YueTheme.dp(ctx, heightDp))
        }
        fun slot(v: View) = nav.addView(v, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f))
        backBtn = makeIconBtn(ctx, YueIcons.BACK, ctx.getString(R.string.back), { callbacks.onBackLongClicked() }) { callbacks.onBackClicked() }
        fwdBtn = makeIconBtn(ctx, YueIcons.FORWARD, ctx.getString(R.string.forward)) { callbacks.onForwardClicked() }
        homeBtn = makeIconBtn(ctx, YueIcons.HOME, ctx.getString(R.string.home), { callbacks.onHomeLongClicked() }) { callbacks.onHomeClicked() }
        menuBtn = makeIconBtn(ctx, YueIcons.MENU, ctx.getString(R.string.settings), { callbacks.onMenuLongClicked() }) { v -> callbacks.onMenuClicked(v) }
        slot(backBtn!!)
        slot(fwdBtn!!)
        slot(homeBtn!!)
        slot(buildTabCounterBtn(ctx))
        slot(menuBtn!!)
        return nav
    }

    private fun buildOmniboxPill(ctx: Context, compact: Boolean): LinearLayout {
        val pill = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = if (compact) {
    YueGlass.chip(ctx, palette.pillBg, 18f, palette.isDark, 0.6f)
} else {
    YueTheme.rounded(palette.pillBg, 20f, ctx)
}
            setPadding(YueTheme.dp(ctx, 6f), 0, YueTheme.dp(ctx, 4f), 0)
        }
        securityIcon = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.CENTER
            setImageDrawable(YueIcons.stroke(ctx, YueIcons.SEARCH, palette.textSecondary, 16f))
            background = YueTheme.ripple(ctx, Color.TRANSPARENT, 16f, palette.isDark)
            layoutParams = LinearLayout.LayoutParams(YueTheme.dp(ctx, 32f), YueTheme.dp(ctx, 32f))
            setOnClickListener { callbacks.onSecurityBadgeClicked() }
        }
        addressTv = YueTheme.text(ctx, ctx.getString(R.string.omnibox_hint), 14f, palette.textSecondary).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            gravity = Gravity.CENTER_VERTICAL
            setPadding(YueTheme.dp(ctx, 4f), 0, YueTheme.dp(ctx, 4f), 0)
            setOnClickListener { callbacks.onOmniboxClicked() }
            setOnLongClickListener {
                callbacks.onCopyCurrentUrl()
                true
            }
        }
        pipChipBtn = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.CENTER
            setImageDrawable(YueIcons.stroke(ctx, YueIcons.PIP, palette.accent, 16f))
            background = YueTheme.ripple(ctx, palette.accentSoft, 12f, palette.isDark)
            contentDescription = ctx.getString(R.string.pip_enter)
            visibility = View.GONE
            setOnClickListener { callbacks.onPipChipClicked() }
        }
        reloadBtn = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.CENTER
            setImageDrawable(YueIcons.stroke(ctx, YueIcons.RELOAD, palette.textSecondary, 16f))
            background = YueTheme.ripple(ctx, Color.TRANSPARENT, 16f, palette.isDark)
            layoutParams = LinearLayout.LayoutParams(YueTheme.dp(ctx, 32f), YueTheme.dp(ctx, 32f))
            setOnClickListener { callbacks.onReloadOrStopClicked() }
        }

        pill.addView(securityIcon)
        pill.addView(addressTv, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f))
        pill.addView(pipChipBtn, LinearLayout.LayoutParams(YueTheme.dp(ctx, 28f), YueTheme.dp(ctx, 26f)).apply {
            marginEnd = YueTheme.dp(ctx, 4f)
        })
        pill.addView(reloadBtn)
        return pill
    }

    private fun buildTabCounterBtn(ctx: Context): FrameLayout {
        val box = YueTheme.text(ctx, "1", 11f, palette.textPrimary, medium = true).apply {
            gravity = Gravity.CENTER
            background = YueTheme.rounded(Color.TRANSPARENT, 5.5f, ctx, palette.textPrimary, 1.55f)
        }
        tabCountTv = box
        return FrameLayout(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(YueTheme.dp(ctx, 44f), YueTheme.dp(ctx, 48f))
            background = YueTheme.ripple(ctx, Color.TRANSPARENT, 22f, palette.isDark)
            addView(box, FrameLayout.LayoutParams(YueTheme.dp(ctx, 20f), YueTheme.dp(ctx, 20f), Gravity.CENTER))
            setOnClickListener { callbacks.onTabSwitcherClicked() }
            setOnLongClickListener {
                callbacks.onTabSwitcherLongClicked()
                true
            }
        }
    }

    private fun makeIconBtn(
        ctx: Context,
        iconPath: String,
        desc: String,
        onLongClick: (() -> Unit)? = null,
        onClick: (View) -> Unit
    ): ImageView {
        return ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.CENTER
            setImageDrawable(YueIcons.stroke(ctx, iconPath, palette.textPrimary, 20f))
            background = YueTheme.ripple(ctx, Color.TRANSPARENT, 20f, palette.isDark)
            contentDescription = desc
            layoutParams = LinearLayout.LayoutParams(YueTheme.dp(ctx, 44f), YueTheme.dp(ctx, 46f))
            setOnClickListener { onClick(this) }
            if (onLongClick != null) {
                setOnLongClickListener {
                    onLongClick()
                    true
                }
            }
        }
    }

    fun setScrollHidden(hidden: Boolean) {
        if (scrollHidden == hidden) return
        scrollHidden = hidden
        val topTarget = if (hidden && topSlot.childCount > 0) {
            -(topSlot.height + YueTheme.dp(topSlot.context, 24f)).toFloat().coerceAtLeast(YueTheme.dpF(topSlot.context, 100f))
        } else 0f
        val botTarget = if (hidden && bottomSlot.childCount > 0) {
            val extra = YueTheme.dp(bottomSlot.context, 36f)
            (bottomSlot.height + extra).toFloat().coerceAtLeast(YueTheme.dpF(bottomSlot.context, 120f))
        } else 0f
        topSlot.animate().translationY(topTarget).setDuration(180L).start()
        bottomSlot.animate().translationY(botTarget).setDuration(180L).start()
    }

    fun resetScrollVisibility() {
        scrollHidden = false
        topSlot.animate().cancel()
        bottomSlot.animate().cancel()
        topSlot.translationY = 0f
        bottomSlot.translationY = 0f
    }

    private fun createSwipeToolbarRow(ctx: Context): LinearLayout {
        val touchSlop = ViewConfiguration.get(ctx).scaledTouchSlop
        val minSwipe = YueTheme.dp(ctx, 56f)
        return object : LinearLayout(ctx) {
            private var downX = 0f
            private var downY = 0f
            private var swiping = false

            override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
                when (ev.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        downX = ev.x
                        downY = ev.y
                        swiping = false
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = ev.x - downX
                        val dy = ev.y - downY
                        if (abs(dx) > touchSlop && abs(dx) > abs(dy) * 1.35f) {
                            swiping = true
                            return true
                        }
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> swiping = false
                }
                return super.onInterceptTouchEvent(ev)
            }

            override fun onTouchEvent(ev: MotionEvent): Boolean {
                when (ev.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        downX = ev.x
                        downY = ev.y
                        return true
                    }
                    MotionEvent.ACTION_UP -> {
                        val dx = ev.x - downX
                        val dy = ev.y - downY
                        if (abs(dx) > minSwipe && abs(dx) > abs(dy) * 1.4f) {
                            callbacks.onSwipeTabDelta(if (dx < 0) 1 else -1)
                        }
                        swiping = false
                        return true
                    }
                    MotionEvent.ACTION_CANCEL -> swiping = false
                }
                return super.onTouchEvent(ev)
            }
        }
    }

    fun updateState(
        ctx: Context,
        displayHost: String,
        isNtp: Boolean,
        isHttps: Boolean,
        sslBypassed: Boolean,
        isLoading: Boolean,
        progress: Int,
        tabCount: Int,
        canGoBack: Boolean,
        canGoForward: Boolean,
        videoPlaying: Boolean = false,
        shieldsActive: Boolean = false
    ) {
        addressTv?.apply {
            text = if (isNtp || displayHost.isEmpty()) ctx.getString(R.string.omnibox_hint) else displayHost
            setTextColor(if (isNtp) palette.textSecondary else palette.textPrimary)
        }
        val braveShieldOn = preset == BrowserLayoutPreset.BRAVE_COMPACT && !isNtp && !sslBypassed && isHttps && shieldsActive
        val secPath = when {
            isNtp -> YueIcons.SEARCH
            sslBypassed -> YueIcons.WARN
            braveShieldOn -> YueIcons.SHIELD
            isHttps -> YueIcons.LOCK
            else -> YueIcons.WARN
        }
        val secColor = when {
            sslBypassed -> palette.danger
            !isNtp && !isHttps -> palette.danger
            braveShieldOn -> palette.accent
            else -> palette.textSecondary
        }
        securityIcon?.apply {
            setImageDrawable(YueIcons.stroke(ctx, secPath, secColor, 17f))
            background = YueTheme.ripple(ctx, if (braveShieldOn) palette.accentSoft else Color.TRANSPARENT, 16f, palette.isDark)
        }
        reloadBtn?.apply {
            visibility = if (isNtp) View.GONE else View.VISIBLE
            setImageDrawable(YueIcons.stroke(ctx, if (isLoading) YueIcons.CLOSE else YueIcons.RELOAD, palette.textSecondary, 17f))
        }
        pipChipBtn?.visibility = if (videoPlaying && !isNtp) View.VISIBLE else View.GONE
        tabCountTv?.text = if (tabCount > 99) "99+" else tabCount.toString()
        backBtn?.apply {
            val showHomeWhenCantBack = backDoublesAsHome()
            val path = if (showHomeWhenCantBack && !canGoBack) YueIcons.HOME else YueIcons.BACK
            setImageDrawable(YueIcons.stroke(ctx, path, palette.textPrimary, 20f))
            alpha = if (canGoBack || showHomeWhenCantBack) 1f else 0.35f
        }
        fwdBtn?.alpha = if (canGoForward) 1f else 0.35f

        val track = progressTrack ?: return
        val fill = progressFill ?: return
        if (isLoading && progress in 1..99) {
            track.visibility = View.VISIBLE
            track.post {
                val w = (track.width * (progress / 100f)).toInt().coerceAtLeast(1)
                fill.layoutParams = FrameLayout.LayoutParams(w, FrameLayout.LayoutParams.MATCH_PARENT)
            }
        } else {
            track.visibility = if (preset == BrowserLayoutPreset.TICH_PHONG_ZEN) View.GONE else View.INVISIBLE
        }
    }
}
