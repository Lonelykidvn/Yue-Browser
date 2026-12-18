package vn.tp.yue.ui

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.widget.CheckBox
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.webkit.WebViewCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import vn.tp.yue.R
import vn.tp.yue.core.ExternalAppLauncher
import vn.tp.yue.core.UserAgentManager
import vn.tp.yue.core.WindowInsetsControllerCompat
import vn.tp.yue.data.YueBackupManager
import vn.tp.yue.data.YuePrefsClient
import vn.tp.yue.dns.YueSecureDnsActivity
import vn.tp.yue.downloads.YueDownloadsActivity
import vn.tp.yue.ecosystem.YueDonatePage
import vn.tp.yue.ecosystem.YueEcosystemPage
import vn.tp.yue.ota.YueOtaUpdater
import vn.tp.yue.shields.YueShieldsActivity
import vn.tp.yue.userscripts.YueUserscriptsActivity
import java.io.File
import java.io.FileOutputStream
import java.text.DateFormat
import java.util.Date

/**
 * Enterprise-grade Multi-Page Settings Architecture (MagicOS 11 × Brave × Tịch Phong):
 * - Full back-stack drill-down navigation across 8 dedicated screens:
 *   ROOT Hub -> Appearance & Layout, Search & Browsing, Language, Privacy & Site Data,
 *   Media & Background Play, Downloads & Storage, and About Yue (with live WebView & ABI specs).
 * - In-page visual Theme swatches, Cổ Phong Accent palette dots, and crisp SVG radio checkmarks.
 * - Zero external UI framework bloat (pure Android SDK Views + YueIcons SVG engine).
 */
class YueSettingsActivity : Activity() {

    private enum class Page {
        ROOT,
        APPEARANCE,
        NEW_TAB,
        GESTURES,
        BROWSING,
        LANGUAGE,
        PRIVACY,
        SITE_PERMISSIONS,
        MEDIA,
        STORAGE,
        ECOSYSTEM,
        DONATE,
        ABOUT
    }

    private lateinit var palette: YueTheme.Palette
    private lateinit var rootView: LinearLayout
    private lateinit var topBar: LinearLayout
    private lateinit var topTitleTv: TextView
    private lateinit var scrollView: ScrollView
    private lateinit var listCol: LinearLayout
    private var isTwoPaneWide: Boolean = false
    private var leftRailContainer: LinearLayout? = null
    private var leftRailScroll: ScrollView? = null
    private var currentPage: Page = Page.ROOT
    private var launchedDirectlyToSubPage: Boolean = false
    // Predictive back between a sub-page and the settings hub (Android 13+/14+)
    private var settingsSwipe: YueMotion.PageSwipe? = null
    private var backReg: YueBack.Registration? = null

    private fun hasSubPageBack(): Boolean =
        !isTwoPaneWide && currentPage != Page.ROOT && !launchedDirectlyToSubPage
    private val ecoSessionState = YueEcosystemPage.SessionState()
    private val uiScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onDestroy() {
        backReg?.release()
        uiScope.cancel()
        super.onDestroy()
    }

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(YueLocaleHelper.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val deepKey = intent?.getStringExtra(EXTRA_INITIAL_PAGE)
        if (savedInstanceState != null) {
            currentPage = Page.entries.getOrElse(savedInstanceState.getInt(STATE_PAGE, 0)) { Page.ROOT }
            launchedDirectlyToSubPage = savedInstanceState.getBoolean(STATE_DIRECT, false)
        } else if (!deepKey.isNullOrEmpty()) {
            currentPage = parsePageKey(deepKey)
            launchedDirectlyToSubPage = currentPage != Page.ROOT
        } else if (YueTheme.isWideScreen(this)) {
            currentPage = Page.APPEARANCE
        }
        rebuildShell()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(STATE_PAGE, currentPage.ordinal)
        outState.putBoolean(STATE_DIRECT, launchedDirectlyToSubPage)
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        val next = YueTheme.resolve(this, false, newConfig.uiMode)
        val nextWide = YueTheme.isWideScreen(this)
        if (::listCol.isInitialized && (next != palette || nextWide != isTwoPaneWide)) {
            if (nextWide && currentPage == Page.ROOT) {
                currentPage = Page.APPEARANCE
            }
            rebuildShell(newConfig.uiMode)
        }
    }

    override fun onResume() {
        super.onResume()
        if (::listCol.isInitialized) {
            val live = YueTheme.resolve(this, false)
            if (live != palette) {
                rebuildShell()
            } else {
                renderCurrentPage(scrollToTop = false)
            }
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        when {
            !isTwoPaneWide && currentPage != Page.ROOT && !launchedDirectlyToSubPage -> navigateTo(Page.ROOT)
            else -> {
                @Suppress("DEPRECATION")
                super.onBackPressed()
            }
        }
    }

    private fun navigateTo(page: Page, animate: Boolean = true) {
        currentPage = page
        renderCurrentPage(scrollToTop = true)
        // Sub-pages glide in from the right, the hub comes back from the left
        if (animate && ::scrollView.isInitialized) YueMotion.contentIn(scrollView, if (page == Page.ROOT) -1 else 1)
        backReg?.refresh()
    }

    private fun rebuildShell(overrideUiMode: Int? = null) {
        palette = YueTheme.resolve(this, false, overrideUiMode)
        YueTheme.applySystemBars(this, palette)
        val canvasBg = YueTheme.settingsCanvas(palette)

        rootView = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        WindowInsetsControllerCompat.applySystemInsets(rootView, applyTop = true, applyBottom = true)

        topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(
                YueTheme.dp(this@YueSettingsActivity, 8f),
                YueTheme.dp(this@YueSettingsActivity, 10f),
                YueTheme.dp(this@YueSettingsActivity, 16f),
                YueTheme.dp(this@YueSettingsActivity, 10f)
            )
        }
        val backBtn = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER
            setImageDrawable(YueIcons.stroke(this@YueSettingsActivity, YueIcons.BACK, palette.textPrimary, 20f))
            background = YueTheme.ripple(this@YueSettingsActivity, Color.TRANSPARENT, 22f, palette.isDark)
            contentDescription = getString(R.string.back)
            layoutParams = LinearLayout.LayoutParams(
                YueTheme.dp(this@YueSettingsActivity, 44f),
                YueTheme.dp(this@YueSettingsActivity, 44f)
            )
            setOnClickListener {
                when {
                    !isTwoPaneWide && currentPage != Page.ROOT && !launchedDirectlyToSubPage -> navigateTo(Page.ROOT)
                    else -> finish()
                }
            }
        }
        topTitleTv = YueTheme.text(this, getString(R.string.settings), 20f, palette.textPrimary, medium = true).apply {
            setPadding(YueTheme.dp(this@YueSettingsActivity, 6f), 0, 0, 0)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        topBar.addView(backBtn)
        topBar.addView(topTitleTv, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        rootView.addView(topBar)

        isTwoPaneWide = YueTheme.isWideScreen(this)
        listCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val hPad = YueTheme.dp(this@YueSettingsActivity, 16f)
            setPadding(hPad, YueTheme.dp(this@YueSettingsActivity, 4f), hPad, YueTheme.dp(this@YueSettingsActivity, 28f))
        }
        scrollView = YueTheme.createScrollView(this, listCol, maxWidthDp = 680f)
        if (isTwoPaneWide) {
            if (currentPage == Page.ROOT) {
                currentPage = Page.APPEARANCE
            }
            val bodyRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
            }
            val railCol = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                val hPad = YueTheme.dp(this@YueSettingsActivity, 12f)
                setPadding(hPad, YueTheme.dp(this@YueSettingsActivity, 4f), hPad, YueTheme.dp(this@YueSettingsActivity, 24f))
            }
            leftRailContainer = railCol
            val railScroll = ScrollView(this).apply {
                isVerticalScrollBarEnabled = false
                addView(railCol)
            }
            leftRailScroll = railScroll
            bodyRow.addView(
                railScroll,
                LinearLayout.LayoutParams(YueTheme.dp(this, 256f), LinearLayout.LayoutParams.MATCH_PARENT)
            )
            bodyRow.addView(
                View(this).apply { setBackgroundColor(palette.divider) },
                LinearLayout.LayoutParams(YueTheme.dp(this, 1f).coerceAtLeast(1), LinearLayout.LayoutParams.MATCH_PARENT)
            )
            bodyRow.addView(
                scrollView,
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
            )
            rootView.addView(bodyRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        } else {
            leftRailContainer = null
            leftRailScroll = null
            rootView.addView(scrollView, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        }
        setContentView(YueScreenBackdrop.wrap(this, palette, rootView))
        renderCurrentPage(scrollToTop = false)
        settingsSwipe = YueMotion.PageSwipe(scrollView)
        if (backReg == null) {
            backReg = YueBack.register(this, object : YueBack.Handler {
                override fun canHandle() = hasSubPageBack()
                override fun onStart(fromLeftEdge: Boolean) { settingsSwipe?.start(fromLeftEdge) }
                override fun onProgress(progress: Float) { settingsSwipe?.progress(progress) }
                override fun onCancel() { settingsSwipe?.cancel() }
                override fun onBack() {
                    val sw = settingsSwipe
                    if (sw != null) sw.commit { navigateTo(Page.ROOT, animate = false) } else navigateTo(Page.ROOT)
                }
            })
        }
        backReg?.refresh()
    }

    private fun renderCurrentPage(scrollToTop: Boolean) {
        if (isTwoPaneWide) {
            renderLeftRail()
        }
        listCol.removeAllViews()
        topTitleTv.text = when (currentPage) {
            Page.ROOT -> getString(R.string.settings)
            Page.APPEARANCE -> getString(R.string.settings_appearance)
            Page.NEW_TAB -> getString(R.string.settings_new_tab_page)
            Page.GESTURES -> getString(R.string.settings_gestures)
            Page.BROWSING -> getString(R.string.settings_browsing)
            Page.LANGUAGE -> getString(R.string.language)
            Page.PRIVACY -> getString(R.string.settings_privacy)
            Page.SITE_PERMISSIONS -> getString(R.string.settings_site_permissions)
            Page.MEDIA -> getString(R.string.settings_media)
            Page.STORAGE -> getString(R.string.settings_storage)
            Page.ECOSYSTEM -> getString(R.string.ecosystem_subscreen_title)
            Page.DONATE -> getString(R.string.donate_header_title)
            Page.ABOUT -> getString(R.string.settings_about)
        }
        when (currentPage) {
            Page.ROOT -> renderRootHub()
            Page.APPEARANCE -> renderAppearancePage()
            Page.NEW_TAB -> renderNewTabPage()
            Page.GESTURES -> renderGesturesPage()
            Page.BROWSING -> renderBrowsingPage()
            Page.LANGUAGE -> renderLanguagePage()
            Page.PRIVACY -> renderPrivacyPage()
            Page.SITE_PERMISSIONS -> renderSitePermissionsPage()
            Page.MEDIA -> renderMediaPage()
            Page.STORAGE -> renderStoragePage()
            Page.ECOSYSTEM -> YueEcosystemPage.render(
                act = this,
                listCol = listCol,
                palette = palette,
                uiScope = uiScope,
                state = ecoSessionState,
                onRefresh = { if (currentPage == Page.ECOSYSTEM) renderCurrentPage(scrollToTop = false) },
                onOpenUrl = ::openUrlInBrowser
            )
            Page.DONATE -> YueDonatePage.render(this, listCol, palette, uiScope)
            Page.ABOUT -> YueAboutPage.render(
                act = this,
                listCol = listCol,
                palette = palette,
                uiScope = uiScope,
                onRefresh = { if (currentPage == Page.ABOUT) renderCurrentPage(scrollToTop = false) },
                onOpenUrl = ::openUrlInBrowser
            )
        }
        if (scrollToTop) {
            scrollView.post { scrollView.scrollTo(0, 0) }
        }
    }

    private fun renderLeftRail() {
        val rail = leftRailContainer ?: return
        rail.removeAllViews()

        fun addRailHeader(title: String) {
            rail.addView(YueTheme.text(this, title.uppercase(), 11f, palette.textSecondary, medium = true).apply {
                letterSpacing = 0.06f
                setPadding(
                    YueTheme.dp(this@YueSettingsActivity, 12f),
                    YueTheme.dp(this@YueSettingsActivity, 12f),
                    YueTheme.dp(this@YueSettingsActivity, 8f),
                    YueTheme.dp(this@YueSettingsActivity, 6f)
                )
            })
        }

        fun addRailItem(iconKey: String, title: String, page: Page? = null, onClick: (() -> Unit)? = null) {
            val active = page != null && currentPage == page
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                val hPad = YueTheme.dp(this@YueSettingsActivity, 12f)
                val vPad = YueTheme.dp(this@YueSettingsActivity, 10f)
                setPadding(hPad, vPad, hPad, vPad)
                background = if (active) {
                    YueTheme.ripple(this@YueSettingsActivity, palette.accentSoft, 12f, palette.isDark)
                } else {
                    YueTheme.ripple(this@YueSettingsActivity, Color.TRANSPARENT, 12f, palette.isDark)
                }
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    bottomMargin = YueTheme.dp(this@YueSettingsActivity, 2f)
                }
                setOnClickListener {
                    if (onClick != null) onClick()
                    else if (page != null && currentPage != page) navigateTo(page)
                }
            }
            val icon = ImageView(this).apply {
                scaleType = ImageView.ScaleType.CENTER_INSIDE
                setImageDrawable(YueIcons.stroke(this@YueSettingsActivity, iconKey, if (active) palette.accent else palette.textSecondary, 18f))
            }
            val label = YueTheme.text(
                this,
                title,
                14f,
                if (active) palette.accent else palette.textPrimary,
                medium = active
            ).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setPadding(YueTheme.dp(this@YueSettingsActivity, 12f), 0, 0, 0)
            }
            row.addView(icon, LinearLayout.LayoutParams(YueTheme.dp(this, 20f), YueTheme.dp(this, 20f)))
            row.addView(label, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            rail.addView(row)
        }

        addRailHeader(getString(R.string.settings_sec_basics))
        addRailItem(YueIcons.LAYOUT, getString(R.string.settings_appearance), Page.APPEARANCE)
        addRailItem(YueIcons.HOME, getString(R.string.settings_new_tab_page), Page.NEW_TAB)
        addRailItem(YueIcons.GESTURE, getString(R.string.settings_gestures), Page.GESTURES)
        addRailItem(YueIcons.SEARCH, getString(R.string.settings_browsing), Page.BROWSING)
        addRailItem(YueIcons.CODE_SCRIPT, getString(R.string.extensions_title)) {
            startActivity(Intent(this, YueUserscriptsActivity::class.java))
        }
        addRailItem(YueIcons.LANGUAGE, getString(R.string.language), Page.LANGUAGE)

        addRailHeader(getString(R.string.settings_sec_privacy))
        addRailItem(YueIcons.SHIELD, getString(R.string.shields)) {
            startActivity(Intent(this, YueShieldsActivity::class.java))
        }
        addRailItem(YueIcons.DNS, getString(R.string.secure_dns)) {
            startActivity(Intent(this, YueSecureDnsActivity::class.java))
        }
        addRailItem(YueIcons.SLIDERS, getString(R.string.settings_site_permissions), Page.SITE_PERMISSIONS)
        addRailItem(YueIcons.LOCK, getString(R.string.settings_privacy), Page.PRIVACY)

        addRailHeader(getString(R.string.settings_sec_media))
        addRailItem(YueIcons.HEADPHONES, getString(R.string.settings_media), Page.MEDIA)
        addRailItem(YueIcons.STORAGE, getString(R.string.settings_storage), Page.STORAGE)
        addRailItem(YueIcons.EXTERNAL, getString(R.string.settings_default_browser)) {
            openDefaultBrowserSettings()
        }

        addRailHeader(getString(R.string.settings_group_project))
        addRailItem(YueIcons.MOSAIC, getString(R.string.settings_ecosystem_title), Page.ECOSYSTEM)
        addRailItem(YueIcons.HEART, getString(R.string.settings_donate_title), Page.DONATE)
        addRailItem(YueIcons.INFO, getString(R.string.settings_about), Page.ABOUT)
    }

    // -------------------------------------------------------------------------
    // PAGE 0: ROOT HUB (Structured Enterprise Settings Directory)
    // -------------------------------------------------------------------------
    private fun renderRootHub() {
        val curLayout = BrowserLayoutPreset.fromId(YuePrefsClient.getInt(this, YuePrefsClient.KEY_LAYOUT_PRESET, BrowserLayoutPreset.DEFAULT.id))
        val curTheme = YuePrefsClient.getInt(this, YuePrefsClient.KEY_THEME_MODE, YueTheme.MODE_SYSTEM)
        val curLang = YuePrefsClient.getString(this, YuePrefsClient.KEY_LANGUAGE, YueLocaleHelper.LANG_SYSTEM)
        val curSe = YuePrefsClient.getString(this, YuePrefsClient.KEY_SEARCH_ENGINE, "google")
        val blockedTotal = YuePrefsClient.getLong(this, YuePrefsClient.KEY_SHIELDS_TOTAL_BLOCKED, 0L)
        val dnsOn = YuePrefsClient.getBool(this, YuePrefsClient.KEY_DNS_ENABLED, false)
        val bgOn = YuePrefsClient.getBool(this, YuePrefsClient.KEY_BG_PLAY, true)

        // Section 1: Basics
        addSectionHeader(getString(R.string.settings_sec_basics))
        val basicsCard = startCardGroup()
        appendToCard(basicsCard, buildNavRow(
            YueIcons.LAYOUT,
            getString(R.string.settings_appearance),
            "${getString(curLayout.titleRes).substringBefore(" (")} · ${themeLabel(curTheme)}"
        ) { navigateTo(Page.APPEARANCE) })
        appendToCard(basicsCard, buildNavRow(
            YueIcons.HOME,
            getString(R.string.settings_new_tab_page),
            getString(R.string.settings_new_tab_page_desc)
        ) { navigateTo(Page.NEW_TAB) })
        appendToCard(basicsCard, buildNavRow(
            YueIcons.GESTURE,
            getString(R.string.settings_gestures),
            getString(R.string.settings_gestures_desc)
        ) { navigateTo(Page.GESTURES) })
        appendToCard(basicsCard, buildNavRow(
            YueIcons.SEARCH,
            getString(R.string.settings_browsing),
            "${searchEngineLabel(curSe)} \u2022 ${uaPresetLabel(YuePrefsClient.getString(this, YuePrefsClient.KEY_UA_PRESET, UserAgentManager.PRESET_DEFAULT))}"
        ) { navigateTo(Page.BROWSING) })
        val activeExt = YuePrefsClient.loadUserscripts(this).count { it.enabled }
        appendToCard(basicsCard, buildNavRow(
            YueIcons.CODE_SCRIPT,
            getString(R.string.extensions_title),
            if (activeExt > 0) "$activeExt ${getString(R.string.extensions_active_count)}" else getString(R.string.extensions_desc)
        ) { startActivity(Intent(this, YueUserscriptsActivity::class.java)) })
        appendToCard(basicsCard, buildNavRow(
            YueIcons.LANGUAGE,
            getString(R.string.language),
            languageLabel(curLang)
        ) { navigateTo(Page.LANGUAGE) })
        listCol.addView(basicsCard)

        // Section 2: Privacy & Security
        addSectionHeader(getString(R.string.settings_sec_privacy))
        val privacyCard = startCardGroup()
        appendToCard(privacyCard, buildNavRow(
            YueIcons.SHIELD,
            getString(R.string.shields),
            getString(R.string.shields_summary_blocked, blockedTotal)
        ) { startActivity(Intent(this, YueShieldsActivity::class.java)) })
        appendToCard(privacyCard, buildNavRow(
            YueIcons.DNS,
            getString(R.string.secure_dns),
            if (dnsOn) dnsProviderLabel() else getString(R.string.dns_off)
        ) { startActivity(Intent(this, YueSecureDnsActivity::class.java)) })
        val siteRuleCount = YuePrefsClient.loadAllSiteSettings(this).count { hasCustomSiteOverrides(it.setting) }
        appendToCard(privacyCard, buildNavRow(
            YueIcons.SLIDERS,
            getString(R.string.settings_site_permissions),
            if (siteRuleCount > 0) getString(R.string.settings_site_permissions_count, siteRuleCount)
            else getString(R.string.settings_site_permissions_desc)
        ) { navigateTo(Page.SITE_PERMISSIONS) })
        appendToCard(privacyCard, buildNavRow(
            YueIcons.LOCK,
            getString(R.string.settings_privacy),
            getString(R.string.settings_privacy_desc)
        ) { navigateTo(Page.PRIVACY) })
        listCol.addView(privacyCard)

        // Section 3: Media & System
        addSectionHeader(getString(R.string.settings_sec_media))
        val mediaCard = startCardGroup()
        appendToCard(mediaCard, buildNavRow(
            YueIcons.HEADPHONES,
            getString(R.string.settings_media),
            if (bgOn) getString(R.string.settings_media_desc) else "${getString(R.string.background_play)}: ${getString(R.string.status_off)}"
        ) { navigateTo(Page.MEDIA) })
        appendToCard(mediaCard, buildNavRow(
            YueIcons.STORAGE,
            getString(R.string.settings_storage),
            getString(R.string.settings_storage_desc)
        ) { navigateTo(Page.STORAGE) })
        appendToCard(mediaCard, buildNavRow(
            YueIcons.EXTERNAL,
            getString(R.string.settings_default_browser),
            getString(R.string.settings_default_browser_desc)
        ) { openDefaultBrowserSettings() })
        listCol.addView(mediaCard)

        // Section 4: Project, Ecosystem & Support
        addSectionHeader(getString(R.string.settings_group_project))
        val aboutCard = startCardGroup()
        appendToCard(aboutCard, buildNavRow(
            YueIcons.MOSAIC,
            getString(R.string.settings_ecosystem_title),
            getString(R.string.settings_ecosystem_desc)
        ) { navigateTo(Page.ECOSYSTEM) })
        appendToCard(aboutCard, buildNavRow(
            YueIcons.HEART,
            getString(R.string.settings_donate_title),
            getString(R.string.settings_donate_desc)
        ) { navigateTo(Page.DONATE) })
        appendToCard(aboutCard, buildNavRow(
            YueIcons.INFO,
            getString(R.string.settings_about),
            getString(R.string.about_version, appVersionName())
        ) { navigateTo(Page.ABOUT) })
        listCol.addView(aboutCard)
    }

    // -------------------------------------------------------------------------
    // PAGE 1: APPEARANCE & LAYOUT (SVG Hero + Visual Phone Wireframes + Swatches)
    // -------------------------------------------------------------------------
    private fun renderAppearancePage() {
        addHeroBanner(YueIllustrations.HeroType.APPEARANCE)

        // 1. Visual 2-Column SVG Smartphone Wireframe Layout Studio
        addSectionHeader(getString(R.string.layout_preset))
        val curLayoutId = YuePrefsClient.getInt(this, YuePrefsClient.KEY_LAYOUT_PRESET, BrowserLayoutPreset.DEFAULT.id)
        val presets = BrowserLayoutPreset.entries
        val gap = YueTheme.dp(this, 10f)
        val layoutCols = if (YueTheme.isWideScreen(this)) 3 else 2
        var i = 0
        while (i < presets.size) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    bottomMargin = gap
                }
            }
            for (c in 0 until layoutCols) {
                if (i + c < presets.size) {
                    val preset = presets[i + c]
                    val card = buildLayoutWireframeCard(preset, preset.id == curLayoutId)
                    row.addView(card, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                        if (c > 0) marginStart = gap / 2
                        if (c < layoutCols - 1) marginEnd = gap / 2
                    })
                } else {
                    row.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f).apply {
                        if (c > 0) marginStart = gap / 2
                        if (c < layoutCols - 1) marginEnd = gap / 2
                    })
                }
            }
            listCol.addView(row)
            i += layoutCols
        }

        val tabletUiCard = startCardGroup()
        appendToCard(tabletUiCard, buildSwitchRow(
            YueIcons.LAYOUT,
            getString(R.string.auto_tablet_ui_title),
            getString(R.string.auto_tablet_ui_desc),
            YuePrefsClient.getBool(this, YuePrefsClient.KEY_AUTO_TABLET_UI, true)
        ) { checked ->
            YuePrefsClient.putBool(this, YuePrefsClient.KEY_AUTO_TABLET_UI, checked)
            setResult(RESULT_OK)
        })
        listCol.addView(tabletUiCard)

        // 2. Tool Menu Display Style (Vertical Collapsible default / Via Horizontal Pager / Full Grid)
        addSectionHeader(getString(R.string.menu_style_title))
        val curMenuStyle = YuePrefsClient.getInt(this, YuePrefsClient.KEY_MENU_STYLE, YueSheets.MENU_STYLE_COLLAPSIBLE)
        val menuStyleCard = startCardGroup()
        val menuStyles = listOf(
            Triple(YueSheets.MENU_STYLE_COLLAPSIBLE, R.string.menu_style_collapsible, R.string.menu_style_collapsible_desc),
            Triple(YueSheets.MENU_STYLE_VIA_PAGER, R.string.menu_style_via_pager, R.string.menu_style_via_pager_desc),
            Triple(YueSheets.MENU_STYLE_FULL, R.string.menu_style_full, R.string.menu_style_full_desc)
        )
        for ((mode, titleRes, descRes) in menuStyles) {
            appendToCard(menuStyleCard, buildRadioRow(getString(titleRes), getString(descRes), mode == curMenuStyle) {
                YuePrefsClient.putInt(this, YuePrefsClient.KEY_MENU_STYLE, mode)
                renderCurrentPage(scrollToTop = false)
            })
        }
        listCol.addView(menuStyleCard)

        // 2b. Tab Switcher Display Mode (2x2 Visual SVG Phone Wireframes)
        addSectionHeader(getString(R.string.tab_view_mode_title))
        val curTabMode = YuePrefsClient.getInt(this, YuePrefsClient.KEY_TAB_VIEW_MODE, YueTabSwitcherView.MODE_GRID).coerceIn(0, 3)
        val tabModeItems = listOf(
            YueTabSwitcherView.MODE_GRID to getString(R.string.tab_view_grid),
            YueTabSwitcherView.MODE_VERTICAL_CARDS to getString(R.string.tab_view_vertical),
            YueTabSwitcherView.MODE_HORIZONTAL to getString(R.string.tab_view_horizontal),
            YueTabSwitcherView.MODE_COMPACT_LIST to getString(R.string.tab_view_list)
        )
        var tIdx = 0
        val tabCols = if (YueTheme.isWideScreen(this)) 4 else 2
        while (tIdx < tabModeItems.size) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = gap }
            }
            for (c in 0 until tabCols) {
                if (tIdx + c < tabModeItems.size) {
                    val (modeId, modeLabel) = tabModeItems[tIdx + c]
                    val sel = modeId == curTabMode
                    val card = buildWireframeCard(
                        YueIllustrations.tabViewWireframe(this, modeId, palette, sel),
                        modeLabel,
                        "",
                        sel
                    ) {
                        YuePrefsClient.putInt(this, YuePrefsClient.KEY_TAB_VIEW_MODE, modeId)
                        setResult(RESULT_OK)
                        renderCurrentPage(scrollToTop = false)
                    }
                    row.addView(card, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                        if (c > 0) marginStart = gap / 2
                        if (c < tabCols - 1) marginEnd = gap / 2
                    })
                } else {
                    row.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f).apply {
                        if (c > 0) marginStart = gap / 2
                        if (c < tabCols - 1) marginEnd = gap / 2
                    })
                }
            }
            listCol.addView(row)
            tIdx += tabCols
        }

        // 3. Cổ Phong Accent Palette Visual Swatch Bar
        addSectionHeader(getString(R.string.accent_color))
        val curAccent = YuePrefsClient.getInt(this, YuePrefsClient.KEY_ACCENT_PALETTE, YueTheme.ACCENT_TP_TEAL)
        val accents = listOf(
            Triple(YueTheme.ACCENT_TP_TEAL, if (palette.isDark) 0xFF7BD1D8.toInt() else 0xFF1A6E7A.toInt(), getString(R.string.accent_tp_teal).substringBefore(" (")),
            Triple(YueTheme.ACCENT_BLUE, if (palette.isDark) 0xFF82B4FF.toInt() else 0xFF1E6CE5.toInt(), getString(R.string.accent_blue).substringBefore(" (")),
            Triple(YueTheme.ACCENT_CRIMSON, if (palette.isDark) 0xFFF28B82.toInt() else 0xFFC23B3B.toInt(), getString(R.string.accent_crimson).substringBefore(" (")),
            Triple(YueTheme.ACCENT_JADE, if (palette.isDark) 0xFF6FD0A5.toInt() else 0xFF1C7C59.toInt(), getString(R.string.accent_jade).substringBefore(" (")),
            Triple(YueTheme.ACCENT_VIOLET, if (palette.isDark) 0xFFC4B5F4.toInt() else 0xFF63559B.toInt(), getString(R.string.accent_violet).substringBefore(" ("))
        )
        val swatchCard = startCardGroup()
        val swatchRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(
                YueTheme.dp(this@YueSettingsActivity, 10f),
                YueTheme.dp(this@YueSettingsActivity, 16f),
                YueTheme.dp(this@YueSettingsActivity, 10f),
                YueTheme.dp(this@YueSettingsActivity, 14f)
            )
        }
        for ((id, color, shortLabel) in accents) {
            val selected = id == curAccent
            val cell = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                background = YueTheme.ripple(this@YueSettingsActivity, Color.TRANSPARENT, 14f, palette.isDark)
                setPadding(YueTheme.dp(this@YueSettingsActivity, 2f), YueTheme.dp(this@YueSettingsActivity, 4f),
                    YueTheme.dp(this@YueSettingsActivity, 2f), YueTheme.dp(this@YueSettingsActivity, 4f))
                val ring = ImageView(this@YueSettingsActivity).apply {
                    scaleType = ImageView.ScaleType.CENTER
                    background = YueTheme.rounded(
                        color,
                        20f,
                        this@YueSettingsActivity,
                        if (selected) palette.textPrimary else 0,
                        if (selected) 2f else 0f
                    )
                    if (selected) {
                        setImageDrawable(YueIcons.stroke(this@YueSettingsActivity, YueIcons.CHECK, YueTheme.contrastOn(color), 18f, 2.2f))
                    }
                }
                addView(ring, LinearLayout.LayoutParams(
                    YueTheme.dp(this@YueSettingsActivity, 38f),
                    YueTheme.dp(this@YueSettingsActivity, 38f)
                ))
                addView(YueTheme.text(this@YueSettingsActivity, shortLabel, 10.5f,
                    if (selected) palette.accent else palette.textSecondary, medium = selected).apply {
                    gravity = Gravity.CENTER
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    setPadding(0, YueTheme.dp(this@YueSettingsActivity, 6f), 0, 0)
                })
                setOnClickListener {
                    YuePrefsClient.putInt(this@YueSettingsActivity, YuePrefsClient.KEY_ACCENT_PALETTE, id)
                    vn.tp.yue.userscripts.YueUserscriptEngine.invalidate()
                    setResult(RESULT_OK)
                    rebuildShell()
                }
            }
            swatchRow.addView(cell, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        }
        swatchCard.addView(swatchRow)
        listCol.addView(swatchCard)

        // 2. Surface Theme Selector (with color preview dots)
        addSectionHeader(getString(R.string.theme_mode))
        val curTheme = YuePrefsClient.getInt(this, YuePrefsClient.KEY_THEME_MODE, YueTheme.MODE_SYSTEM)
        val themes = listOf(
            Triple(YueTheme.MODE_SYSTEM, 0xFF8A94A6.toInt(), getString(R.string.theme_system)),
            Triple(YueTheme.MODE_LIGHT, 0xFFF4F6F8.toInt(), getString(R.string.theme_light)),
            Triple(YueTheme.MODE_DARK, 0xFF20242A.toInt(), getString(R.string.theme_dark)),
            Triple(YueTheme.MODE_AMOLED, 0xFF000000.toInt(), getString(R.string.theme_amoled)),
            Triple(YueTheme.MODE_TP_MIST, 0xFFE9EFE7.toInt(), getString(R.string.theme_tp_mist)),
            Triple(YueTheme.MODE_TP_INK, 0xFF142236.toInt(), getString(R.string.theme_tp_ink))
        )
        val themeCard = startCardGroup()
        for ((mode, previewColor, label) in themes) {
            appendToCard(themeCard, buildColorRadioRow(previewColor, label, mode == curTheme) {
                YuePrefsClient.putInt(this, YuePrefsClient.KEY_THEME_MODE, mode)
                vn.tp.yue.userscripts.YueUserscriptEngine.invalidate()
                setResult(RESULT_OK)
                rebuildShell()
            })
        }
        appendToCard(themeCard, buildSwitchRow(
            YueIcons.MOSAIC,
            getString(R.string.dynamic_tab_color_title),
            getString(R.string.dynamic_tab_color_desc),
            YuePrefsClient.getBool(this, YuePrefsClient.KEY_DYNAMIC_TAB_COLOR, true)
        ) { checked ->
            YuePrefsClient.putBool(this, YuePrefsClient.KEY_DYNAMIC_TAB_COLOR, checked)
            setResult(RESULT_OK)
        })
        appendToCard(themeCard, buildSwitchRow(
            YueIcons.YUE_MOON,
            getString(R.string.appearance_dark_web),
            getString(R.string.appearance_dark_web_desc),
            YuePrefsClient.getBool(this, YuePrefsClient.KEY_FORCE_DARK_WEB, true)
        ) { checked ->
            YuePrefsClient.putBool(this, YuePrefsClient.KEY_FORCE_DARK_WEB, checked)
            setResult(RESULT_OK)
        })
        listCol.addView(themeCard)
    }

    // -------------------------------------------------------------------------
    // PAGE 1a: NEW TAB PAGE (homepage elements + wallpaper)
    // -------------------------------------------------------------------------
    private fun renderNewTabPage() {
        addHeroBanner(YueIllustrations.HeroType.NEW_TAB)

        // Home button destination
        addSectionHeader(getString(R.string.homepage_sec))
        val homeCard = startCardGroup()
        val curHome = YuePrefsClient.getString(this, YuePrefsClient.KEY_HOMEPAGE_URL, "").trim()
        appendToCard(homeCard, buildNavRow(
            YueIcons.HOME,
            getString(R.string.homepage_title),
            if (curHome.isEmpty()) getString(R.string.homepage_newtab) else curHome
        ) {
            val opts = listOf(getString(R.string.homepage_newtab), getString(R.string.homepage_custom))
            YueDialogs.showSingleChoice(
                this,
                getString(R.string.homepage_title),
                opts,
                if (curHome.isEmpty()) 0 else 1,
                YueIcons.HOME,
                palette
            ) { which ->
                if (which == 0) {
                    YuePrefsClient.putString(this, YuePrefsClient.KEY_HOMEPAGE_URL, "")
                    setResult(RESULT_OK)
                    renderCurrentPage(scrollToTop = false)
                } else {
                    YueDialogs.showTextInput(
                        ctx = this,
                        title = getString(R.string.homepage_custom),
                        hint = "https://",
                        initialValue = curHome,
                        message = getString(R.string.homepage_custom_desc),
                        inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI,
                        iconPath = YueIcons.HOME,
                        palette = palette
                    ) { entered ->
                        var url = entered.trim()
                        if (url.isNotEmpty() && !url.contains("://")) url = "https://$url"
                        if (url.startsWith("https://") || url.startsWith("http://")) {
                            YuePrefsClient.putString(this, YuePrefsClient.KEY_HOMEPAGE_URL, url)
                            setResult(RESULT_OK)
                        } else {
                            Toast.makeText(this, getString(R.string.homepage_invalid), Toast.LENGTH_SHORT).show()
                        }
                        renderCurrentPage(scrollToTop = false)
                    }
                }
            }
        })
        listCol.addView(homeCard)
        addSectionHeader(getString(R.string.ntp_customize))
        val ntpCard = startCardGroup()
        appendToCard(ntpCard, buildSwitchRow(
            YueIcons.LAYOUT,
            getString(R.string.ntp_show_logo),
            getString(R.string.ntp_show_logo_desc),
            YuePrefsClient.getBool(this, YuePrefsClient.KEY_NTP_SHOW_LOGO, true)
        ) { checked ->
            YuePrefsClient.putBool(this, YuePrefsClient.KEY_NTP_SHOW_LOGO, checked)
            setResult(RESULT_OK)
        })
        appendToCard(ntpCard, buildSwitchRow(
            YueIcons.SEARCH,
            getString(R.string.ntp_show_search),
            getString(R.string.ntp_show_search_desc),
            YuePrefsClient.getBool(this, YuePrefsClient.KEY_NTP_SHOW_SEARCH, true)
        ) { checked ->
            YuePrefsClient.putBool(this, YuePrefsClient.KEY_NTP_SHOW_SEARCH, checked)
            setResult(RESULT_OK)
        })
        appendToCard(ntpCard, buildSwitchRow(
            YueIcons.BOOKMARK,
            getString(R.string.ntp_show_shortcuts),
            getString(R.string.ntp_show_shortcuts_desc),
            YuePrefsClient.getBool(this, YuePrefsClient.KEY_NTP_SHOW_SHORTCUTS, true)
        ) { checked ->
            YuePrefsClient.putBool(this, YuePrefsClient.KEY_NTP_SHOW_SHORTCUTS, checked)
            setResult(RESULT_OK)
        })
        appendToCard(ntpCard, buildSwitchRow(
            YueIcons.SHIELD,
            getString(R.string.ntp_show_telemetry),
            getString(R.string.ntp_show_telemetry_desc),
            YuePrefsClient.getBool(this, YuePrefsClient.KEY_NTP_SHOW_TELEMETRY, true)
        ) { checked ->
            YuePrefsClient.putBool(this, YuePrefsClient.KEY_NTP_SHOW_TELEMETRY, checked)
            setResult(RESULT_OK)
        })
        appendToCard(ntpCard, buildSwitchRow(
            YueIcons.IMAGE,
            getString(R.string.ntp_show_halo),
            getString(R.string.ntp_show_halo_desc),
            YuePrefsClient.getBool(this, YuePrefsClient.KEY_NTP_SHOW_HALO, true)
        ) { checked ->
            YuePrefsClient.putBool(this, YuePrefsClient.KEY_NTP_SHOW_HALO, checked)
            setResult(RESULT_OK)
        })
        listCol.addView(ntpCard)

        addSectionHeader(getString(R.string.ntp_wallpaper))
        val wpCard = startCardGroup()
        val hasWp = YuePrefsClient.getString(this, YuePrefsClient.KEY_NTP_WALLPAPER, "").isNotEmpty()
        appendToCard(wpCard, buildNavRow(
            YueIcons.IMAGE,
            getString(R.string.ntp_wallpaper_pick),
            if (hasWp) getString(R.string.settings_wallpaper_custom) else getString(R.string.settings_wallpaper_default)
        ) {
            val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "image/*"
            }
            startActivityForResult(intent, REQ_WALLPAPER)
        })
        if (hasWp) {
            appendToCard(wpCard, buildActionRow(YueIcons.TRASH, getString(R.string.ntp_wallpaper_clear), "", danger = true) {
                YuePrefsClient.putString(this, YuePrefsClient.KEY_NTP_WALLPAPER, "")
                setResult(RESULT_OK)
                renderCurrentPage(scrollToTop = false)
            })
        }
        listCol.addView(wpCard)
    }

    // -------------------------------------------------------------------------
    // PAGE 1b: GESTURES & INTERACTION (every touch behaviour in one place)
    // -------------------------------------------------------------------------
    private fun renderGesturesPage() {
        addHeroBanner(YueIllustrations.HeroType.GESTURES)

        addSectionHeader(getString(R.string.gestures_sec_scroll))
        val scrollCard = startCardGroup()
        appendToCard(scrollCard, buildSwitchRow(
            YueIcons.YUE_WIND,
            getString(R.string.smooth_fling_title),
            getString(R.string.smooth_fling_desc),
            YuePrefsClient.getBool(this, YuePrefsClient.KEY_SMOOTH_FLING, true)
        ) { checked ->
            YuePrefsClient.putBool(this, YuePrefsClient.KEY_SMOOTH_FLING, checked)
            setResult(RESULT_OK)
        })
        appendToCard(scrollCard, buildSwitchRow(
            YueIcons.LAYOUT,
            getString(R.string.auto_hide_toolbar),
            getString(R.string.auto_hide_toolbar_desc),
            YuePrefsClient.getBool(this, YuePrefsClient.KEY_AUTO_HIDE_TOOLBAR, true)
        ) { checked ->
            YuePrefsClient.putBool(this, YuePrefsClient.KEY_AUTO_HIDE_TOOLBAR, checked)
            setResult(RESULT_OK)
        })
        appendToCard(scrollCard, buildSwitchRow(
            YueIcons.RELOAD,
            getString(R.string.browsing_pull_refresh),
            getString(R.string.browsing_pull_refresh_desc),
            YuePrefsClient.getBool(this, YuePrefsClient.KEY_PULL_TO_REFRESH, true)
        ) { checked ->
            YuePrefsClient.putBool(this, YuePrefsClient.KEY_PULL_TO_REFRESH, checked)
            setResult(RESULT_OK)
        })
        listCol.addView(scrollCard)

        addSectionHeader(getString(R.string.gestures_sec_swipe))
        val swipeCard = startCardGroup()
        appendToCard(swipeCard, buildSwitchRow(
            YueIcons.FORWARD,
            getString(R.string.edge_gestures_title),
            getString(R.string.edge_gestures_desc),
            YuePrefsClient.getBool(this, YuePrefsClient.KEY_EDGE_GESTURES, true)
        ) { checked ->
            YuePrefsClient.putBool(this, YuePrefsClient.KEY_EDGE_GESTURES, checked)
            setResult(RESULT_OK)
        })
        appendToCard(swipeCard, buildSwitchRow(
            YueIcons.VIDEO,
            getString(R.string.video_gestures_title),
            getString(R.string.video_gestures_desc),
            YuePrefsClient.getBool(this, YuePrefsClient.KEY_VIDEO_GESTURES, true)
        ) { checked ->
            YuePrefsClient.putBool(this, YuePrefsClient.KEY_VIDEO_GESTURES, checked)
            setResult(RESULT_OK)
        })
        listCol.addView(swipeCard)

        addSectionHeader(getString(R.string.gestures_sec_long_press))
        val pressCard = startCardGroup()
        val homeOpts = arrayOf(
            getString(R.string.lp_action_search),
            getString(R.string.lp_action_tabs),
            getString(R.string.bookmarks),
            getString(R.string.copy_link),
            getString(R.string.qr_scanner)
        )
        val curHomeLp = YuePrefsClient.getInt(this, YuePrefsClient.KEY_HOME_LONG_PRESS, 0).coerceIn(0, homeOpts.lastIndex)
        appendToCard(pressCard, buildNavRow(
            YueIcons.HOME,
            getString(R.string.home_long_press_title),
            homeOpts[curHomeLp]
        ) {
            YueDialogs.showSingleChoice(
                this,
                getString(R.string.home_long_press_title),
                homeOpts.toList(),
                curHomeLp,
                YueIcons.HOME,
                palette
            ) { which ->
                YuePrefsClient.putInt(this, YuePrefsClient.KEY_HOME_LONG_PRESS, which)
                setResult(RESULT_OK)
                renderCurrentPage(scrollToTop = false)
            }
        })
        val menuOpts = arrayOf(
            getString(R.string.settings),
            getString(R.string.new_tab),
            getString(R.string.share_link),
            getString(R.string.reader_mode),
            getString(R.string.copy_link)
        )
        val curMenuLp = YuePrefsClient.getInt(this, YuePrefsClient.KEY_MENU_LONG_PRESS, 0).coerceIn(0, menuOpts.lastIndex)
        appendToCard(pressCard, buildNavRow(
            YueIcons.MENU,
            getString(R.string.menu_long_press_title),
            menuOpts[curMenuLp]
        ) {
            YueDialogs.showSingleChoice(
                this,
                getString(R.string.menu_long_press_title),
                menuOpts.toList(),
                curMenuLp,
                YueIcons.MENU,
                palette
            ) { which ->
                YuePrefsClient.putInt(this, YuePrefsClient.KEY_MENU_LONG_PRESS, which)
                setResult(RESULT_OK)
                renderCurrentPage(scrollToTop = false)
            }
        })
        listCol.addView(pressCard)

        addSectionHeader(getString(R.string.gestures_sec_keys))
        val keysCard = startCardGroup()
        appendToCard(keysCard, buildSwitchRow(
            YueIcons.AUDIO,
            getString(R.string.volume_key_scroll_title),
            getString(R.string.volume_key_scroll_desc),
            YuePrefsClient.getBool(this, YuePrefsClient.KEY_VOLUME_KEY_SCROLL, false)
        ) { checked ->
            YuePrefsClient.putBool(this, YuePrefsClient.KEY_VOLUME_KEY_SCROLL, checked)
            setResult(RESULT_OK)
        })
        listCol.addView(keysCard)
    }

    // -------------------------------------------------------------------------
    // PAGE 2: SEARCH & BROWSING
    // -------------------------------------------------------------------------
    private fun renderBrowsingPage() {
        addHeroBanner(YueIllustrations.HeroType.BROWSING)
        addSectionHeader(getString(R.string.search_engine))
        val seCard = startCardGroup()
        val curSe = YuePrefsClient.getString(this, YuePrefsClient.KEY_SEARCH_ENGINE, "google")
        val engines = listOf(
            "google" to "Google",
            "duckduckgo" to "DuckDuckGo",
            "bing" to "Bing",
            "coccoc" to "Cốc Cốc",
            "custom" to getString(R.string.search_custom)
        )
        val curCustomSe = YuePrefsClient.getString(this, YuePrefsClient.KEY_SEARCH_CUSTOM_URL, "")
        for ((key, label) in engines) {
            val sub = if (key == "custom" && curCustomSe.isNotBlank()) curCustomSe else ""
            appendToCard(seCard, buildRadioRow(label, sub, key == curSe) {
                if (key == "custom") {
                    YueDialogs.showTextInput(
                        ctx = this,
                        title = getString(R.string.search_custom),
                        hint = getString(R.string.search_custom_hint),
                        initialValue = curCustomSe,
                        message = getString(R.string.search_custom_desc),
                        positiveText = getString(R.string.save),
                        negativeText = getString(R.string.cancel),
                        iconPath = YueIcons.SEARCH,
                        palette = palette
                    ) { entered ->
                        val cleaned = entered.trim()
                        if (cleaned.startsWith("http://") || cleaned.startsWith("https://")) {
                            YuePrefsClient.putString(this, YuePrefsClient.KEY_SEARCH_CUSTOM_URL, cleaned)
                            YuePrefsClient.putString(this, YuePrefsClient.KEY_SEARCH_ENGINE, "custom")
                            renderCurrentPage(scrollToTop = false)
                        }
                    }
                } else {
                    YuePrefsClient.putString(this, YuePrefsClient.KEY_SEARCH_ENGINE, key)
                    renderCurrentPage(scrollToTop = false)
                }
            })
        }
        listCol.addView(seCard)

        val suggestCard = startCardGroup()
        appendToCard(suggestCard, buildSwitchRow(
            YueIcons.SEARCH,
            getString(R.string.remote_suggest),
            getString(R.string.settings_remote_suggest_desc),
            YuePrefsClient.getBool(this, YuePrefsClient.KEY_REMOTE_SUGGEST, true)
        ) { checked ->
            YuePrefsClient.putBool(this, YuePrefsClient.KEY_REMOTE_SUGGEST, checked)
        })
        listCol.addView(suggestCard)


        // Tabs & pages
        addSectionHeader(getString(R.string.browsing_sec_tabs))
        val tabsCard = startCardGroup()
        appendToCard(tabsCard, buildSwitchRow(
            YueIcons.EXTERNAL,
            getString(R.string.open_links_in_new_tab),
            getString(R.string.open_links_in_new_tab_desc),
            YuePrefsClient.getBool(this, YuePrefsClient.KEY_OPEN_NEW_TAB_ON_BLANK, true)
        ) { checked ->
            YuePrefsClient.putBool(this, YuePrefsClient.KEY_OPEN_NEW_TAB_ON_BLANK, checked)
            setResult(RESULT_OK)
        })
        appendToCard(tabsCard, buildSwitchRow(
            YueIcons.HISTORY,
            getString(R.string.browsing_restore_tabs),
            getString(R.string.browsing_restore_tabs_desc),
            YuePrefsClient.getBool(this, YuePrefsClient.KEY_RESTORE_TABS_ON_START, true)
        ) { checked ->
            YuePrefsClient.putBool(this, YuePrefsClient.KEY_RESTORE_TABS_ON_START, checked)
        })
        listCol.addView(tabsCard)

        // Reading & accessibility
        addSectionHeader(getString(R.string.browsing_sec_reading))
        val readCard = startCardGroup()
        val curZoom = YuePrefsClient.getInt(this, YuePrefsClient.KEY_TEXT_ZOOM, 100)
        appendToCard(readCard, buildNavRow(YueIcons.TEXT_SIZE, getString(R.string.text_zoom_title), "$curZoom%") {
            YueSheets.showTextZoomSheet(
                this,
                palette,
                curZoom,
                onDismiss = { if (!isFinishing && !isDestroyed) renderCurrentPage(scrollToTop = false) }
            ) { newZoom ->
                YuePrefsClient.putInt(this, YuePrefsClient.KEY_TEXT_ZOOM, newZoom)
                setResult(RESULT_OK)
            }
        })
        appendToCard(readCard, buildSwitchRow(
            YueIcons.FIND,
            getString(R.string.force_zoom_title),
            getString(R.string.force_zoom_desc),
            YuePrefsClient.getBool(this, YuePrefsClient.KEY_FORCE_ZOOM, false)
        ) { checked ->
            YuePrefsClient.putBool(this, YuePrefsClient.KEY_FORCE_ZOOM, checked)
            setResult(RESULT_OK)
        })
        appendToCard(readCard, buildSwitchRow(
            YueIcons.FLASH,
            getString(R.string.keep_screen_on_title),
            getString(R.string.keep_screen_on_desc),
            YuePrefsClient.getBool(this, YuePrefsClient.KEY_KEEP_SCREEN_ON, false)
        ) { checked ->
            YuePrefsClient.putBool(this, YuePrefsClient.KEY_KEEP_SCREEN_ON, checked)
            setResult(RESULT_OK)
        })
        listCol.addView(readCard)

        // Page translation
        addSectionHeader(getString(R.string.browsing_sec_translate))
        val translateCard = startCardGroup()
        appendToCard(translateCard, buildSwitchRow(
            YueIcons.TRANSLATE,
            getString(R.string.translate_auto_title),
            getString(R.string.translate_auto_desc),
            YuePrefsClient.getBool(this, YuePrefsClient.KEY_AUTO_TRANSLATE, false)
        ) { checked ->
            YuePrefsClient.putBool(this, YuePrefsClient.KEY_AUTO_TRANSLATE, checked)
        })
        val curTrTarget = vn.tp.yue.core.YueTranslator.defaultTargetLang(this)
        appendToCard(translateCard, buildNavRow(
            YueIcons.TRANSLATE,
            getString(R.string.translate_pick_lang),
            vn.tp.yue.core.YueTranslator.labelFor(curTrTarget)
        ) {
            val langs = vn.tp.yue.core.YueTranslator.LANGUAGES
            val labels = langs.map { it.label }
            val selIdx = langs.indexOfFirst { it.code == curTrTarget }.coerceAtLeast(0)
            YueDialogs.showSingleChoice(
                this,
                getString(R.string.translate_pick_lang),
                labels,
                selIdx,
                YueIcons.TRANSLATE,
                palette
            ) { which ->
                YuePrefsClient.putString(this, YuePrefsClient.KEY_TRANSLATE_LANG, langs[which].code)
                renderCurrentPage(scrollToTop = false)
            }
        })
        val curSrcLang = YuePrefsClient.getString(this, YuePrefsClient.KEY_TRANSLATE_SOURCE_LANG, "auto")
        val srcLabel = if (curSrcLang == "auto") getString(R.string.translate_source_auto) else vn.tp.yue.core.YueTranslator.labelFor(curSrcLang)
        appendToCard(translateCard, buildNavRow(
            YueIcons.LANGUAGE,
            getString(R.string.translate_source_lang),
            srcLabel
        ) {
            val srcCodes = listOf("auto") + vn.tp.yue.core.YueTranslator.LANGUAGES.map { it.code }
            val srcLabels = listOf(getString(R.string.translate_source_auto)) + vn.tp.yue.core.YueTranslator.LANGUAGES.map { it.label }
            val selIdx = srcCodes.indexOf(curSrcLang).coerceAtLeast(0)
            YueDialogs.showSingleChoice(
                this,
                getString(R.string.translate_source_lang),
                srcLabels,
                selIdx,
                YueIcons.LANGUAGE,
                palette
            ) { which ->
                YuePrefsClient.putString(this, YuePrefsClient.KEY_TRANSLATE_SOURCE_LANG, srcCodes[which])
                renderCurrentPage(scrollToTop = false)
            }
        })
        val neverHosts = YuePrefsClient.getString(this, YuePrefsClient.KEY_TRANSLATE_NEVER_HOSTS, "")
            .split('\n', ',').filter { it.isNotBlank() }
        if (neverHosts.isNotEmpty()) {
            appendToCard(translateCard, buildActionRow(
                YueIcons.TRASH,
                getString(R.string.translate_clear_never_title),
                getString(R.string.translate_clear_never_desc, neverHosts.size),
                danger = false
            ) {
                YuePrefsClient.putString(this, YuePrefsClient.KEY_TRANSLATE_NEVER_HOSTS, "")
                Toast.makeText(this, getString(R.string.translate_never_cleared), Toast.LENGTH_SHORT).show()
                renderCurrentPage(scrollToTop = false)
            })
        }
        listCol.addView(translateCard)

        // Global User-Agent
        addSectionHeader(getString(R.string.browsing_sec_desktop))
        val uaCard = startCardGroup()
        val curUaKey = YuePrefsClient.getString(this, YuePrefsClient.KEY_UA_PRESET, UserAgentManager.PRESET_DEFAULT)
        val curUaLabel = when (curUaKey) {
            UserAgentManager.PRESET_DESKTOP -> getString(R.string.ua_desktop)
            UserAgentManager.PRESET_IPHONE -> getString(R.string.ua_iphone)
            UserAgentManager.PRESET_ANDROID_RAW -> getString(R.string.ua_android_raw)
            UserAgentManager.PRESET_CUSTOM -> getString(R.string.ua_custom)
            else -> getString(R.string.ua_default)
        }
        appendToCard(uaCard, buildNavRow(YueIcons.DESKTOP, getString(R.string.user_agent), curUaLabel) {
            YueSheets.showUserAgentDialog(this, null, palette = palette) {
                setResult(RESULT_OK)
                renderCurrentPage(scrollToTop = false)
            }
        })
        appendToCard(uaCard, buildSwitchRow(
            YueIcons.DESKTOP,
            getString(R.string.site_cfg_desktop_default),
            getString(R.string.site_cfg_desktop_default_desc),
            YuePrefsClient.getBool(this, YuePrefsClient.KEY_GLOBAL_DESKTOP_DEFAULT, false)
        ) { checked ->
            YuePrefsClient.putBool(this, YuePrefsClient.KEY_GLOBAL_DESKTOP_DEFAULT, checked)
            setResult(RESULT_OK)
        })
        appendToCard(uaCard, buildSwitchRow(
            YueIcons.DESKTOP,
            getString(R.string.auto_desktop_wide_title),
            getString(R.string.auto_desktop_wide_desc),
            YuePrefsClient.getBool(this, YuePrefsClient.KEY_AUTO_DESKTOP_WIDE, true)
        ) { checked ->
            YuePrefsClient.putBool(this, YuePrefsClient.KEY_AUTO_DESKTOP_WIDE, checked)
            setResult(RESULT_OK)
        })
        listCol.addView(uaCard)

        // External App Launcher Policy (In-Page Radio Card)
        addSectionHeader(getString(R.string.external_apps))
        val extCard = startCardGroup()
        val curExt = YuePrefsClient.getInt(this, YuePrefsClient.KEY_EXTERNAL_APP_POLICY, ExternalAppLauncher.POLICY_ASK)
        val extOpts = listOf(
            ExternalAppLauncher.POLICY_ASK to getString(R.string.ext_app_ask),
            ExternalAppLauncher.POLICY_ALWAYS to getString(R.string.ext_app_always),
            ExternalAppLauncher.POLICY_NEVER to getString(R.string.ext_app_never)
        )
        for ((policy, label) in extOpts) {
            appendToCard(extCard, buildRadioRow(label, "", policy == curExt) {
                YuePrefsClient.putInt(this, YuePrefsClient.KEY_EXTERNAL_APP_POLICY, policy)
                renderCurrentPage(scrollToTop = false)
            })
        }
        listCol.addView(extCard)
    }

    // -------------------------------------------------------------------------
    // PAGE 3: LANGUAGE
    // -------------------------------------------------------------------------
    private fun renderLanguagePage() {
        addHeroBanner(YueIllustrations.HeroType.LANGUAGE)
        addSectionHeader(getString(R.string.language))
        val card = startCardGroup()
        val curLang = YuePrefsClient.getString(this, YuePrefsClient.KEY_LANGUAGE, YueLocaleHelper.LANG_SYSTEM)
        val langs = listOf(
            YueLocaleHelper.LANG_SYSTEM to getString(R.string.lang_system),
            YueLocaleHelper.LANG_VI to getString(R.string.lang_vi),
            YueLocaleHelper.LANG_EN to getString(R.string.lang_en)
        )
        for ((key, label) in langs) {
            appendToCard(card, buildRadioRow(label, "", key == curLang) {
                if (key != curLang) {
                    YuePrefsClient.putString(this, YuePrefsClient.KEY_LANGUAGE, key)
                    setResult(RESULT_OK)
                    recreate()
                }
            })
        }
        listCol.addView(card)
    }

    // -------------------------------------------------------------------------
    // PAGE 4: PRIVACY & SITE DATA
    // -------------------------------------------------------------------------
    private fun renderPrivacyPage() {
        addHeroBanner(YueIllustrations.HeroType.PRIVACY)
        addSectionHeader(getString(R.string.privacy_sec_protection))
        val protCard = startCardGroup()
        appendToCard(protCard, buildSwitchRow(
            YueIcons.SHIELD,
            getString(R.string.shields_clean_urls),
            getString(R.string.settings_clean_urls_desc),
            YuePrefsClient.getBool(this, YuePrefsClient.KEY_SHIELDS_CLEAN_URLS, true)
        ) { checked ->
            YuePrefsClient.putBool(this, YuePrefsClient.KEY_SHIELDS_CLEAN_URLS, checked)
        })
        appendToCard(protCard, buildSwitchRow(
            YueIcons.COPY,
            getString(R.string.clean_copy_link_title),
            getString(R.string.clean_copy_link_desc),
            YuePrefsClient.getBool(this, YuePrefsClient.KEY_CLEAN_COPY_LINK, true)
        ) { checked ->
            YuePrefsClient.putBool(this, YuePrefsClient.KEY_CLEAN_COPY_LINK, checked)
        })
        appendToCard(protCard, buildSwitchRow(
            YueIcons.LOCK,
            getString(R.string.privacy_https_first),
            getString(R.string.privacy_https_first_desc),
            YuePrefsClient.getBool(this, YuePrefsClient.KEY_HTTPS_FIRST, true)
        ) { checked ->
            YuePrefsClient.putBool(this, YuePrefsClient.KEY_HTTPS_FIRST, checked)
            setResult(RESULT_OK)
        })
        listCol.addView(protCard)

        // Passwords & autofill
        addSectionHeader(getString(R.string.passwords_title))
        val pwCard = startCardGroup()
        appendToCard(pwCard, buildNavRow(
            YueIcons.KEY,
            getString(R.string.passwords_title),
            getString(R.string.passwords_count, YuePrefsClient.loadCredentials(this).size)
        ) {
            startActivity(Intent(this, YuePasswordsActivity::class.java))
        })
        val afMode = vn.tp.yue.data.YuePasswordVault.getAutofillMode(this)
        val afOpts = listOf(
            getString(R.string.passwords_mode_yue),
            getString(R.string.passwords_mode_hybrid),
            getString(R.string.passwords_mode_third_party)
        )
        appendToCard(pwCard, buildNavRow(YueIcons.SLIDERS, getString(R.string.passwords_mode_title), afOpts[afMode]) {
            YueDialogs.showSingleChoice(
                this,
                getString(R.string.passwords_mode_title),
                afOpts,
                afMode,
                YueIcons.KEY,
                palette
            ) { which ->
                vn.tp.yue.data.YuePasswordVault.setAutofillMode(this, which)
                setResult(RESULT_OK)
                renderCurrentPage(scrollToTop = false)
            }
        })
        listCol.addView(pwCard)

        // Data cleanup
        addSectionHeader(getString(R.string.settings_clear_data_title))
        val exitCard = startCardGroup()
        val exitMode = YuePrefsClient.getInt(this, YuePrefsClient.KEY_CLEAR_ON_EXIT, 0).coerceIn(0, 3)
        val exitOpts = listOf(
            getString(R.string.privacy_clear_exit_off),
            getString(R.string.privacy_clear_exit_history),
            getString(R.string.privacy_clear_exit_cookies_cache),
            getString(R.string.privacy_clear_exit_all)
        )
        appendToCard(exitCard, buildNavRow(
            YueIcons.TRASH,
            getString(R.string.privacy_clear_on_exit),
            exitOpts[exitMode]
        ) {
            YueDialogs.showSingleChoice(
                this,
                getString(R.string.privacy_clear_on_exit),
                exitOpts,
                exitMode,
                YueIcons.TRASH,
                palette
            ) { which ->
                YuePrefsClient.putInt(this, YuePrefsClient.KEY_CLEAR_ON_EXIT, which)
                renderCurrentPage(scrollToTop = false)
            }
        })
        listCol.addView(exitCard)

        // Clear browsing data now
        val clearCard = startCardGroup()
        var clearHistory = true
        var clearCookies = false
        var clearCache = true

        appendToCard(clearCard, buildCheckboxRow(getString(R.string.settings_clear_history), clearHistory) { clearHistory = it })
        appendToCard(clearCard, buildCheckboxRow(getString(R.string.settings_clear_cookies), clearCookies) { clearCookies = it })
        appendToCard(clearCard, buildCheckboxRow(
            "${getString(R.string.settings_clear_cache)} (${formatBytes(computeCacheBytes())})",
            clearCache
        ) { clearCache = it })

        val btnWrap = LinearLayout(this).apply {
            setPadding(
                YueTheme.dp(this@YueSettingsActivity, 14f),
                YueTheme.dp(this@YueSettingsActivity, 12f),
                YueTheme.dp(this@YueSettingsActivity, 14f),
                YueTheme.dp(this@YueSettingsActivity, 14f)
            )
        }
        val clearBtn = YueTheme.text(this, getString(R.string.settings_clear_selected), 14f, palette.danger, medium = true).apply {
            gravity = Gravity.CENTER
            background = YueTheme.ripple(
                this@YueSettingsActivity,
                YueTheme.withAlpha(palette.danger, if (palette.isDark) 40 else 22),
                14f,
                palette.isDark
            )
            setPadding(0, YueTheme.dp(this@YueSettingsActivity, 12f), 0, YueTheme.dp(this@YueSettingsActivity, 12f))
            setOnClickListener {
                if (!clearHistory && !clearCookies && !clearCache) return@setOnClickListener
                val parts = buildList {
                    if (clearHistory) add(getString(R.string.settings_clear_history))
                    if (clearCookies) add(getString(R.string.settings_clear_cookies))
                    if (clearCache) add(getString(R.string.settings_clear_cache))
                }.joinToString(" \u2022 ")
                YueDialogs.showConfirm(
                    ctx = this@YueSettingsActivity,
                    title = getString(R.string.settings_clear_data_title),
                    message = parts,
                    positiveText = getString(R.string.delete),
                    negativeText = getString(R.string.cancel),
                    iconPath = YueIcons.TRASH,
                    danger = true,
                    palette = palette,
                    onPositive = {
                        if (clearHistory) YuePrefsClient.clearHistory(this@YueSettingsActivity)
                        if (clearCookies) {
                            CookieManager.getInstance().removeAllCookies(null)
                            CookieManager.getInstance().flush()
                            WebStorage.getInstance().deleteAllData()
                        }
                        if (clearCache) clearAppCache()
                        Toast.makeText(this@YueSettingsActivity, getString(R.string.settings_data_cleared), Toast.LENGTH_SHORT).show()
                        renderCurrentPage(scrollToTop = false)
                    }
                )
            }
        }
        btnWrap.addView(clearBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        clearCard.addView(btnWrap)
        listCol.addView(clearCard)
    }

    private fun hasCustomSiteOverrides(s: YuePrefsClient.SiteSetting): Boolean {
        return s.shieldsDisabled ||
            s.customUa.isNotEmpty() ||
            s.allowExternalApp != 0 ||
            s.blockJs != 0 ||
            s.allowPopups != 0 ||
            s.rememberDesktop != 0 ||
            s.allowLocation != 0
    }

    private fun renderSitePermissionsPage() {
        addHeroBanner(YueIllustrations.HeroType.PRIVACY)

        // 1. Global Content & Behavior Settings
        addSectionHeader(getString(R.string.site_cfg_content_sec))
        val contentCard = startCardGroup()
        appendToCard(contentCard, buildSwitchRow(
            YueIcons.CODE,
            getString(R.string.site_cfg_js),
            getString(R.string.site_cfg_js_desc),
            YuePrefsClient.getBool(this, YuePrefsClient.KEY_GLOBAL_JS_ENABLED, true)
        ) { checked ->
            YuePrefsClient.putBool(this, YuePrefsClient.KEY_GLOBAL_JS_ENABLED, checked)
            setResult(RESULT_OK)
        })
        val cookiePolicy = YuePrefsClient.getInt(this, YuePrefsClient.KEY_COOKIES_POLICY, 1).coerceIn(0, 2)
        val cookieOpts = listOf(
            getString(R.string.site_cfg_cookies_allow),
            getString(R.string.site_cfg_cookies_block_3p),
            getString(R.string.site_cfg_cookies_block_all)
        )
        appendToCard(contentCard, buildNavRow(
            YueIcons.COOKIE,
            getString(R.string.site_cfg_cookies),
            cookieOpts[cookiePolicy]
        ) {
            YueDialogs.showSingleChoice(
                this,
                getString(R.string.site_cfg_cookies),
                cookieOpts,
                cookiePolicy,
                YueIcons.COOKIE,
                palette
            ) { which ->
                YuePrefsClient.putInt(this, YuePrefsClient.KEY_COOKIES_POLICY, which)
                setResult(RESULT_OK)
                renderCurrentPage(scrollToTop = false)
            }
        })
        appendToCard(contentCard, buildSwitchRow(
            YueIcons.IMAGE,
            getString(R.string.site_cfg_images),
            getString(R.string.site_cfg_images_desc),
            YuePrefsClient.getBool(this, YuePrefsClient.KEY_LOAD_IMAGES, true)
        ) { checked ->
            YuePrefsClient.putBool(this, YuePrefsClient.KEY_LOAD_IMAGES, checked)
            setResult(RESULT_OK)
        })
        appendToCard(contentCard, buildSwitchRow(
            YueIcons.EXTERNAL,
            getString(R.string.site_cfg_popups),
            getString(R.string.site_cfg_popups_desc),
            YuePrefsClient.getBool(this, YuePrefsClient.KEY_GLOBAL_POPUPS, false)
        ) { checked ->
            YuePrefsClient.putBool(this, YuePrefsClient.KEY_GLOBAL_POPUPS, checked)
            setResult(RESULT_OK)
        })
        appendToCard(contentCard, buildSwitchRow(
            YueIcons.SHIELD,
            getString(R.string.site_cfg_dnt),
            getString(R.string.site_cfg_dnt_desc),
            YuePrefsClient.getBool(this, YuePrefsClient.KEY_DO_NOT_TRACK, true)
        ) { checked ->
            YuePrefsClient.putBool(this, YuePrefsClient.KEY_DO_NOT_TRACK, checked)
            setResult(RESULT_OK)
        })
        listCol.addView(contentCard)

        // 2. Global Device Permissions
        addSectionHeader(getString(R.string.site_cfg_perms_sec))
        val permsCard = startCardGroup()
        val locPolicy = YuePrefsClient.getInt(this, YuePrefsClient.KEY_GLOBAL_LOCATION, 0).coerceIn(0, 1)
        val askBlockOpts = listOf(
            getString(R.string.site_location_ask),
            getString(R.string.site_cfg_perm_block_all)
        )
        appendToCard(permsCard, buildNavRow(
            YueIcons.INFO,
            getString(R.string.site_location_perm),
            askBlockOpts[locPolicy]
        ) {
            YueDialogs.showSingleChoice(
                this,
                getString(R.string.site_location_perm),
                askBlockOpts,
                locPolicy,
                YueIcons.INFO,
                palette
            ) { which ->
                YuePrefsClient.putInt(this, YuePrefsClient.KEY_GLOBAL_LOCATION, which)
                renderCurrentPage(scrollToTop = false)
            }
        })
        val camMicPolicy = YuePrefsClient.getInt(this, YuePrefsClient.KEY_GLOBAL_CAMERA_MIC, 0).coerceIn(0, 1)
        appendToCard(permsCard, buildNavRow(
            YueIcons.VIDEO,
            getString(R.string.site_cfg_cam_mic),
            askBlockOpts[camMicPolicy]
        ) {
            YueDialogs.showSingleChoice(
                this,
                getString(R.string.site_cfg_cam_mic),
                askBlockOpts,
                camMicPolicy,
                YueIcons.VIDEO,
                palette
            ) { which ->
                YuePrefsClient.putInt(this, YuePrefsClient.KEY_GLOBAL_CAMERA_MIC, which)
                renderCurrentPage(scrollToTop = false)
            }
        })
        val drmPolicy = YuePrefsClient.getInt(this, YuePrefsClient.KEY_GLOBAL_DRM, 0).coerceIn(0, 1)
        val drmOpts = listOf(
            getString(R.string.site_cfg_drm_allow),
            getString(R.string.site_cfg_drm_block)
        )
        appendToCard(permsCard, buildNavRow(
            YueIcons.LOCK,
            getString(R.string.site_cfg_drm),
            drmOpts[drmPolicy]
        ) {
            YueDialogs.showSingleChoice(
                this,
                getString(R.string.site_cfg_drm),
                drmOpts,
                drmPolicy,
                YueIcons.LOCK,
                palette
            ) { which ->
                YuePrefsClient.putInt(this, YuePrefsClient.KEY_GLOBAL_DRM, which)
                renderCurrentPage(scrollToTop = false)
            }
        })
        listCol.addView(permsCard)

        // 3. Per-Site Exceptions
        addSectionHeader(getString(R.string.site_cfg_exceptions_sec))
        val records = YuePrefsClient.loadAllSiteSettings(this).filter { hasCustomSiteOverrides(it.setting) }
        if (records.isEmpty()) {
            val emptyCard = startCardGroup()
            val col = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(YueTheme.dp(this@YueSettingsActivity, 20f), YueTheme.dp(this@YueSettingsActivity, 20f),
                    YueTheme.dp(this@YueSettingsActivity, 20f), YueTheme.dp(this@YueSettingsActivity, 20f))
            }
            col.addView(YueTheme.text(this, getString(R.string.settings_site_permissions_empty), 13.5f, palette.textSecondary).apply {
                gravity = Gravity.CENTER
            })
            emptyCard.addView(col)
            listCol.addView(emptyCard)
            return
        }

        val siteCard = startCardGroup()
        val onLbl = getString(R.string.status_on)
        val offLbl = getString(R.string.status_off)
        for (rec in records) {
            val s = rec.setting
            val tags = buildList {
                if (s.shieldsDisabled) add("${getString(R.string.shields)}: $offLbl")
                if (s.blockJs == 1) add("JavaScript: $offLbl")
                if (s.allowPopups == 1) add("${getString(R.string.site_allow_popups)}: $onLbl")
                if (s.allowLocation == 1) add("${getString(R.string.site_location_perm)}: ${getString(R.string.allow)}")
                else if (s.allowLocation == 2) add("${getString(R.string.site_location_perm)}: ${getString(R.string.deny)}")
                if (s.allowExternalApp == 1) add(getString(R.string.ext_app_always))
                else if (s.allowExternalApp == 2) add(getString(R.string.ext_app_never))
                if (s.rememberDesktop == 1) add(getString(R.string.site_mode_desktop))
                else if (s.rememberDesktop == 2) add(getString(R.string.site_mode_mobile))
                if (s.customUa.isNotEmpty()) add("User Agent")
            }
            appendToCard(siteCard, buildNavRow(
                YueIcons.SLIDERS,
                rec.host,
                tags.joinToString(" \u2022 ")
            ) {
                YueSiteControlsSheet.show(this, palette, "https://${rec.host}", incognito = false) { changed ->
                    if (changed && !isFinishing && !isDestroyed) {
                        setResult(RESULT_OK)
                        renderCurrentPage(scrollToTop = false)
                    }
                }
            })
        }
        appendToCard(siteCard, buildActionRow(
            YueIcons.TRASH,
            getString(R.string.settings_site_permissions_reset),
            "",
            danger = true
        ) {
            YueDialogs.showConfirm(
                ctx = this,
                title = getString(R.string.settings_site_permissions_reset),
                message = "",
                positiveText = getString(R.string.delete),
                negativeText = getString(R.string.cancel),
                iconPath = YueIcons.TRASH,
                danger = true,
                palette = palette,
                onPositive = {
                    YuePrefsClient.deleteSiteSetting(this, null)
                    vn.tp.yue.shields.ShieldsManager.invalidateCaches(this)
                    Toast.makeText(this, getString(R.string.settings_site_permissions_cleared), Toast.LENGTH_SHORT).show()
                    setResult(RESULT_OK)
                    renderCurrentPage(scrollToTop = false)
                }
            )
        })
        listCol.addView(siteCard)
    }

    // -------------------------------------------------------------------------
    // PAGE 5: MEDIA & BACKGROUND PLAYBACK
    // -------------------------------------------------------------------------
    private fun renderMediaPage() {
        addHeroBanner(YueIllustrations.HeroType.MEDIA)
        addSectionHeader(getString(R.string.background_play))
        val mediaCard = startCardGroup()
        val bgOn = YuePrefsClient.getBool(this, YuePrefsClient.KEY_BG_PLAY, true)
        appendToCard(mediaCard, buildSwitchRow(
            YueIcons.HEADPHONES,
            getString(R.string.background_play),
            getString(R.string.background_play_desc),
            bgOn
        ) { checked ->
            YuePrefsClient.putBool(this, YuePrefsClient.KEY_BG_PLAY, checked)
            setResult(RESULT_OK)
            renderCurrentPage(scrollToTop = false)
        })

        // OEM Battery Optimization Diagnostic Row
        val pm = getSystemService(POWER_SERVICE) as? PowerManager
        val unrestricted = pm?.isIgnoringBatteryOptimizations(packageName) == true
        appendToCard(mediaCard, buildNavRow(
            YueIcons.FLASH,
            getString(R.string.battery_unrestricted),
            if (unrestricted) getString(R.string.settings_battery_ok) else getString(R.string.settings_battery_restricted)
        ) {
            try {
                startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            } catch (_: Exception) {
            }
        })

        // Android 13+ Media Notification Permission Row
        if (Build.VERSION.SDK_INT >= 33) {
            val granted = checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
            appendToCard(mediaCard, buildNavRow(
                YueIcons.BELL,
                getString(R.string.settings_notif_perm),
                if (granted) getString(R.string.settings_notif_ok) else getString(R.string.settings_notif_denied)
            ) {
                if (!granted) {
                    requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQ_NOTIF_PERM)
                } else {
                    try {
                        startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
                    } catch (_: Exception) {
                    }
                }
            })
        }
        listCol.addView(mediaCard)

        // Auto Picture-in-Picture Toggle Card (YouTube + live web videos!)
        addSectionHeader(getString(R.string.pip_enter))
        val pipCard = startCardGroup()
        appendToCard(pipCard, buildSwitchRow(
            YueIcons.PIP,
            getString(R.string.pip_auto_title),
            getString(R.string.pip_auto_desc),
            YuePrefsClient.getBool(this, YuePrefsClient.KEY_AUTO_PIP, true)
        ) { checked ->
            YuePrefsClient.putBool(this, YuePrefsClient.KEY_AUTO_PIP, checked)
            setResult(RESULT_OK)
        })
        listCol.addView(pipCard)

        addSectionHeader(getString(R.string.media_sec_autoplay))
        val autoplayCard = startCardGroup()
        appendToCard(autoplayCard, buildSwitchRow(
            YueIcons.PLAY,
            getString(R.string.block_autoplay_title),
            getString(R.string.block_autoplay_desc),
            YuePrefsClient.getBool(this, YuePrefsClient.KEY_BLOCK_AUTOPLAY, false)
        ) { checked ->
            YuePrefsClient.putBool(this, YuePrefsClient.KEY_BLOCK_AUTOPLAY, checked)
            setResult(RESULT_OK)
        })
        listCol.addView(autoplayCard)

        // Status bar island: Magic Capsule, HyperIsland, Now Bar, Fluid Cloud, Origin Island, Pixel chip
        addSectionHeader(getString(R.string.island_sec))
        val islandCard = startCardGroup()
        appendToCard(islandCard, buildSwitchRow(
            YueIcons.YUE_STAR,
            getString(R.string.live_updates_title),
            getString(R.string.live_updates_desc),
            YuePrefsClient.getBool(this, YuePrefsClient.KEY_LIVE_UPDATES, true)
        ) { checked ->
            YuePrefsClient.putBool(this, YuePrefsClient.KEY_LIVE_UPDATES, checked)
        })
        val systemAllows = vn.tp.yue.core.YueLiveUpdate.systemAllows(this)
        appendToCard(islandCard, buildNavRow(
            YueIcons.SLIDERS,
            getString(R.string.live_updates_system_title),
            when (systemAllows) {
                null -> getString(R.string.live_updates_system_legacy)
                true -> getString(R.string.live_updates_system_on)
                false -> getString(R.string.live_updates_system_off)
            }
        ) {
            vn.tp.yue.core.YueLiveUpdate.openSystemSettings(this)
        })
        listCol.addView(islandCard)
    }

    // -------------------------------------------------------------------------
    // PAGE 6: DOWNLOADS & STORAGE
    // -------------------------------------------------------------------------
    private fun renderStoragePage() {
        addHeroBanner(YueIllustrations.HeroType.STORAGE)
        addSectionHeader(getString(R.string.settings_storage))
        val card = startCardGroup()
        appendToCard(card, buildNavRow(
            YueIcons.DOWNLOAD,
            getString(R.string.downloads),
            getString(R.string.downloads_count, YuePrefsClient.loadDownloads(this).size)
        ) {
            startActivity(Intent(this, YueDownloadsActivity::class.java))
        })
        appendToCard(card, buildSwitchRow(
            YueIcons.CHECK_CIRCLE,
            getString(R.string.download_confirm_setting_title),
            getString(R.string.download_confirm_setting_desc),
            YuePrefsClient.getBool(this, YuePrefsClient.KEY_DOWNLOAD_CONFIRM, true)
        ) { checked ->
            YuePrefsClient.putBool(this, YuePrefsClient.KEY_DOWNLOAD_CONFIRM, checked)
        })
        val curThreads = YuePrefsClient.getInt(this, YuePrefsClient.KEY_DOWNLOAD_THREADS, 4)
        val threadOpts = listOf(
            1 to getString(R.string.download_threads_off),
            4 to getString(R.string.download_threads_4),
            8 to getString(R.string.download_threads_8)
        )
        val curThreadIdx = threadOpts.indexOfFirst { it.first == curThreads }.let { if (it >= 0) it else 1 }
        appendToCard(card, buildNavRow(
            YueIcons.FLASH,
            getString(R.string.download_threads_title),
            threadOpts[curThreadIdx].second
        ) {
            YueDialogs.showSingleChoice(
                this,
                getString(R.string.download_threads_title),
                threadOpts.map { it.second },
                curThreadIdx,
                YueIcons.FLASH,
                palette
            ) { which ->
                YuePrefsClient.putInt(this, YuePrefsClient.KEY_DOWNLOAD_THREADS, threadOpts[which].first)
                renderCurrentPage(scrollToTop = false)
            }
        })
        appendToCard(card, buildActionRow(
            YueIcons.TRASH,
            getString(R.string.settings_clear_cache_now),
            getString(R.string.settings_cache_size, formatBytes(computeCacheBytes())),
            danger = false
        ) {
            clearAppCache()
            Toast.makeText(this, getString(R.string.settings_cache_cleared), Toast.LENGTH_SHORT).show()
            renderCurrentPage(scrollToTop = false)
        })
        listCol.addView(card)

        addSectionHeader(getString(R.string.backup_section_title))
        val backupCard = startCardGroup()
        appendToCard(backupCard, buildNavRow(YueIcons.BACKUP, getString(R.string.backup_export_title), getString(R.string.backup_export_desc)) {
            val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "application/json"
                putExtra(Intent.EXTRA_TITLE, "yue_backup.json")
            }
            startActivityForResult(intent, REQ_EXPORT_BACKUP)
        })
        appendToCard(backupCard, buildNavRow(YueIcons.IMPORT, getString(R.string.backup_import_title), getString(R.string.backup_import_desc)) {
            val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "*/*"
            }
            startActivityForResult(intent, REQ_IMPORT_BACKUP)
        })
        appendToCard(backupCard, buildNavRow(YueIcons.BOOKMARK, getString(R.string.bookmarks_export_html), getString(R.string.bookmarks_html_desc)) {
            val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "text/html"
                putExtra(Intent.EXTRA_TITLE, "yue_bookmarks.html")
            }
            startActivityForResult(intent, REQ_EXPORT_BOOKMARKS)
        })
        appendToCard(backupCard, buildNavRow(YueIcons.BOOK_OPEN, getString(R.string.bookmarks_import_html), getString(R.string.bookmarks_html_desc)) {
            val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "*/*"
            }
            startActivityForResult(intent, REQ_IMPORT_BOOKMARKS)
        })
        listCol.addView(backupCard)
    }

    // -------------------------------------------------------------------------
    // REUSABLE MAGICOS 11 ENTERPRISE BUILDING BLOCKS
    // -------------------------------------------------------------------------
    private fun addHeroBanner(type: YueIllustrations.HeroType) {
        val card = startCardGroup()
        val banner = View(this).apply {
            background = YueIllustrations.heroIllustration(this@YueSettingsActivity, type, palette)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                YueTheme.dp(this@YueSettingsActivity, 104f)
            )
        }
        card.addView(banner)
        listCol.addView(card)
    }

    private fun buildLayoutWireframeCard(preset: BrowserLayoutPreset, selected: Boolean): LinearLayout {
        val full = getString(preset.titleRes)
        val title = full.substringBefore(" (")
        val sub = if (full.contains("(")) full.substringAfter("(").removeSuffix(")") else ""
        return buildWireframeCard(
            YueIllustrations.layoutWireframe(this, preset, palette, selected),
            title,
            sub,
            selected
        ) {
            YuePrefsClient.putInt(this, YuePrefsClient.KEY_LAYOUT_PRESET, preset.id)
            setResult(RESULT_OK)
            renderCurrentPage(scrollToTop = false)
        }
    }

    private fun buildWireframeCard(
        drawable: android.graphics.drawable.Drawable,
        title: String,
        sub: String,
        selected: Boolean,
        onClick: () -> Unit
    ): LinearLayout {
        val strokeColor = if (selected) palette.accent else palette.divider
        val strokeDp = if (selected) 1.8f else 0.7f
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
                        val glassBg = YueScreenBackdrop.glass(this, this@YueSettingsActivity, palette, 18f, 0.58f, ripple = true)
            background = if (selected) {
                android.graphics.drawable.LayerDrawable(
                    arrayOf(
                        glassBg,
                        YueTheme.rounded(Color.TRANSPARENT, 18f, this@YueSettingsActivity, strokeColor, strokeDp)
                    )
                )
            } else {
                glassBg
            }
            setPadding(
                YueTheme.dp(this@YueSettingsActivity, 10f),
                YueTheme.dp(this@YueSettingsActivity, 14f),
                YueTheme.dp(this@YueSettingsActivity, 10f),
                YueTheme.dp(this@YueSettingsActivity, 12f)
            )
            addView(ImageView(this@YueSettingsActivity).apply {
                scaleType = ImageView.ScaleType.CENTER
                setImageDrawable(drawable)
            }, LinearLayout.LayoutParams(
                YueTheme.dp(this@YueSettingsActivity, 68f),
                YueTheme.dp(this@YueSettingsActivity, 94f)
            ))
            addView(YueTheme.text(this@YueSettingsActivity, title, 13f,
                if (selected) palette.accent else palette.textPrimary, medium = true).apply {
                gravity = Gravity.CENTER
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setPadding(0, YueTheme.dp(this@YueSettingsActivity, 8f), 0, 0)
            })
            if (sub.isNotEmpty()) {
                addView(YueTheme.text(this@YueSettingsActivity, sub, 11f, palette.textSecondary).apply {
                    gravity = Gravity.CENTER
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    setPadding(0, YueTheme.dp(this@YueSettingsActivity, 2f), 0, 0)
                })
            }
            setOnClickListener { onClick() }
        }
    }

    private fun parsePageKey(key: String): Page = when (key) {
        PAGE_KEY_APPEARANCE -> Page.APPEARANCE
        PAGE_KEY_NEW_TAB -> Page.NEW_TAB
        PAGE_KEY_GESTURES -> Page.GESTURES
        PAGE_KEY_BROWSING -> Page.BROWSING
        PAGE_KEY_LANGUAGE -> Page.LANGUAGE
        PAGE_KEY_PRIVACY -> Page.PRIVACY
        PAGE_KEY_SITE_PERMISSIONS -> Page.SITE_PERMISSIONS
        PAGE_KEY_MEDIA -> Page.MEDIA
        PAGE_KEY_STORAGE -> Page.STORAGE
        PAGE_KEY_ECOSYSTEM -> Page.ECOSYSTEM
        PAGE_KEY_DONATE -> Page.DONATE
        PAGE_KEY_ABOUT -> Page.ABOUT
        else -> Page.ROOT
    }

    private fun openUrlInBrowser(url: String) {
        setResult(RESULT_OK, Intent().putExtra(EXTRA_OPEN_URL, url))
        finish()
    }

    private fun addSectionHeader(label: String) {
        listCol.addView(YueTheme.text(this, label.uppercase(), 11.5f, palette.textSecondary, medium = true).apply {
            letterSpacing = 0.08f
            setPadding(
                YueTheme.dp(this@YueSettingsActivity, 12f),
                YueTheme.dp(this@YueSettingsActivity, 10f),
                YueTheme.dp(this@YueSettingsActivity, 12f),
                YueTheme.dp(this@YueSettingsActivity, 6f)
            )
        })
    }

    private fun startCardGroup(): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = YueScreenBackdrop.glass(this, this@YueSettingsActivity, palette, 20f, 0.62f)
            clipToOutline = true
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = YueTheme.dp(this@YueSettingsActivity, 10f)
            }
        }
    }

    private fun appendToCard(card: LinearLayout, row: View, insetStartDp: Float = 16f) {
        if (card.childCount > 0) {
            card.addView(View(this).apply {
                setBackgroundColor(palette.divider)
                alpha = 0.55f
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1).apply {
                    marginStart = YueTheme.dp(this@YueSettingsActivity, insetStartDp)
                    marginEnd = YueTheme.dp(this@YueSettingsActivity, 16f)
                }
            })
        }
        card.addView(row)
    }

    private fun iconBadge(iconPath: String, fgColor: Int, bgColor: Int): ImageView {
        return ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER
            setImageDrawable(YueIcons.stroke(this@YueSettingsActivity, iconPath, fgColor, 18f))
            background = YueTheme.rounded(bgColor, 10f, this@YueSettingsActivity)
            layoutParams = LinearLayout.LayoutParams(
                YueTheme.dp(this@YueSettingsActivity, 34f),
                YueTheme.dp(this@YueSettingsActivity, 34f)
            )
        }
    }

    private fun buildNavRow(icon: String, title: String, subtitle: String, onClick: () -> Unit): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = YueTheme.ripple(this@YueSettingsActivity, Color.TRANSPARENT, 0f, palette.isDark)
            setPadding(
                YueTheme.dp(this@YueSettingsActivity, 14f),
                YueTheme.dp(this@YueSettingsActivity, 13f),
                YueTheme.dp(this@YueSettingsActivity, 14f),
                YueTheme.dp(this@YueSettingsActivity, 13f)
            )
            addView(iconBadge(icon, palette.accent, palette.accentSoft))
            val col = LinearLayout(this@YueSettingsActivity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(YueTheme.dp(this@YueSettingsActivity, 13f), 0, YueTheme.dp(this@YueSettingsActivity, 8f), 0)
                addView(YueTheme.text(this@YueSettingsActivity, title, 14.5f, palette.textPrimary, medium = true))
                if (subtitle.isNotEmpty()) {
                    addView(YueTheme.text(this@YueSettingsActivity, subtitle, 12f, palette.textSecondary).apply {
                        maxLines = 2
                        ellipsize = TextUtils.TruncateAt.END
                        setPadding(0, YueTheme.dp(this@YueSettingsActivity, 2f), 0, 0)
                    })
                }
            }
            addView(col, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            addView(ImageView(this@YueSettingsActivity).apply {
                scaleType = ImageView.ScaleType.CENTER
                setImageDrawable(YueIcons.stroke(this@YueSettingsActivity, YueIcons.CHEVRON_RIGHT, palette.textSecondary, 16f))
                alpha = 0.55f
            }, LinearLayout.LayoutParams(YueTheme.dp(this@YueSettingsActivity, 20f), YueTheme.dp(this@YueSettingsActivity, 20f)))
            setOnClickListener { onClick() }
        }
    }

    private fun buildActionRow(icon: String, title: String, subtitle: String, danger: Boolean, onClick: () -> Unit): LinearLayout {
        val fg = if (danger) palette.danger else palette.accent
        val bg = if (danger) YueTheme.withAlpha(palette.danger, if (palette.isDark) 40 else 22) else palette.accentSoft
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = YueTheme.ripple(this@YueSettingsActivity, Color.TRANSPARENT, 0f, palette.isDark)
            setPadding(
                YueTheme.dp(this@YueSettingsActivity, 14f),
                YueTheme.dp(this@YueSettingsActivity, 13f),
                YueTheme.dp(this@YueSettingsActivity, 14f),
                YueTheme.dp(this@YueSettingsActivity, 13f)
            )
            addView(iconBadge(icon, fg, bg))
            val col = LinearLayout(this@YueSettingsActivity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(YueTheme.dp(this@YueSettingsActivity, 13f), 0, 0, 0)
                addView(YueTheme.text(this@YueSettingsActivity, title, 14.5f, if (danger) palette.danger else palette.textPrimary, medium = true))
                if (subtitle.isNotEmpty()) {
                    addView(YueTheme.text(this@YueSettingsActivity, subtitle, 12f, palette.textSecondary).apply {
                        setPadding(0, YueTheme.dp(this@YueSettingsActivity, 2f), 0, 0)
                    })
                }
            }
            addView(col, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            setOnClickListener { onClick() }
        }
    }

    private fun buildSwitchRow(icon: String, title: String, subtitle: String, checked: Boolean, onToggle: (Boolean) -> Unit): LinearLayout {
        lateinit var sw: Switch
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = YueTheme.ripple(this@YueSettingsActivity, Color.TRANSPARENT, 0f, palette.isDark)
            setPadding(
                YueTheme.dp(this@YueSettingsActivity, 14f),
                YueTheme.dp(this@YueSettingsActivity, 12f),
                YueTheme.dp(this@YueSettingsActivity, 14f),
                YueTheme.dp(this@YueSettingsActivity, 12f)
            )
            addView(iconBadge(icon, palette.accent, palette.accentSoft))
            val col = LinearLayout(this@YueSettingsActivity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(YueTheme.dp(this@YueSettingsActivity, 13f), 0, YueTheme.dp(this@YueSettingsActivity, 10f), 0)
                addView(YueTheme.text(this@YueSettingsActivity, title, 14.5f, palette.textPrimary, medium = true))
                if (subtitle.isNotEmpty()) {
                    addView(YueTheme.text(this@YueSettingsActivity, subtitle, 12f, palette.textSecondary).apply {
                        setPadding(0, YueTheme.dp(this@YueSettingsActivity, 2f), 0, 0)
                    })
                }
            }
            addView(col, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            sw = Switch(this@YueSettingsActivity).apply {
                isChecked = checked
                YueTheme.tintSwitch(this, palette)
                setOnCheckedChangeListener { _, isChecked -> onToggle(isChecked) }
            }
            addView(sw)
            setOnClickListener { sw.toggle() }
        }
    }

    private fun buildRadioRow(title: String, subtitle: String, selected: Boolean, onSelect: () -> Unit): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = YueTheme.ripple(this@YueSettingsActivity, Color.TRANSPARENT, 0f, palette.isDark)
            setPadding(
                YueTheme.dp(this@YueSettingsActivity, 16f),
                YueTheme.dp(this@YueSettingsActivity, 13f),
                YueTheme.dp(this@YueSettingsActivity, 16f),
                YueTheme.dp(this@YueSettingsActivity, 13f)
            )
            val col = LinearLayout(this@YueSettingsActivity).apply {
                orientation = LinearLayout.VERTICAL
                addView(YueTheme.text(this@YueSettingsActivity, title, 14.5f,
                    if (selected) palette.accent else palette.textPrimary, medium = selected))
                if (subtitle.isNotEmpty()) {
                    addView(YueTheme.text(this@YueSettingsActivity, subtitle, 12f, palette.textSecondary).apply {
                        setPadding(0, YueTheme.dp(this@YueSettingsActivity, 2f), 0, 0)
                    })
                }
            }
            addView(col, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            if (selected) {
                addView(ImageView(this@YueSettingsActivity).apply {
                    scaleType = ImageView.ScaleType.CENTER
                    setImageDrawable(YueIcons.stroke(this@YueSettingsActivity, YueIcons.CHECK, palette.accent, 19f, 2f))
                }, LinearLayout.LayoutParams(YueTheme.dp(this@YueSettingsActivity, 24f), YueTheme.dp(this@YueSettingsActivity, 24f)))
            }
            setOnClickListener { onSelect() }
        }
    }

    private fun buildColorRadioRow(previewColor: Int, label: String, selected: Boolean, onSelect: () -> Unit): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = YueTheme.ripple(this@YueSettingsActivity, Color.TRANSPARENT, 0f, palette.isDark)
            setPadding(
                YueTheme.dp(this@YueSettingsActivity, 16f),
                YueTheme.dp(this@YueSettingsActivity, 12f),
                YueTheme.dp(this@YueSettingsActivity, 16f),
                YueTheme.dp(this@YueSettingsActivity, 12f)
            )
            addView(View(this@YueSettingsActivity).apply {
                background = YueTheme.rounded(previewColor, 12f, this@YueSettingsActivity, palette.divider, 1f)
            }, LinearLayout.LayoutParams(YueTheme.dp(this@YueSettingsActivity, 24f), YueTheme.dp(this@YueSettingsActivity, 24f)))
            addView(YueTheme.text(this@YueSettingsActivity, label, 14.5f,
                if (selected) palette.accent else palette.textPrimary, medium = selected).apply {
                setPadding(YueTheme.dp(this@YueSettingsActivity, 12f), 0, 0, 0)
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            if (selected) {
                addView(ImageView(this@YueSettingsActivity).apply {
                    scaleType = ImageView.ScaleType.CENTER
                    setImageDrawable(YueIcons.stroke(this@YueSettingsActivity, YueIcons.CHECK, palette.accent, 19f, 2f))
                }, LinearLayout.LayoutParams(YueTheme.dp(this@YueSettingsActivity, 24f), YueTheme.dp(this@YueSettingsActivity, 24f)))
            }
            setOnClickListener { onSelect() }
        }
    }

    private fun buildCheckboxRow(label: String, initial: Boolean, onChanged: (Boolean) -> Unit): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = YueTheme.ripple(this@YueSettingsActivity, Color.TRANSPARENT, 0f, palette.isDark)
            setPadding(
                YueTheme.dp(this@YueSettingsActivity, 12f),
                YueTheme.dp(this@YueSettingsActivity, 10f),
                YueTheme.dp(this@YueSettingsActivity, 16f),
                YueTheme.dp(this@YueSettingsActivity, 10f)
            )
            val cb = CheckBox(this@YueSettingsActivity).apply {
                isChecked = initial
                YueTheme.tintCheckBox(this, palette)
                setOnCheckedChangeListener { _, checked -> onChanged(checked) }
            }
            addView(cb)
            addView(YueTheme.text(this@YueSettingsActivity, label, 14f, palette.textPrimary).apply {
                setPadding(YueTheme.dp(this@YueSettingsActivity, 6f), 0, 0, 0)
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            setOnClickListener { cb.toggle() }
        }
    }

    // -------------------------------------------------------------------------
    // HELPERS & DIAGNOSTICS
    // -------------------------------------------------------------------------
    private fun themeLabel(mode: Int): String = when (mode) {
        YueTheme.MODE_LIGHT -> getString(R.string.theme_light)
        YueTheme.MODE_DARK -> getString(R.string.theme_dark)
        YueTheme.MODE_AMOLED -> getString(R.string.theme_amoled)
        YueTheme.MODE_TP_MIST -> getString(R.string.theme_tp_mist).substringBefore(" (")
        YueTheme.MODE_TP_INK -> getString(R.string.theme_tp_ink).substringBefore(" (")
        else -> getString(R.string.theme_system)
    }

    private fun searchEngineLabel(key: String): String = when (key) {
        "duckduckgo" -> "DuckDuckGo"
        "bing" -> "Bing"
        "coccoc" -> "Cốc Cốc"
        "custom" -> getString(R.string.search_custom)
        else -> "Google"
    }

    private fun uaPresetLabel(key: String): String = when (key) {
        UserAgentManager.PRESET_DESKTOP -> getString(R.string.ua_desktop)
        UserAgentManager.PRESET_IPHONE -> getString(R.string.ua_iphone)
        UserAgentManager.PRESET_ANDROID_RAW -> getString(R.string.ua_android_raw)
        UserAgentManager.PRESET_CUSTOM -> getString(R.string.ua_custom)
        else -> getString(R.string.ua_default)
    }.substringBefore(" (")

    private fun dnsProviderLabel(): String = when (YuePrefsClient.getString(this, YuePrefsClient.KEY_DNS_PROVIDER, "auto")) {
        "google" -> "Google"
        "adguard" -> "AdGuard"
        "quad9" -> "Quad9"
        "opendns" -> "OpenDNS"
        "cleanbrowsing" -> "CleanBrowsing"
        "custom" -> getString(R.string.dns_custom_short)
        else -> "Cloudflare"
    }

    private fun languageLabel(code: String): String = when (code) {
        YueLocaleHelper.LANG_VI -> getString(R.string.lang_vi)
        YueLocaleHelper.LANG_EN -> getString(R.string.lang_en)
        else -> getString(R.string.lang_system)
    }

    private fun openDefaultBrowserSettings() {
        try {
            if (Build.VERSION.SDK_INT >= 24) {
                startActivity(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS))
            } else {
                startActivity(Intent(Settings.ACTION_SETTINGS))
            }
        } catch (_: Exception) {
        }
    }

    private fun appVersionName(): String = try {
        packageManager.getPackageInfo(packageName, 0).versionName ?: "1.0.1"
    } catch (_: Exception) {
        "1.0.1"
    }

    @Suppress("DEPRECATION")
    private fun appVersionCode(): Long = try {
        val pi = packageManager.getPackageInfo(packageName, 0)
        if (Build.VERSION.SDK_INT >= 28) pi.longVersionCode else pi.versionCode.toLong()
    } catch (_: Exception) {
        10001L
    }

    private fun resolveWebViewEngineInfo(): String {
        return try {
            val pkg = WebViewCompat.getCurrentWebViewPackage(this)
            if (pkg != null) "${pkg.packageName} ${pkg.versionName ?: ""}".trim() else "Android System WebView"
        } catch (_: Exception) {
            "Android System WebView"
        }
    }

    private fun computeCacheBytes(): Long {
        fun dirSize(dir: File?): Long {
            if (dir == null || !dir.exists()) return 0L
            var sum = 0L
            dir.walkTopDown().forEach { f -> if (f.isFile) sum += f.length() }
            return sum
        }
        return dirSize(cacheDir) + dirSize(File(applicationInfo.dataDir, "app_webview/Default/Cache"))
    }

    private fun clearAppCache() {
        try {
            cacheDir.listFiles()?.forEach { it.deleteRecursively() }
            File(applicationInfo.dataDir, "app_webview/Default/Cache").listFiles()?.forEach { it.deleteRecursively() }
        } catch (_: Exception) {
        }
    }

    private fun formatBytes(bytes: Long): String = when {
        bytes >= 1024L * 1024L -> String.format("%.1f MB", bytes / (1024.0 * 1024.0))
        bytes >= 1024L -> String.format("%.0f KB", bytes / 1024.0)
        else -> "$bytes B"
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_NOTIF_PERM) {
            renderCurrentPage(scrollToTop = false)
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK) return
        val uri: Uri = data?.data ?: return
        when (requestCode) {
            REQ_WALLPAPER -> {
                uiScope.launch {
                    val savedPath = withContext(Dispatchers.IO) {
                        runCatching {
                            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                            contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
                            val w = bounds.outWidth
                            val h = bounds.outHeight
                            if (w <= 0 || h <= 0) return@runCatching null
                            var sample = 1
                            while ((w / (sample * 2)) >= 1440 || (h / (sample * 2)) >= 2560) {
                                sample *= 2
                            }
                            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
                            val bmp = contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
                                ?: return@runCatching null
                            val outFile = File(filesDir, "ntp_wallpaper.jpg")
                            FileOutputStream(outFile).use { fos ->
                                bmp.compress(Bitmap.CompressFormat.JPEG, 85, fos)
                            }
                            bmp.recycle()
                            outFile.absolutePath
                        }.getOrNull()
                    }
                    if (isFinishing || isDestroyed) return@launch
                    if (savedPath != null) {
                        YuePrefsClient.putString(this@YueSettingsActivity, YuePrefsClient.KEY_NTP_WALLPAPER, savedPath)
                        setResult(RESULT_OK)
                        renderCurrentPage(scrollToTop = false)
                    } else {
                        Toast.makeText(this@YueSettingsActivity, getString(R.string.export_failed), Toast.LENGTH_SHORT).show()
                    }
                }
            }
            REQ_EXPORT_BACKUP -> {
                val ok = YueBackupManager.exportBackupJson(this, uri)
                Toast.makeText(this, getString(if (ok) R.string.backup_export_ok else R.string.export_failed), Toast.LENGTH_SHORT).show()
            }
            REQ_IMPORT_BACKUP -> {
                uiScope.launch {
                    val (ok, count) = YueBackupManager.importBackupJson(this@YueSettingsActivity, uri)
                    if (isFinishing || isDestroyed) return@launch
                    Toast.makeText(
                        this@YueSettingsActivity,
                        if (ok) getString(R.string.backup_import_ok, count) else getString(R.string.export_failed),
                        Toast.LENGTH_SHORT
                    ).show()
                    if (ok) {
                        setResult(RESULT_OK)
                        renderCurrentPage(scrollToTop = false)
                    }
                }
            }
            REQ_EXPORT_BOOKMARKS -> {
                val ok = YueBackupManager.exportBookmarksHtml(this, uri)
                Toast.makeText(this, getString(if (ok) R.string.backup_export_ok else R.string.export_failed), Toast.LENGTH_SHORT).show()
            }
            REQ_IMPORT_BOOKMARKS -> {
                val n = YueBackupManager.importBookmarksHtml(this, uri)
                Toast.makeText(this, getString(R.string.bookmarks_imported_count, n), Toast.LENGTH_SHORT).show()
            }
        }
    }

    companion object {
        private const val REQ_WALLPAPER = 4401
        private const val REQ_NOTIF_PERM = 4402
        private const val REQ_EXPORT_BACKUP = 4403
        private const val REQ_IMPORT_BACKUP = 4404
        private const val REQ_EXPORT_BOOKMARKS = 4405
        private const val REQ_IMPORT_BOOKMARKS = 4406
        private const val STATE_PAGE = "yue_settings_page"
        private const val STATE_DIRECT = "yue_settings_direct"

        const val EXTRA_INITIAL_PAGE = "initial_page"
        const val EXTRA_OPEN_URL = "open_url"
        const val PAGE_KEY_APPEARANCE = "appearance"
        const val PAGE_KEY_NEW_TAB = "new_tab"
        const val PAGE_KEY_GESTURES = "gestures"
        const val PAGE_KEY_BROWSING = "browsing"
        const val PAGE_KEY_LANGUAGE = "language"
        const val PAGE_KEY_PRIVACY = "privacy"
        const val PAGE_KEY_SITE_PERMISSIONS = "site_permissions"
        const val PAGE_KEY_MEDIA = "media"
        const val PAGE_KEY_STORAGE = "storage"
        const val PAGE_KEY_ECOSYSTEM = "ecosystem"
        const val PAGE_KEY_DONATE = "donate"
        const val PAGE_KEY_ABOUT = "about"

        fun createIntent(ctx: Context, initialPageKey: String? = null): Intent {
            return Intent(ctx, YueSettingsActivity::class.java).apply {
                if (!initialPageKey.isNullOrEmpty()) {
                    putExtra(EXTRA_INITIAL_PAGE, initialPageKey)
                }
            }
        }
    }
}
