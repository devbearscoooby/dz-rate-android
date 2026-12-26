package org.dzrate.app.ui

import android.text.TextUtils
import android.view.Gravity
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import org.dzrate.app.BuildConfig
import org.dzrate.app.MainActivity
import org.dzrate.app.core.Const
import org.dzrate.app.core.Presenter
import org.dzrate.app.core.SeriesPoint
import org.dzrate.app.core.Strings

class SettingsScreen(private val app: MainActivity) {
    val view: android.view.View
    private var notifySwitch: Ui.ToggleSwitch? = null

    init {
        val root = LinearLayout(app)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(Ui.c("bg"))
        root.isClickable = true
        val back = Ui.iconButton("arrow_back", contentDesc = tr("Back")) { app.closeSettings() }
        root.addView(
            Ui.topBar("Settings", "Appearance, alerts & data", leading = back),
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        )

        val content = LinearLayout(app)
        content.orientation = LinearLayout.VERTICAL
        val sc = Ui.scrollView(content, 16, 6, 28)
        root.addView(sc, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        view = root

        // ------------------------------------------------------ appearance
        val appear = Ui.card("surface", "border", 18f, 16, 12).apply {
            orientation = LinearLayout.VERTICAL
        }
        appear.addView(Ui.text("Appearance", 14f, "bold", Ui.c("text")))
        appear.addView(Ui.text("Theme", 11f, "semibold", Ui.c("text3")), Ui.lpMatchWrap(top = 8))
        val mode = Theme.normalizeMode(app.settings["theme"] as? String)
        val themeSeg = Ui.SegmentedControl(
            listOf(
                SegOption("system", "System", "brightness_auto"),
                SegOption("light", "Light", "light_mode"),
                SegOption("dark", "Dark", "dark_mode")
            ),
            mode, 48
        ) { key -> app.setThemeMode(key) }
        appear.addView(themeSeg, Ui.lpMatchWrap(top = 8))
        appear.addView(Ui.divider("border", 8, 4))
        appear.addView(
            settingRow(
                "touch_app", "Haptic feedback", "Subtle vibration on taps and saves",
                Ui.ToggleSwitch(app, app.hapticsEnabled).also { sw ->
                    sw.onChanged = { checked -> app.setHapticsEnabled(checked) }
                }
            ),
            Ui.lpMatchWrap()
        )
        appear.addView(Ui.divider("border", 8, 6))
        val langHead = Ui.hbox(6)
        langHead.addView(
            Ui.text("Language", 11f, "semibold", Ui.c("text3")),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        langHead.addView(Ui.icon("language", 16f, Ui.c("text3")))
        appear.addView(langHead, Ui.lpMatchWrap(bottom = 6))
        val currentLang = Strings.normalize(app.settings["language"] as? String)
        val langSeg = Ui.SegmentedControl(
            listOf(
                SegOption(Strings.EN, "English"),
                SegOption(Strings.FR, "Français"),
                SegOption(Strings.AR, "العربية")
            ),
            currentLang, 48
        ) { code -> app.setLanguage(code) }
        appear.addView(langSeg, Ui.lpMatchWrap())
        content.addView(appear, Ui.lpMatchWrap(bottom = 12))

        // --------------------------------------------------- notifications
        val notify = Ui.card("surface", "border", 18f, 16, 12).apply {
            orientation = LinearLayout.VERTICAL
        }
        notify.addView(Ui.text("Notifications", 14f, "bold", Ui.c("text")))
        notifySwitch = Ui.ToggleSwitch(app, app.settings["notify"] as? Boolean ?: false).also { sw ->
            sw.onChanged = { checked -> app.setNotificationsEnabled(checked) }
        }
        notify.addView(
            settingRow(
                "notifications", "Rate alerts",
                "Local notification when a move triggers after sync",
                notifySwitch!!, "gold_soft", "gold_text"
            ),
            Ui.lpMatchWrap(top = 8)
        )
        val testBtn = Ui.softButton(
            "Send test notification", "notifications_active", "outline", 48
        ) { app.testNotification() }
        notify.addView(testBtn, Ui.lpMatchWrap(top = 8))
        if (app.notificationPermissionPermanentlyDenied()) {
            notify.addView(
                Ui.notice(
                    "warning",
                    tr("Notifications are blocked"),
                    tr("Enable them in system settings to receive rate alerts."),
                    iconName = "notifications_off",
                    actionText = "Open settings",
                    onAction = { app.openNotificationSettings() }
                ),
                Ui.lpMatchWrap(top = 8)
            )
        }
        val note = Ui.text(
            "Uses Android local notifications only. No push servers or third-party services.",
            10.5f, "regular", Ui.c("text3")
        )
        note.setLineSpacing(Ui.dp(1f), 1.15f)
        notify.addView(note, Ui.lpMatchWrap(top = 8))
        content.addView(notify, Ui.lpMatchWrap(bottom = 12))

        // ---------------------------------------------------------- data
        val data = app.data
        val stats = data.stats
        val datac = Ui.card("surface", "border", 18f, 16, 12).apply {
            orientation = LinearLayout.VERTICAL
        }
        datac.addView(Ui.text("Data & sync", 14f, "bold", Ui.c("text")))

        val strip = LinearLayout(app)
        strip.orientation = LinearLayout.HORIZONTAL
        strip.setPadding(Ui.dp(12), Ui.dp(8), Ui.dp(12), Ui.dp(8))
        strip.background = Ui.roundedBg(Ui.c("surface_alt"), 14f)
        val obsCell = Ui.statCell("Observations", Presenter.fmtInt(stats.total.toDouble()), valueSizeSp = 14f)
        val sinceDay = stats.firstDay
        val sinceTxt = if (sinceDay != null) Presenter.shortDay(sinceDay) else "—"
        val sinceCell = Ui.statCell("Since", sinceTxt, valueSizeSp = 14f)
        val lastDay = stats.lastDay
        val lastCell = Ui.statCell(
            "Last data", if (lastDay != null) Presenter.shortDay(lastDay) else "—",
            valueSizeSp = 14f
        )
        for (cell in listOf(obsCell, sinceCell, lastCell)) {
            strip.addView(cell, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        datac.addView(strip, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply {
            topMargin = Ui.dp(10)
            strip.minimumHeight = Ui.dp(58)
        })

        val actions = FlowLayout(app, 8f)
        actions.addView(Ui.softButton("Sync now", "sync", "tonal", 48) { app.syncNow() })
        actions.addView(Ui.softButton("Share summary", "share", "outline", 48) {
            app.shareText(tr("DZ Rate market summary"), app.marketSummary())
        })
        datac.addView(actions, Ui.lpMatchWrap(top = 10))
        val exportRow = FlowLayout(app, 8f)
        exportRow.addView(Ui.softButton("Export CSV", "get_app", "outline", 48) {
            app.exportCsv()
        })
        exportRow.addView(
            Ui.softButton("Copy", "content_copy", "ghost", 48) {
                app.exportCsv(copyPath = true)
            }
        )
        datac.addView(exportRow, Ui.lpMatchWrap(top = 8))
        val exportRow2 = FlowLayout(app, 8f)
        exportRow2.addView(Ui.softButton("Share CSV", "share", "outline", 48) {
            app.exportCsv(share = true)
        })
        exportRow2.addView(
            Ui.softButton("Save to device", "download", "ghost", 48) {
                app.exportCsv()
            }
        )
        datac.addView(exportRow2, Ui.lpMatchWrap(top = 8))

        datac.addView(Ui.divider("border", 10, 8))

        // ------------------------------------------- automatic background sync
        val autoEnabled = app.backgroundSyncEnabled()
        val autoSwitch = Ui.ToggleSwitch(app, autoEnabled).also { sw ->
            sw.onChanged = { checked -> app.setBackgroundSyncEnabled(checked) }
        }
        datac.addView(
            settingRow(
                "cloud_sync", "Auto sync in background",
                "Periodic refresh when the app is closed", autoSwitch,
                "primary_soft", "primary"
            ),
            Ui.lpMatchWrap()
        )
        val intervalHours = app.backgroundSyncHours()
        val intervalSeg = Ui.SegmentedControl(
            listOf(
                SegOption("6", "6 hours"),
                SegOption("12", "12 hours"),
                SegOption("24", "24 hours")
            ),
            intervalHours.toString(), 48
        ) { key -> app.setBackgroundSyncHours(key.toIntOrNull() ?: 12) }
        datac.addView(intervalSeg, Ui.lpMatchWrap(top = 6))
        datac.addView(Ui.divider("border", 10, 8))
        val sub = LinearLayout(app)
        sub.orientation = LinearLayout.VERTICAL
        for ((src, info) in data.freshness.toSortedMap()) {
            val last = (info.lastDay ?: "").take(10)
            val fetched = Presenter.relativeTime(info.lastFetch).ifEmpty { "—" }
            val row = LinearLayout(app)
            row.orientation = LinearLayout.HORIZONTAL
            row.gravity = Gravity.CENTER_VERTICAL
            val circle = Ui.circleIcon(
                if (src == "exchangedz") "verified" else "public",
                24, "surface_alt", "primary", 8f, 13f
            )
            row.addView(circle, LinearLayout.LayoutParams(Ui.dp(24), Ui.dp(24)).apply {
                marginEnd = Ui.dp(10)
            })
            val col = LinearLayout(app)
            col.orientation = LinearLayout.VERTICAL
            col.addView(
                Ui.text(Const.SOURCE_LABELS[src] ?: src, 11.5f, "semibold", Ui.c("text")),
                Ui.lpMatchWrap()
            )
            val statusText = tr(
                "Last data %s", Presenter.friendlyDay(last)
            ) + " · " + tr("fetched %s", fetched)
            val statusTv = Ui.text(statusText, 10f, "medium", Ui.c("text3"))
            statusTv.setLineSpacing(Ui.dp(1f), 1.1f)
            col.addView(statusTv, Ui.lpMatchWrap(top = 2))
            row.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            sub.addView(row, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = Ui.dp(6) })
        }
        datac.addView(sub, Ui.lpMatchWrap())
        content.addView(datac, Ui.lpMatchWrap(bottom = 12))

        // -------------------------------------------------------- method
        val method = Ui.card("surface", "border", 18f, 16, 12).apply {
            orientation = LinearLayout.VERTICAL
        }
        method.addView(Ui.text("Method", 14f, "bold", Ui.c("text")))
        val methodBody = Ui.text(Strings.longText("method"), 11f, "regular", Ui.c("text2"))
        methodBody.setLineSpacing(Ui.dp(1f), 1.18f)
        method.addView(methodBody, Ui.lpMatchWrap(top = 8))
        content.addView(method, Ui.lpMatchWrap(bottom = 12))

        // ------------------------------------------------------- privacy
        val privacy = Ui.card("surface", "border", 18f, 16, 12).apply {
            orientation = LinearLayout.VERTICAL
        }
        val prow = LinearLayout(app)
        prow.orientation = LinearLayout.HORIZONTAL
        prow.gravity = Gravity.CENTER_VERTICAL
        val shield = Ui.circleIcon("shield", 26, "primary_soft", "primary", 8f, 15f)
        prow.addView(shield, LinearLayout.LayoutParams(Ui.dp(26), Ui.dp(26)).apply {
            marginEnd = Ui.dp(8)
        })
        prow.addView(
            Ui.text("Privacy & openness", 14f, "bold", Ui.c("text")),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        privacy.addView(prow, Ui.lpMatchWrap())
        val privacyBody = Ui.text(Strings.longText("privacy"), 11f, "regular", Ui.c("text2"))
        privacyBody.setLineSpacing(Ui.dp(1f), 1.18f)
        privacy.addView(privacyBody, Ui.lpMatchWrap(top = 8))
        val licenseBody = Ui.text(Strings.longText("license"), 10f, "regular", Ui.c("text3"))
        licenseBody.setLineSpacing(Ui.dp(1f), 1.18f)
        privacy.addView(licenseBody, Ui.lpMatchWrap(top = 8))
        content.addView(privacy, Ui.lpMatchWrap(bottom = 12))

        // -------------------------------------------------------- widgets
        val widgetCard = Ui.card("surface", "border", 18f, 16, 12).apply {
            orientation = LinearLayout.VERTICAL
        }
        val wrow = LinearLayout(app)
        wrow.orientation = LinearLayout.HORIZONTAL
        wrow.gravity = Gravity.CENTER_VERTICAL
        wrow.addView(Ui.circleIcon("widgets", 32, "gold_soft", "gold_text", 10f, 17f))
        val wcol = LinearLayout(app)
        wcol.orientation = LinearLayout.VERTICAL
        wcol.setPadding(Ui.dp(10), 0, 0, 0)
        wcol.addView(Ui.text("Rate widget", 12.5f, "semibold", Ui.c("text")))
        val wsub = Ui.text(
            "Widget updates after sync and periodically in the background. Long-press your home screen to add it.",
            10.5f, "regular", Ui.c("text3")
        )
        wsub.setLineSpacing(0f, 1.1f)
        wcol.addView(wsub, Ui.lpMatchWrap(top = 2))
        wrow.addView(wcol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        widgetCard.addView(wrow, Ui.lpMatchWrap())
        content.addView(widgetCard, Ui.lpMatchWrap(bottom = 12))

        content.addView(
            Ui.text(
                Strings.t("DZ Rate %s · Open source · Informational only", BuildConfig.VERSION_NAME),
                10.5f, "medium", Ui.c("text3"), Gravity.CENTER
            ),
            Ui.lpMatchWrap()
        )
    }

    private fun settingRow(
        iconName: String, title: String, subtitle: String, control: android.view.View,
        iconBg: String = "primary_soft", iconFg: String = "primary"
    ): LinearLayout {
        val row = LinearLayout(app)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        row.setPadding(0, Ui.dp(6), 0, Ui.dp(6))
        row.minimumHeight = Ui.dp(48)
        val circle = Ui.circleIcon(iconName, 32, iconBg, iconFg, 10f, 17f)
        row.addView(circle, LinearLayout.LayoutParams(Ui.dp(32), Ui.dp(32)).apply {
            marginEnd = Ui.dp(10)
        })
        val col = LinearLayout(app)
        col.orientation = LinearLayout.VERTICAL
        col.addView(Ui.text(title, 12.5f, "semibold", Ui.c("text")))
        val sub = Ui.text(subtitle, 10.5f, "regular", Ui.c("text3"))
        sub.setLineSpacing(0f, 1.1f)
        col.addView(sub, Ui.lpMatchWrap(top = 2))
        row.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(control, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { marginStart = Ui.dp(8) })
        return row
    }

    fun setNotifySwitch(active: Boolean) {
        notifySwitch?.setChecked(active)
    }
}
