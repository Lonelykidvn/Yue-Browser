package vn.tp.yue.ui

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.widget.Toast
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import vn.tp.yue.R
import vn.tp.yue.core.WindowInsetsControllerCompat
import vn.tp.yue.data.YuePrefsClient
import vn.tp.yue.nativecore.YueNative
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * Dedicated Enterprise Fullscreen History Manager (MagicOS 11 × Brave × Tịch Phong):
 * - Automatic date grouping (Today / Yesterday / Last 7 days / Older) in 20dp MagicOS cards
 * - Live search across titles & URLs
 * - Per-item delete + Clear all history + direct link to Privacy Settings
 * - Strict Incognito isolation (never exposes or wipes normal browsing history)
 */
class YueHistoryActivity : Activity() {

    private lateinit var palette: YueTheme.Palette
    private lateinit var listCol: LinearLayout
    private var isIncognito: Boolean = false
    private var allHistory: List<YuePrefsClient.HistoryEntry> = emptyList()
    private var currentQuery: String = ""
    private val timeFmt = SimpleDateFormat("HH:mm", Locale.getDefault())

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

        val rightBtns = if (!isIncognito) {
            listOf(
                ImageView(this).apply {
                    scaleType = ImageView.ScaleType.CENTER
                    setImageDrawable(YueIcons.stroke(this@YueHistoryActivity, YueIcons.SHIELD, palette.textSecondary, 19f))
                    background = YueTheme.ripple(this@YueHistoryActivity, Color.TRANSPARENT, 22f, palette.isDark)
                    contentDescription = getString(R.string.settings_privacy)
                    layoutParams = LinearLayout.LayoutParams(YueTheme.dp(this@YueHistoryActivity, 44f), YueTheme.dp(this@YueHistoryActivity, 44f))
                    setOnClickListener {
                        startActivity(YueSettingsActivity.createIntent(this@YueHistoryActivity, YueSettingsActivity.PAGE_KEY_PRIVACY))
                    }
                },
                ImageView(this).apply {
                    scaleType = ImageView.ScaleType.CENTER
                    setImageDrawable(YueIcons.stroke(this@YueHistoryActivity, YueIcons.TRASH, palette.danger, 19f))
                    background = YueTheme.ripple(this@YueHistoryActivity, Color.TRANSPARENT, 22f, palette.isDark)
                    contentDescription = getString(R.string.clear_browsing_data)
                    layoutParams = LinearLayout.LayoutParams(YueTheme.dp(this@YueHistoryActivity, 44f), YueTheme.dp(this@YueHistoryActivity, 44f))
                    setOnClickListener { confirmClearAll() }
                }
            )
        } else emptyList()
        root.addView(YueTheme.buildPageHeader(this, palette, getString(R.string.history), { finish() }, rightBtns).also { it.setBackgroundColor(Color.TRANSPARENT) })

        if (!isIncognito) {
            val (searchBox, _) = YueTheme.buildSearchBar(this, palette, getString(R.string.history_search_hint)) { q ->
                currentQuery = q.trim()
                renderList()
            }
            root.addView(searchBox)
        }

        listCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val hPad = YueTheme.dp(this@YueHistoryActivity, 16f)
            setPadding(hPad, YueTheme.dp(this@YueHistoryActivity, 2f), hPad, YueTheme.dp(this@YueHistoryActivity, 24f))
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
        allHistory = if (isIncognito) emptyList() else YuePrefsClient.loadHistory(this, 300)
        renderList()
    }

    private fun renderList() {
        listCol.removeAllViews()
        val filtered = if (currentQuery.isEmpty()) {
            allHistory
        } else {
            allHistory.filter {
                it.title.contains(currentQuery, ignoreCase = true) ||
                    it.url.contains(currentQuery, ignoreCase = true)
            }
        }

        if (filtered.isEmpty()) {
            val emptyCard = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                background = YueScreenBackdrop.glass(this, this@YueHistoryActivity, palette, 20f)
                setPadding(
                    YueTheme.dp(this@YueHistoryActivity, 20f),
                    YueTheme.dp(this@YueHistoryActivity, 22f),
                    YueTheme.dp(this@YueHistoryActivity, 20f),
                    YueTheme.dp(this@YueHistoryActivity, 26f)
                )
            }
            emptyCard.addView(View(this).apply {
                background = YueIllustrations.heroIllustration(this@YueHistoryActivity, YueIllustrations.HeroType.HISTORY, palette)
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, YueTheme.dp(this, 100f)))
            val msg = when {
                isIncognito -> getString(R.string.history_incognito_note)
                currentQuery.isNotEmpty() -> getString(R.string.search_no_results)
                else -> getString(R.string.history_empty)
            }
            emptyCard.addView(YueTheme.text(this, msg, 14f, palette.textSecondary).apply {
                gravity = Gravity.CENTER
                setPadding(0, YueTheme.dp(this@YueHistoryActivity, 10f), 0, 0)
            })
            listCol.addView(emptyCard)
            return
        }

        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val todayStart = cal.timeInMillis
        val yesterdayStart = todayStart - 86_400_000L
        val weekStart = todayStart - 7L * 86_400_000L

        val buckets = linkedMapOf<String, MutableList<YuePrefsClient.HistoryEntry>>(
            getString(R.string.history_today) to mutableListOf(),
            getString(R.string.history_yesterday) to mutableListOf(),
            getString(R.string.history_last_7_days) to mutableListOf(),
            getString(R.string.history_older) to mutableListOf()
        )
        for (h in filtered) {
            val key = when {
                h.visitedMs >= todayStart -> getString(R.string.history_today)
                h.visitedMs >= yesterdayStart -> getString(R.string.history_yesterday)
                h.visitedMs >= weekStart -> getString(R.string.history_last_7_days)
                else -> getString(R.string.history_older)
            }
            buckets[key]?.add(h)
        }

        for ((label, items) in buckets) {
            if (items.isEmpty()) continue
            listCol.addView(YueTheme.text(this, label.uppercase(), 11.5f, palette.textSecondary, medium = true).apply {
                letterSpacing = 0.08f
                setPadding(YueTheme.dp(this@YueHistoryActivity, 10f), YueTheme.dp(this@YueHistoryActivity, 8f), 0, YueTheme.dp(this@YueHistoryActivity, 6f))
            })
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = YueScreenBackdrop.glass(this, this@YueHistoryActivity, palette, 20f)
                clipToOutline = true
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    bottomMargin = YueTheme.dp(this@YueHistoryActivity, 10f)
                }
            }
            items.forEachIndexed { idx, entry ->
                if (idx > 0) {
                    card.addView(View(this).apply {
                        setBackgroundColor(palette.divider)
                        alpha = 0.5f
                        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1).apply {
                            marginStart = YueTheme.dp(this@YueHistoryActivity, 62f)
                            marginEnd = YueTheme.dp(this@YueHistoryActivity, 16f)
                        }
                    })
                }
                card.addView(buildHistoryRow(entry))
            }
            listCol.addView(card)
        }
    }

    private fun buildHistoryRow(entry: YuePrefsClient.HistoryEntry): LinearLayout {
        val host = YueNative.nativeExtractHost(entry.url).ifBlank { entry.url }
        val timeStr = if (entry.visitedMs > 0L) timeFmt.format(Date(entry.visitedMs)) else ""
        val sub = if (timeStr.isNotEmpty()) "$host · $timeStr" else host

        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = YueTheme.ripple(this@YueHistoryActivity, Color.TRANSPARENT, 0f, palette.isDark)
            setPadding(
                YueTheme.dp(this@YueHistoryActivity, 14f),
                YueTheme.dp(this@YueHistoryActivity, 11f),
                YueTheme.dp(this@YueHistoryActivity, 8f),
                YueTheme.dp(this@YueHistoryActivity, 11f)
            )
            addView(ImageView(this@YueHistoryActivity).apply {
                scaleType = ImageView.ScaleType.CENTER
                setImageDrawable(YueIcons.stroke(this@YueHistoryActivity, YueIcons.HISTORY, palette.accent, 17f))
                background = YueTheme.rounded(palette.accentSoft, 11f, this@YueHistoryActivity)
            }, LinearLayout.LayoutParams(YueTheme.dp(this@YueHistoryActivity, 36f), YueTheme.dp(this@YueHistoryActivity, 36f)))

            val info = LinearLayout(this@YueHistoryActivity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(YueTheme.dp(this@YueHistoryActivity, 12f), 0, YueTheme.dp(this@YueHistoryActivity, 4f), 0)
                addView(YueTheme.text(this@YueHistoryActivity, entry.title.ifBlank { host }, 14f, palette.textPrimary, medium = true).apply {
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                })
                addView(YueTheme.text(this@YueHistoryActivity, sub, 12f, palette.textSecondary).apply {
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    setPadding(0, YueTheme.dp(this@YueHistoryActivity, 2f), 0, 0)
                })
            }
            addView(info, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

            addView(ImageView(this@YueHistoryActivity).apply {
                scaleType = ImageView.ScaleType.CENTER
                setImageDrawable(YueIcons.stroke(this@YueHistoryActivity, YueIcons.CLOSE, palette.textSecondary, 16f))
                background = YueTheme.ripple(this@YueHistoryActivity, Color.TRANSPARENT, 22f, palette.isDark)
                contentDescription = getString(R.string.delete)
                setOnClickListener {
                    YuePrefsClient.deleteHistoryItem(this@YueHistoryActivity, entry.url, entry.visitedMs)
                    reloadData()
                }
            }, LinearLayout.LayoutParams(YueTheme.dp(this@YueHistoryActivity, 44f), YueTheme.dp(this@YueHistoryActivity, 44f)))

            setOnClickListener {
                setResult(RESULT_OK, Intent().putExtra(EXTRA_OPEN_URL, entry.url))
                finish()
            }
            setOnLongClickListener {
                YueDialogs.showActionMenu(
                    ctx = this@YueHistoryActivity,
                    title = entry.title.ifBlank { host },
                    palette = palette,
                    items = listOf(
                        YueDialogs.MenuItem(getString(R.string.open), YueIcons.EXTERNAL) {
                            setResult(RESULT_OK, Intent().putExtra(EXTRA_OPEN_URL, entry.url))
                            finish()
                        },
                        YueDialogs.MenuItem(getString(R.string.copy_link), YueIcons.COPY) {
                            val cm = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(ClipData.newPlainText("History", entry.url))
                            Toast.makeText(this@YueHistoryActivity, getString(R.string.copied), Toast.LENGTH_SHORT).show()
                        },
                        YueDialogs.MenuItem(getString(R.string.bookmarks_add), YueIcons.BOOKMARK) {
                            YuePrefsClient.saveBookmark(this@YueHistoryActivity, "", entry.url, entry.title.ifBlank { entry.url })
                            Toast.makeText(this@YueHistoryActivity, getString(R.string.bookmark_added), Toast.LENGTH_SHORT).show()
                        },
                        YueDialogs.MenuItem(getString(R.string.delete), YueIcons.TRASH, danger = true) {
                            YuePrefsClient.deleteHistoryItem(this@YueHistoryActivity, entry.url, entry.visitedMs)
                            reloadData()
                        }
                    )
                )
                true
            }
        }
    }

    private fun confirmClearAll() {
        if (allHistory.isEmpty()) return
        YueDialogs.showConfirm(
            ctx = this,
            title = getString(R.string.clear_browsing_data),
            message = getString(R.string.confirm_clear_history),
            positiveText = getString(R.string.delete),
            negativeText = getString(R.string.cancel),
            iconPath = YueIcons.TRASH,
            danger = true,
            palette = palette,
            onPositive = {
                YuePrefsClient.clearHistory(this)
                reloadData()
            }
        )
    }

    companion object {
        const val EXTRA_INCOGNITO = "incognito"
        const val EXTRA_OPEN_URL = "open_url"
    }
}
