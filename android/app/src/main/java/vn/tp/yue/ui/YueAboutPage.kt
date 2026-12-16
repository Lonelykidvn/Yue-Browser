package vn.tp.yue.ui

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.os.Build
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.Toast
import androidx.webkit.WebViewCompat
import kotlinx.coroutines.CoroutineScope
import vn.tp.yue.R
import vn.tp.yue.data.YuePrefsClient
import vn.tp.yue.ota.YueOtaUpdater
import java.text.DateFormat
import java.util.Date

/**
 * Flagship About Lunar screen combining Lunar's MagicOS 11 x Họa Tiếu UI tokens
 * with comprehensive version badges, OTA controls, capability breakdown,
 * device diagnostics, GitHub links, privacy pledge, and copyright card.
 */
object YueAboutPage {

    fun render(
        act: Activity,
        listCol: LinearLayout,
        palette: YueTheme.Palette,
        uiScope: CoroutineScope,
        onRefresh: () -> Unit,
        onOpenUrl: (String) -> Unit
    ) {
        val verName = appVersionName(act)
        val verCode = appVersionCode(act)
        val webViewInfo = resolveWebViewEngineInfo(act)
        val abi = Build.SUPPORTED_ABIS.firstOrNull() ?: "arm64-v8a"
        val deviceName = "${Build.MANUFACTURER.replaceFirstChar { it.uppercase() }} ${Build.MODEL}"
        val osInfo = "Android ${Build.VERSION.RELEASE} \u2022 $deviceName"

        // 1. Flagship Lunar Crest Hero Card
        val heroCard = cardContainer(act, palette)
        val heroCol = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(
                YueTheme.dp(act, 20f),
                YueTheme.dp(act, 24f),
                YueTheme.dp(act, 20f),
                YueTheme.dp(act, 20f)
            )
            addView(ImageView(act).apply {
                scaleType = ImageView.ScaleType.CENTER
                setImageDrawable(YueIcons.brandEmblem(act, palette.accent, 38f))
                background = YueTheme.rounded(
                    palette.accentSoft,
                    22f,
                    act,
                    YueTheme.withAlpha(palette.accent, if (palette.isDark) 80 else 45),
                    1f
                )
            }, LinearLayout.LayoutParams(YueTheme.dp(act, 68f), YueTheme.dp(act, 68f)))

            addView(YueTheme.text(act, "${act.getString(R.string.app_name)} Browser", 22f, palette.textPrimary, medium = true).apply {
                gravity = Gravity.CENTER
                setPadding(0, YueTheme.dp(act, 12f), 0, YueTheme.dp(act, 2f))
            })
            addView(YueTheme.text(act, act.getString(R.string.settings_about_tagline), 12.5f, palette.textSecondary).apply {
                gravity = Gravity.CENTER
            })

            // Dual Pill Badges (Version + Platform Architecture)
            val badgeRow = LinearLayout(act).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = YueTheme.dp(act, 10f) }
            }
            badgeRow.addView(YueTheme.text(act, "v$verName ($verCode)", 11.5f, palette.accent, medium = true).apply {
                background = YueTheme.rounded(palette.accentSoft, 10f, act)
                setPadding(YueTheme.dp(act, 10f), YueTheme.dp(act, 4f), YueTheme.dp(act, 10f), YueTheme.dp(act, 4f))
            })
            badgeRow.addView(YueTheme.text(act, act.getString(R.string.about_badge_platform, abi), 11.5f, palette.textPrimary, medium = true).apply {
                background = YueTheme.rounded(palette.pillBg, 10f, act)
                setPadding(YueTheme.dp(act, 10f), YueTheme.dp(act, 4f), YueTheme.dp(act, 10f), YueTheme.dp(act, 4f))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { marginStart = YueTheme.dp(act, 8f) }
            })
            addView(badgeRow)

            // Quick Update Action Pill inside Hero Card
            val otaPill = LinearLayout(act).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                background = YueTheme.ripple(act, palette.accentSoft, 12f, palette.isDark, palette.accent, 0.85f)
                setPadding(YueTheme.dp(act, 14f), YueTheme.dp(act, 8f), YueTheme.dp(act, 14f), YueTheme.dp(act, 8f))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = YueTheme.dp(act, 12f) }
                addView(ImageView(act).apply {
                    scaleType = ImageView.ScaleType.CENTER
                    setImageDrawable(YueIcons.stroke(act, YueIcons.RELOAD, palette.accent, 14f))
                }, LinearLayout.LayoutParams(YueTheme.dp(act, 16f), YueTheme.dp(act, 16f)))
                addView(YueTheme.text(act, act.getString(R.string.ota_check_now), 12f, palette.accent, medium = true).apply {
                    setPadding(YueTheme.dp(act, 6f), 0, 0, 0)
                })
                setOnClickListener {
                    YueOtaUpdater.checkInteractively(act, uiScope) { onRefresh() }
                }
            }
            addView(otaPill)
        }
        heroCard.addView(heroCol)
        listCol.addView(heroCard)

        // 2. App Updates (GitHub Releases OTA)
        addSectionHeader(act, listCol, palette, act.getString(R.string.ota_title))
        val updateCard = cardContainer(act, palette)
        val lastCheckMs = YuePrefsClient.getLong(act, YuePrefsClient.KEY_OTA_LAST_CHECK_MS, 0L)
        val lastCheckText = if (lastCheckMs > 0L) {
            act.getString(R.string.ota_last_checked, DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(lastCheckMs)))
        } else {
            act.getString(R.string.ota_never_checked)
        }
        appendToCard(updateCard, palette, buildIconDetailRow(
            act,
            palette,
            YueIcons.RELOAD,
            act.getString(R.string.ota_check_now),
            "$lastCheckText \u2022 ${act.getString(R.string.ota_channel_github)}",
            showChevron = true
        ) {
            YueOtaUpdater.checkInteractively(act, uiScope) { onRefresh() }
        })
        appendToCard(updateCard, palette, buildSwitchRow(
            act,
            palette,
            YueIcons.BELL,
            act.getString(R.string.ota_auto_check),
            act.getString(R.string.ota_auto_check_desc),
            YuePrefsClient.getBool(act, YuePrefsClient.KEY_OTA_AUTO_CHECK, true)
        ) { checked ->
            YuePrefsClient.putBool(act, YuePrefsClient.KEY_OTA_AUTO_CHECK, checked)
        })
        listCol.addView(updateCard)

        // 3. Core Architecture & Capabilities
        addSectionHeader(act, listCol, palette, act.getString(R.string.about_arch_section))
        val capCard = cardContainer(act, palette)
        appendToCard(capCard, palette, buildIconDetailRow(
            act, palette, YueIcons.SHIELD,
            act.getString(R.string.about_cap_shields_title),
            act.getString(R.string.about_cap_shields_val)
        ))
        appendToCard(capCard, palette, buildIconDetailRow(
            act, palette, YueIcons.HEADPHONES,
            act.getString(R.string.about_cap_media_title),
            act.getString(R.string.about_cap_media_val)
        ))
        appendToCard(capCard, palette, buildIconDetailRow(
            act, palette, YueIcons.DNS,
            act.getString(R.string.about_cap_privacy_title),
            act.getString(R.string.about_cap_privacy_val)
        ))
        appendToCard(capCard, palette, buildIconDetailRow(
            act, palette, YueIcons.SLIDERS,
            act.getString(R.string.about_cap_tools_title),
            act.getString(R.string.about_cap_tools_val)
        ))
        listCol.addView(capCard)

        // 4. Device & Technical Specifications
        addSectionHeader(act, listCol, palette, act.getString(R.string.settings_about_specs))
        val specsCard = cardContainer(act, palette)
        appendToCard(specsCard, palette, buildIconDetailRow(
            act, palette, YueIcons.CHECK_CIRCLE,
            act.getString(R.string.settings_about_app_version),
            "$verName (Build $verCode)"
        ))
        appendToCard(specsCard, palette, buildIconDetailRow(
            act, palette, YueIcons.INFO,
            act.getString(R.string.settings_about_package),
            act.packageName
        ))
        appendToCard(specsCard, palette, buildIconDetailRow(
            act, palette, YueIcons.LAYOUT,
            act.getString(R.string.settings_about_core),
            "H\u1ecda Ti\u1ebfu Core \u2022 v$verName"
        ))
        appendToCard(specsCard, palette, buildIconDetailRow(
            act, palette, YueIcons.LANGUAGE,
            act.getString(R.string.settings_about_webview),
            webViewInfo
        ))
        appendToCard(specsCard, palette, buildIconDetailRow(
            act, palette, YueIcons.STORAGE,
            act.getString(R.string.settings_about_abi),
            abi
        ))
        appendToCard(specsCard, palette, buildIconDetailRow(
            act, palette, YueIcons.SETTINGS,
            act.getString(R.string.settings_about_os),
            osInfo
        ))
        val copyRow = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(YueTheme.dp(act, 16f), YueTheme.dp(act, 10f), YueTheme.dp(act, 16f), YueTheme.dp(act, 14f))
            addView(YueTheme.text(act, act.getString(R.string.settings_copy_diag), 13.5f, palette.accent, medium = true).apply {
                gravity = Gravity.CENTER
                background = YueTheme.ripple(act, palette.accentSoft, 14f, palette.isDark)
                setPadding(0, YueTheme.dp(act, 11f), 0, YueTheme.dp(act, 11f))
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                setOnClickListener {
                    val diag = buildString {
                        appendLine("Lunar Browser $verName ($verCode)")
                        appendLine("Package: ${act.packageName}")
                        appendLine("Web Engine: $webViewInfo")
                        appendLine("Platform: $abi")
                        appendLine("OS: $osInfo")
                    }
                    val cm = act.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("Lunar Diagnostics", diag))
                    Toast.makeText(act, act.getString(R.string.copied), Toast.LENGTH_SHORT).show()
                }
            })
        }
        specsCard.addView(copyRow)
        listCol.addView(specsCard)

        // 5. Open Source Links & Repository
        addSectionHeader(act, listCol, palette, act.getString(R.string.settings_group_project))
        val projectCard = cardContainer(act, palette)
        appendToCard(projectCard, palette, buildIconDetailRow(
            act, palette, YueIcons.CODE,
            act.getString(R.string.about_github_repo),
            act.getString(R.string.about_github_repo_desc),
            showChevron = true
        ) {
            onOpenUrl("https://github.com/doccosau/Yue-Browser")
        })
        appendToCard(projectCard, palette, buildIconDetailRow(
            act, palette, YueIcons.EXTERNAL,
            act.getString(R.string.about_report_issue),
            act.getString(R.string.about_report_issue_desc),
            showChevron = true
        ) {
            onOpenUrl("https://github.com/doccosau/Yue-Browser/issues")
        })
        listCol.addView(projectCard)

        // 6. Privacy Commitment Card
        addSectionHeader(act, listCol, palette, act.getString(R.string.settings_about_privacy_title))
        val pledgeCard = cardContainer(act, palette)
        val pledgeCol = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(YueTheme.dp(act, 16f), YueTheme.dp(act, 14f), YueTheme.dp(act, 16f), YueTheme.dp(act, 14f))
            addView(YueTheme.text(act, act.getString(R.string.settings_about_privacy_body), 13f, palette.textSecondary).apply {
                setLineSpacing(YueTheme.dpF(act, 3f), 1f)
            })
        }
        pledgeCard.addView(pledgeCol)
        listCol.addView(pledgeCard)

        // 7. Copyright & Philosophy Card
        val copyrightCard = cardContainer(act, palette)
        val copyrightCol = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(YueTheme.dp(act, 16f), YueTheme.dp(act, 14f), YueTheme.dp(act, 16f), YueTheme.dp(act, 16f))
            val headRow = LinearLayout(act).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            headRow.addView(ImageView(act).apply {
                scaleType = ImageView.ScaleType.CENTER
                setImageDrawable(YueIcons.stroke(act, YueIcons.HEART, palette.accent, 18f))
            }, LinearLayout.LayoutParams(YueTheme.dp(act, 22f), YueTheme.dp(act, 22f)))
            headRow.addView(YueTheme.text(act, act.getString(R.string.about_copyright_title), 14f, palette.textPrimary, medium = true).apply {
                setPadding(YueTheme.dp(act, 8f), 0, 0, 0)
            })
            addView(headRow)
            addView(YueTheme.text(act, act.getString(R.string.about_copyright_body), 12.5f, palette.textSecondary).apply {
                setLineSpacing(YueTheme.dpF(act, 2.5f), 1f)
                setPadding(0, YueTheme.dp(act, 8f), 0, 0)
            })
        }
        copyrightCard.addView(copyrightCol)
        listCol.addView(copyrightCard)
    }

    private fun buildIconDetailRow(
        act: Activity,
        palette: YueTheme.Palette,
        iconPath: String,
        title: String,
        subtitle: String,
        showChevron: Boolean = false,
        onClick: (() -> Unit)? = null
    ): LinearLayout {
        return LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            if (onClick != null) {
                background = YueTheme.ripple(act, Color.TRANSPARENT, 0f, palette.isDark)
                setOnClickListener { onClick() }
            }
            setPadding(YueTheme.dp(act, 14f), YueTheme.dp(act, 12f), YueTheme.dp(act, 14f), YueTheme.dp(act, 12f))
            addView(ImageView(act).apply {
                scaleType = ImageView.ScaleType.CENTER
                setImageDrawable(YueIcons.stroke(act, iconPath, palette.accent, 18f))
                background = YueTheme.rounded(palette.accentSoft, 10f, act)
            }, LinearLayout.LayoutParams(YueTheme.dp(act, 34f), YueTheme.dp(act, 34f)))

            val col = LinearLayout(act).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(YueTheme.dp(act, 13f), 0, YueTheme.dp(act, 6f), 0)
                addView(YueTheme.text(act, title, 14.5f, palette.textPrimary, medium = true))
                if (subtitle.isNotEmpty()) {
                    addView(YueTheme.text(act, subtitle, 12f, palette.textSecondary).apply {
                        setLineSpacing(YueTheme.dpF(act, 1.5f), 1f)
                        setPadding(0, YueTheme.dp(act, 2f), 0, 0)
                    })
                }
            }
            addView(col, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            if (showChevron) {
                addView(ImageView(act).apply {
                    scaleType = ImageView.ScaleType.CENTER
                    setImageDrawable(YueIcons.stroke(act, YueIcons.CHEVRON_RIGHT, palette.textSecondary, 16f))
                    alpha = 0.55f
                }, LinearLayout.LayoutParams(YueTheme.dp(act, 20f), YueTheme.dp(act, 20f)))
            }
        }
    }

    private fun buildSwitchRow(
        act: Activity,
        palette: YueTheme.Palette,
        iconPath: String,
        title: String,
        subtitle: String,
        checked: Boolean,
        onToggle: (Boolean) -> Unit
    ): LinearLayout {
        lateinit var sw: Switch
        return LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = YueTheme.ripple(act, Color.TRANSPARENT, 0f, palette.isDark)
            setPadding(YueTheme.dp(act, 14f), YueTheme.dp(act, 12f), YueTheme.dp(act, 14f), YueTheme.dp(act, 12f))
            addView(ImageView(act).apply {
                scaleType = ImageView.ScaleType.CENTER
                setImageDrawable(YueIcons.stroke(act, iconPath, palette.accent, 18f))
                background = YueTheme.rounded(palette.accentSoft, 10f, act)
            }, LinearLayout.LayoutParams(YueTheme.dp(act, 34f), YueTheme.dp(act, 34f)))
            val col = LinearLayout(act).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(YueTheme.dp(act, 13f), 0, YueTheme.dp(act, 10f), 0)
                addView(YueTheme.text(act, title, 14.5f, palette.textPrimary, medium = true))
                if (subtitle.isNotEmpty()) {
                    addView(YueTheme.text(act, subtitle, 12f, palette.textSecondary).apply {
                        setPadding(0, YueTheme.dp(act, 2f), 0, 0)
                    })
                }
            }
            addView(col, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            sw = Switch(act).apply {
                isChecked = checked
                YueTheme.tintSwitch(this, palette)
                setOnCheckedChangeListener { _, isChecked -> onToggle(isChecked) }
            }
            addView(sw)
            setOnClickListener { sw.toggle() }
        }
    }

    private fun cardContainer(act: Activity, palette: YueTheme.Palette): LinearLayout {
        return LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            background = YueTheme.rounded(YueTheme.settingsCard(palette), 20f, act)
            clipToOutline = true
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = YueTheme.dp(act, 10f) }
        }
    }

    private fun appendToCard(card: LinearLayout, palette: YueTheme.Palette, row: View) {
        if (card.childCount > 0) {
            card.addView(View(card.context).apply {
                setBackgroundColor(palette.divider)
                alpha = 0.55f
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1).apply {
                    marginStart = YueTheme.dp(card.context, 16f)
                    marginEnd = YueTheme.dp(card.context, 16f)
                }
            })
        }
        card.addView(row)
    }

    private fun addSectionHeader(act: Activity, listCol: LinearLayout, palette: YueTheme.Palette, label: String) {
        listCol.addView(YueTheme.text(act, label.uppercase(), 11.5f, palette.textSecondary, medium = true).apply {
            letterSpacing = 0.08f
            setPadding(
                YueTheme.dp(act, 12f),
                YueTheme.dp(act, 10f),
                YueTheme.dp(act, 12f),
                YueTheme.dp(act, 6f)
            )
        })
    }

    private fun appVersionName(ctx: Context): String = try {
        ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "1.0.1"
    } catch (_: Exception) {
        "1.0.1"
    }

    @Suppress("DEPRECATION")
    private fun appVersionCode(ctx: Context): Long = try {
        val pi = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
        if (Build.VERSION.SDK_INT >= 28) pi.longVersionCode else pi.versionCode.toLong()
    } catch (_: Exception) {
        10001L
    }

    private fun resolveWebViewEngineInfo(ctx: Context): String = try {
        val pkg = WebViewCompat.getCurrentWebViewPackage(ctx)
        if (pkg != null) "${pkg.packageName} ${pkg.versionName ?: ""}".trim() else "Android System WebView"
    } catch (_: Exception) {
        "Android System WebView"
    }
}
