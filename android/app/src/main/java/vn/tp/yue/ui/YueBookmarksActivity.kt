package vn.tp.yue.ui

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import vn.tp.yue.R
import vn.tp.yue.core.WindowInsetsControllerCompat
import vn.tp.yue.data.YuePrefsClient
import vn.tp.yue.nativecore.YueNative

/**
 * Dedicated Enterprise Fullscreen Bookmarks Manager (MagicOS 11 × Brave × Tịch Phong):
 * - Instant live search across titles & URLs
 * - Add, Edit, Copy, Open in New Tab, and Delete bookmarks
 * - Clean MagicOS 11 grouped 20dp cards + SVG Hero empty state
 */
class YueBookmarksActivity : Activity() {

    private lateinit var palette: YueTheme.Palette
    private lateinit var listCol: LinearLayout
    private var isIncognito: Boolean = false
    private var allBookmarks: List<YuePrefsClient.BookmarkEntry> = emptyList()
    private var currentQuery: String = ""

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(YueLocaleHelper.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        isIncognito = intent.getBooleanExtra(EXTRA_INCOGNITO, false)
        palette = YueTheme.resolve(this, isIncognito)
        YueTheme.applySystemBars(this, palette)
        val canvasBg = YueTheme.settingsCanvas(palette)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        WindowInsetsControllerCompat.applySystemInsets(root, applyTop = true, applyBottom = true)

        val addBtn = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER
            setImageDrawable(YueIcons.stroke(this@YueBookmarksActivity, YueIcons.PLUS, palette.accent, 21f))
            background = YueTheme.ripple(this@YueBookmarksActivity, palette.accentSoft, 22f, palette.isDark)
            contentDescription = getString(R.string.bookmarks_add)
            layoutParams = LinearLayout.LayoutParams(
                YueTheme.dp(this@YueBookmarksActivity, 44f),
                YueTheme.dp(this@YueBookmarksActivity, 44f)
            )
            setOnClickListener { showAddOrEditDialog(null) }
        }
        root.addView(YueTheme.buildPageHeader(this, palette, getString(R.string.bookmarks), { finish() }, listOf(addBtn)).also { it.setBackgroundColor(Color.TRANSPARENT) })

        val (searchBox, _) = YueTheme.buildSearchBar(this, palette, getString(R.string.bookmarks_search_hint)) { q ->
            currentQuery = q.trim()
            renderList()
        }
        root.addView(searchBox)

        listCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val hPad = YueTheme.dp(this@YueBookmarksActivity, 16f)
            setPadding(hPad, YueTheme.dp(this@YueBookmarksActivity, 2f), hPad, YueTheme.dp(this@YueBookmarksActivity, 24f))
        }
        root.addView(YueTheme.createScrollView(this, listCol, maxWidthDp = 680f), LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

        setContentView(YueScreenBackdrop.wrap(this, palette, root))
        reloadData()
    }

    override fun onResume() {
        super.onResume()
        val live = YueTheme.resolve(this, isIncognito)
        if (live != palette) {
            recreate()
            return
        }
        YueTheme.applySystemBars(this, palette)
        if (::listCol.isInitialized) reloadData()
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        val live = YueTheme.resolve(this, isIncognito, newConfig.uiMode)
        if (live != palette) recreate()
    }

    private fun reloadData() {
        allBookmarks = YuePrefsClient.loadBookmarks(this)
        renderList()
    }

    private fun renderList() {
        listCol.removeAllViews()
        val filtered = if (currentQuery.isEmpty()) {
            allBookmarks
        } else {
            allBookmarks.filter {
                it.title.contains(currentQuery, ignoreCase = true) ||
                    it.url.contains(currentQuery, ignoreCase = true)
            }
        }

        if (filtered.isEmpty()) {
            val emptyCard = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                background = YueScreenBackdrop.glass(this, this@YueBookmarksActivity, palette, 20f)
                setPadding(
                    YueTheme.dp(this@YueBookmarksActivity, 20f),
                    YueTheme.dp(this@YueBookmarksActivity, 22f),
                    YueTheme.dp(this@YueBookmarksActivity, 20f),
                    YueTheme.dp(this@YueBookmarksActivity, 26f)
                )
            }
            emptyCard.addView(View(this).apply {
                background = YueIllustrations.heroIllustration(this@YueBookmarksActivity, YueIllustrations.HeroType.BOOKMARKS, palette)
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, YueTheme.dp(this, 100f)))
            val msg = if (currentQuery.isNotEmpty()) getString(R.string.search_no_results) else getString(R.string.bookmarks_empty)
            emptyCard.addView(YueTheme.text(this, msg, 14f, palette.textSecondary).apply {
                gravity = Gravity.CENTER
                setPadding(0, YueTheme.dp(this@YueBookmarksActivity, 10f), 0, 0)
            })
            listCol.addView(emptyCard)
            return
        }

        listCol.addView(YueTheme.text(this, getString(R.string.bookmarks_count, filtered.size).uppercase(), 11.5f, palette.textSecondary, medium = true).apply {
            letterSpacing = 0.08f
            setPadding(YueTheme.dp(this@YueBookmarksActivity, 10f), YueTheme.dp(this@YueBookmarksActivity, 4f), 0, YueTheme.dp(this@YueBookmarksActivity, 8f))
        })

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = YueScreenBackdrop.glass(this, this@YueBookmarksActivity, palette, 20f)
            clipToOutline = true
        }
        filtered.forEachIndexed { idx, bm ->
            if (idx > 0) {
                card.addView(View(this).apply {
                    setBackgroundColor(palette.divider)
                    alpha = 0.5f
                    layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1).apply {
                        marginStart = YueTheme.dp(this@YueBookmarksActivity, 64f)
                        marginEnd = YueTheme.dp(this@YueBookmarksActivity, 16f)
                    }
                })
            }
            card.addView(buildBookmarkRow(bm))
        }
        listCol.addView(card)
    }

    private fun buildBookmarkRow(bm: YuePrefsClient.BookmarkEntry): LinearLayout {
        val host = YueNative.nativeExtractHost(bm.url).ifBlank { bm.url }
        val letter = bm.title.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "Y"
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = YueTheme.ripple(this@YueBookmarksActivity, Color.TRANSPARENT, 0f, palette.isDark)
            setPadding(
                YueTheme.dp(this@YueBookmarksActivity, 14f),
                YueTheme.dp(this@YueBookmarksActivity, 12f),
                YueTheme.dp(this@YueBookmarksActivity, 8f),
                YueTheme.dp(this@YueBookmarksActivity, 12f)
            )
            addView(YueTheme.text(this@YueBookmarksActivity, letter, 15.5f, palette.accent, medium = true).apply {
                gravity = Gravity.CENTER
                background = YueTheme.rounded(palette.accentSoft, 12f, this@YueBookmarksActivity)
            }, LinearLayout.LayoutParams(YueTheme.dp(this@YueBookmarksActivity, 38f), YueTheme.dp(this@YueBookmarksActivity, 38f)))

            val info = LinearLayout(this@YueBookmarksActivity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(YueTheme.dp(this@YueBookmarksActivity, 12f), 0, YueTheme.dp(this@YueBookmarksActivity, 4f), 0)
                addView(YueTheme.text(this@YueBookmarksActivity, bm.title.ifBlank { host }, 14.5f, palette.textPrimary, medium = true).apply {
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                })
                addView(YueTheme.text(this@YueBookmarksActivity, host, 12f, palette.textSecondary).apply {
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    setPadding(0, YueTheme.dp(this@YueBookmarksActivity, 2f), 0, 0)
                })
            }
            addView(info, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

            addView(ImageView(this@YueBookmarksActivity).apply {
                scaleType = ImageView.ScaleType.CENTER
                contentDescription = getString(R.string.menu_expand_more)
                setImageDrawable(YueIcons.stroke(this@YueBookmarksActivity, YueIcons.MORE_VERT, palette.textSecondary, 18f))
                background = YueTheme.ripple(this@YueBookmarksActivity, Color.TRANSPARENT, 22f, palette.isDark)
                setOnClickListener { showItemMenu(bm) }
            }, LinearLayout.LayoutParams(YueTheme.dp(this@YueBookmarksActivity, 44f), YueTheme.dp(this@YueBookmarksActivity, 44f)))

            setOnClickListener { deliverOpen(bm.url, newTab = false) }
            setOnLongClickListener {
                showItemMenu(bm)
                true
            }
        }
    }

    private fun showItemMenu(bm: YuePrefsClient.BookmarkEntry) {
        YueDialogs.showActionMenu(
            ctx = this,
            title = bm.title.ifBlank { bm.url },
            subtitle = bm.url,
            iconPath = YueIcons.BOOKMARK,
            palette = palette,
            items = listOf(
                YueDialogs.MenuItem(getString(R.string.open_in_new_tab), YueIcons.PLUS) {
                    deliverOpen(bm.url, newTab = true)
                },
                YueDialogs.MenuItem(getString(R.string.edit), YueIcons.SLIDERS) {
                    showAddOrEditDialog(bm)
                },
                YueDialogs.MenuItem(getString(R.string.copy_link), YueIcons.COPY) {
                    val cm = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("Bookmark", bm.url))
                    Toast.makeText(this, getString(R.string.copied), Toast.LENGTH_SHORT).show()
                },
                YueDialogs.MenuItem(getString(R.string.delete), YueIcons.TRASH, danger = true) {
                    YuePrefsClient.deleteBookmark(this, bm.url)
                    reloadData()
                }
            )
        )
    }

    private fun showAddOrEditDialog(existing: YuePrefsClient.BookmarkEntry?) {
        YueDialogs.showDualInput(
            ctx = this,
            title = getString(if (existing == null) R.string.bookmarks_add else R.string.bookmarks_edit),
            hint1 = getString(R.string.shortcut_title),
            val1 = existing?.title ?: "",
            hint2 = getString(R.string.shortcut_url),
            val2 = existing?.url ?: "https://",
            positiveText = getString(R.string.save),
            iconPath = YueIcons.BOOKMARK,
            palette = palette
        ) { rawTitle, rawUrl ->
            val t = rawTitle.trim()
            val rawU = rawUrl.trim()
            val u = if (rawU.equals("https://", ignoreCase = true) || rawU.equals("http://", ignoreCase = true)) "" else rawU
            if (u.isNotEmpty()) {
                val normalized = if (u.contains("://")) u else "https://$u"
                YuePrefsClient.saveBookmark(this, existing?.url ?: "", normalized, t.ifEmpty { normalized })
                reloadData()
            }
        }
    }

    private fun deliverOpen(url: String, newTab: Boolean) {
        setResult(RESULT_OK, Intent().apply {
            putExtra(EXTRA_OPEN_URL, url)
            putExtra(EXTRA_NEW_TAB, newTab)
        })
        finish()
    }

    companion object {
        const val EXTRA_INCOGNITO = "incognito"
        const val EXTRA_OPEN_URL = "open_url"
        const val EXTRA_NEW_TAB = "new_tab"
    }
}
