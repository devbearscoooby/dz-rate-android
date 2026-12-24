package org.dzrate.app.ui

import android.graphics.Color
import android.graphics.Typeface
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.dzrate.app.MainActivity
import org.dzrate.app.core.Const
import org.dzrate.app.core.CryptoItem
import org.dzrate.app.core.Dashboard
import org.dzrate.app.core.FeatureCalc
import org.dzrate.app.core.FxItem
import org.dzrate.app.core.GoldItem
import org.dzrate.app.core.Logic
import org.dzrate.app.core.Strings
import org.dzrate.app.core.daysBetween
import org.dzrate.app.ui.Ui.dp

const val METHOD_TEXT =
    "Parallel rates are indicative Square Port-Saïd quotes from exchangedz.com " +
        "(multi-source average), with eurodz.com history, plus coursdevise.com " +
        "as fallback and cross-check. The offline seed includes the MIT-licensed " +
        "EUR/DZD 2016–2026 open dataset by Kadouci Abdelhak (sourced from " +
        "EuroDZD). Official rates are Bank of Algeria rates as republished by " +
        "the sources, including AllRatesToday BDA history (CC BY-NC 4.0; " +
        "non-commercial use, attribution). World currencies not published by the " +
        "Bank of Algeria are derived official-equivalent cross-rates: Bank of " +
        "Algeria official USD/DZD divided by the CC0 fawazahmed0 currency-api " +
        "USD cross rate (runtime only). They are estimates, not BoA publications, " +
        "and never overwrite direct official rates. USDT is the median Binance " +
        "P2P USDT/DZD buy and sell advert price (public API, runtime only). " +
        "RedotPay is an estimate: 1 USD ≈ 1 USDT, priced from the Binance P2P " +
        "USDT buy price; RedotPay card fees are not included and the app is not " +
        "affiliated with RedotPay. Gold is EXDZ per gram: 24K from " +
        "COMEX USD/oz × parallel USD/DZD ÷ 31.1035 g; 21K and 18K are 21/24 and " +
        "18/24 of 24K. The informal market is outside the legal exchange " +
        "framework — verify with a changer. Informational only, not financial " +
        "advice."

const val PRIVACY_TEXT =
    "No accounts, no ads, no analytics and no third-party SDKs. Your database, " +
        "alerts and settings stay in app-private storage. Network access is used " +
        "only when you sync, contacting exchangedz.com, coursdevise.com, " +
        "eurodz.com, the CC0 fawazahmed0 currency-api CDN and Binance's public " +
        "P2P API over HTTPS. RedotPay's app or site is not contacted."

const val LICENSE_TEXT =
    "Bundled history sources: EUR/DZD open dataset by Kadouci Abdelhak " +
        "(MIT license, via Kaggle); Official central bank rates via " +
        "AllRatesToday (https://allratestoday.com) / Banque d'Algérie " +
        "(CC BY-NC 4.0, non-commercial with attribution). Runtime sources: " +
        "exchangedz.com, eurodz.com, coursdevise.com, fawazahmed0 currency-api " +
        "(CC0 1.0, world cross-rates), Binance P2P public API; " +
        "optional local imports are user-supplied. World cross-rates are " +
        "derived estimates, not Bank of Algeria publications. RedotPay is an " +
        "unaffiliated derived estimate. See ATTRIBUTION.md and " +
        "THIRD_PARTY_NOTICES.md for full terms. Open-source components: Plus " +
        "Jakarta Sans (OFL 1.1), Material Symbols Rounded (Apache 2.0). " +
        "The app is built natively on the Android SDK. Source " +
        "data remains subject to each site's terms."

class MarketScreen(private val app: MainActivity) {
    val view: View
    private val content: LinearLayout
    private val scroll: ScrollView
    private val statusLabel: TextView
    private val syncButton: Ui.ActionButton
    private val progress: Ui.ProgressLine
    private var worldExpanded: Boolean = false

    init {
        val root = LinearLayout(app)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(Ui.c("bg"))

        syncButton = Ui.ActionButton("Sync", "sync", "tonal", 36) { app.syncNow() }
        val settingsBtn = Ui.iconButton("settings") { app.openSettings() }
        root.addView(
            Ui.topBar(
                "DZ Rate", "Square Port-Saïd · Official BoA",
                leading = Ui.brandTile(42),
                actions = listOf(syncButton, settingsBtn)
            ),
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        )

        val statusRow = LinearLayout(app)
        statusRow.orientation = LinearLayout.HORIZONTAL
        statusRow.gravity = Gravity.CENTER_VERTICAL
        statusRow.setPadding(dp(16), 0, dp(16), dp(2))
        val clock = Ui.icon("schedule", 13f, Ui.c("text3"))
        clock.layoutParams = LinearLayout.LayoutParams(dp(14), dp(14)).apply { marginEnd = dp(6) }
        statusRow.addView(clock)
        statusLabel = Ui.text(app.statusText, 10.5f, "medium", Ui.c("text3"))
        statusLabel.isSingleLine = true
        statusLabel.ellipsize = TextUtils.TruncateAt.END
        statusRow.addView(statusLabel, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        root.addView(statusRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        progress = Ui.ProgressLine(app)
        progress.visibility = View.INVISIBLE
        root.addView(progress, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(3).coerceAtLeast(1)))

        content = LinearLayout(app)
        content.orientation = LinearLayout.VERTICAL
        scroll = Ui.scrollView(content)
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        view = root
        refresh()
    }

    fun updateStatus() {
        statusLabel.text = app.statusText
    }

    fun updateSyncing(active: Boolean) {
        if (active) {
            syncButton.setLabel("Syncing")
            syncButton.setIconName("cloud_sync")
            syncButton.setEnabledState(false)
            progress.visibility = View.VISIBLE
            progress.start()
        } else {
            syncButton.setLabel("Sync")
            syncButton.setIconName("sync")
            syncButton.setEnabledState(true)
            progress.stop()
            progress.visibility = View.INVISIBLE
        }
        updateStatus()
    }

    fun refresh() {
        content.removeAllViews()
        val data = app.data
        if (data.empty) {
            if (!app.dataReady) {
                content.addView(
                    Ui.notice(
                        "quiet", "Loading saved rates…",
                        "Opening your offline database. The screen is ready while data loads.",
                        iconName = "hourglass_empty"
                    ),
                    Ui.lpMatchWrap()
                )
            } else {
                content.addView(
                    Ui.emptyState(
                        "cloud_download", "No rates yet",
                        "Download the latest Square Port-Saïd and Bank of Algeria rates, " +
                            "plus gold history. An internet connection is needed for the first sync.",
                        "Sync now"
                    ) { app.syncNow() },
                    Ui.lpMatchWrap()
                )
            }
            updateStatus()
            return
        }
        if (!app.syncError.isNullOrEmpty()) {
            content.addView(
                Ui.notice(
                    "error", "Sync failed",
                    tr("Your saved data is untouched. %s", app.syncError!!.take(140)),
                    actionText = "Retry", onAction = { app.syncNow() }
                ),
                Ui.lpMatchWrap(bottom = 10)
            )
        }
        val alerts = data.alerts
        if (alerts.isNotEmpty()) {
            content.addView(
                Ui.notice(
                    "gold", "Notable moves", alerts.take(4).joinToString("  ·  "),
                    onClick = { app.go("alerts") }
                ),
                Ui.lpMatchWrap(bottom = 10)
            )
        }
        if (data.gold.isNotEmpty()) {
            content.addView(Ui.sectionHeader("Gold", "DZD per gram"), Ui.lpMatchWrap(bottom = 6))
            val row = LinearLayout(app)
            row.orientation = LinearLayout.HORIZONTAL
            data.gold.forEachIndexed { index, item ->
                val card = goldCard(item)
                val lp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
                if (index < data.gold.size - 1) lp.marginEnd = dp(8)
                row.addView(card, lp)
            }
            content.addView(row, Ui.lpMatchWrap(bottom = 12))
        }
        if (data.crypto.isNotEmpty()) {
            content.addView(Ui.sectionHeader("Crypto & cards", "DZD · Binance P2P / RedotPay"), Ui.lpMatchWrap(bottom = 6))
            for (item in data.crypto) {
                content.addView(cryptoCard(item), Ui.lpMatchWrap(bottom = 10))
            }
        }
        if (data.fx.isNotEmpty()) {
            val favs = FeatureCalc.favouriteCodes(app.settings)
            val favItems = data.fx.filter { it.code in favs }
                .sortedBy { favs.indexOf(it.code) }
            val coreItems = data.fx.filter { it.code in Const.TRACKED && it.code !in favs }
            val worldItems = data.fx
                .filter { it.code in Const.WORLD_CROSS && it.code !in favs }
                .sortedBy { it.code }
            if (favItems.isNotEmpty()) {
                content.addView(Ui.sectionHeader("Favourites", "pinned currencies"), Ui.lpMatchWrap(bottom = 6))
                for (item in favItems) {
                    content.addView(fxCard(item, favourite = true), Ui.lpMatchWrap(bottom = 10))
                }
            }
            if (coreItems.isNotEmpty()) {
                content.addView(
                    Ui.sectionHeader(
                        if (favItems.isEmpty()) "Currencies" else "All currencies",
                        "per 1 unit in DZD"
                    ),
                    Ui.lpMatchWrap(top = if (favItems.isEmpty()) 0 else 2, bottom = 6)
                )
                for (item in coreItems) {
                    content.addView(fxCard(item, favourite = false), Ui.lpMatchWrap(bottom = 10))
                }
            }
            if (worldItems.isNotEmpty()) {
                content.addView(
                    Ui.sectionHeader(
                        tr("World currencies"),
                        tr("%d · derived cross-rates", worldItems.size)
                    ),
                    Ui.lpMatchWrap(top = 4, bottom = 6)
                )
                content.addView(
                    Ui.notice(
                        "quiet",
                        tr("World currencies"),
                        tr(
                            "Derived from BoA official USD/DZD × CC0 currency-api USD cross-rates. " +
                                "Not directly published by the Bank of Algeria."
                        ),
                        iconName = "public"
                    ),
                    Ui.lpMatchWrap(bottom = 8)
                )
                content.addView(
                    worldCard(worldItems),
                    Ui.lpMatchWrap(bottom = 10)
                )
            }
        }
        content.addView(Ui.sectionHeader("Sources", "last fetched"), Ui.lpMatchWrap(top = 2, bottom = 6))
        content.addView(sourceCard(data), Ui.lpMatchWrap(bottom = 12))
        content.addView(Ui.notice("quiet", body = Strings.longText("method"), iconName = "info"), Ui.lpMatchWrap(bottom = 10))
        val foot = Ui.text("Informational only · Not financial advice", 10f, "medium", Ui.c("text3"), Gravity.CENTER)
        content.addView(foot, Ui.lpMatchWrap())
        updateStatus()
    }

    private fun goldCard(item: GoldItem): LinearLayout {
        val card = Ui.card("surface", "border", 16f, 10, 9)
        card.minimumHeight = dp(112)
        val top = LinearLayout(app)
        top.orientation = LinearLayout.HORIZONTAL
        top.gravity = Gravity.CENTER_VERTICAL
        top.addView(Ui.pill("${item.karat}K", "gold_soft", "gold_text", sizeSp = 10f, heightDp = 22, padXDp = 7))
        top.addView(Ui.spacer())
        top.addView(Ui.changePill(item.changePct))
        card.addView(top, Ui.lpMatchWrap())
        val price = Ui.text(PresenterCompat.fmtRate(item.price, 0), 18.5f, "extrabold", Ui.c("text"))
        price.isSingleLine = true
        card.addView(price, Ui.lpMatchWrap(top = 4))
        card.addView(Ui.text("DZD / g", 9.5f, "medium", Ui.c("text3")), Ui.lpMatchWrap(top = 1))
        val spacer = View(app)
        card.addView(spacer, LinearLayout.LayoutParams(1, dp(8)))
        card.addView(Ui.text(PresenterCompat.shortDay(item.day), 9.5f, "medium", Ui.c("text3")), Ui.lpMatchWrap())
        return card
    }

    private fun favouriteToggle(item: FxItem, favourite: Boolean): android.widget.FrameLayout {
        val frame = android.widget.FrameLayout(app)
        frame.layoutParams = LinearLayout.LayoutParams(dp(30), dp(30)).apply {
            marginEnd = dp(6)
        }
        val ic = Ui.icon(if (favourite) "star" else "star_border", 18f, Ui.c(if (favourite) "gold" else "text3"))
        val flp = android.widget.FrameLayout.LayoutParams(dp(18), dp(18))
        flp.gravity = Gravity.CENTER
        frame.addView(ic, flp)
        frame.isClickable = true
        frame.isFocusable = true
        frame.contentDescription = tr(if (favourite) "Remove favourite" else "Add favourite")
        Ui.applyRipple(frame)
        frame.setOnClickListener {
            Ui.haptic(it, "tap")
            val current = FeatureCalc.favouriteCodes(app.settings).toMutableList()
            if (favourite) current.remove(item.code) else if (item.code !in current) current.add(item.code)
            app.settings["favourites"] = FeatureCalc.normalizeFavourites(current)
            app.scheduleSave()
            refresh()
            app.updateWidget()
            app.showToast(
                tr(if (favourite) "Remove favourite" else "Add favourite") + " · ${item.code}",
                if (favourite) "star_border" else "star"
            )
        }
        return frame
    }

    private fun fxCard(item: FxItem, favourite: Boolean = false): LinearLayout {
        val card = Ui.card("surface", "border", 18f, 14, 12)
        val top = LinearLayout(app)
        top.orientation = LinearLayout.HORIZONTAL
        top.gravity = Gravity.CENTER_VERTICAL
        top.addView(Ui.pill(item.code, "primary_soft", "on_primary_soft", sizeSp = 11f, heightDp = 26, padXDp = 8, weight = "bold"))
        val name = Ui.text(Strings.t(item.name), 12.5f, "semibold", Ui.c("text2"))
        name.isSingleLine = true
        name.ellipsize = TextUtils.TruncateAt.END
        top.addView(name, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginStart = dp(8)
            marginEnd = dp(8)
        })
        top.addView(favouriteToggle(item, favourite))
        top.addView(Ui.changePill(item.changePct))
        card.addView(top, Ui.lpMatchWrap())

        val stats = LinearLayout(app)
        stats.orientation = LinearLayout.HORIZONTAL
        stats.setPadding(0, dp(10), 0, 0)
        val gapTxt = item.gapPct?.let { String.format(java.util.Locale.US, "%.1f%%", it) } ?: "—"
        val offDerived = item.officialSource == "world_cross"
        val offLabel = if (offDerived) tr("Derived") else tr("Official")
        val cells = listOf(
            Triple("Buy", PresenterCompat.fmtRate(item.buy), Ui.c("text")),
            Triple("Sell", PresenterCompat.fmtRate(item.sell), Ui.c("text")),
            Triple(offLabel, PresenterCompat.fmtRate(item.official), Ui.c("text")),
            Triple("Gap", gapTxt, Ui.c("gold_text"))
        )
        for ((i, cell) in cells.withIndex()) {
            stats.addView(
                Ui.statCell(cell.first, cell.second, cell.third, 13f),
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            )
        }
        card.addView(stats, Ui.lpMatchWrap())

        var footText = "${Const.SOURCE_LABELS[item.source] ?: item.source} · ${PresenterCompat.friendlyDay(item.day)}"
        val offDay = item.officialDay
        if (!offDay.isNullOrEmpty() && offDay.take(10) != item.day.take(10)) {
            footText += " · " + (if (offDerived) tr("Derived cross") else tr("BoA")) + " " +
                PresenterCompat.shortDay(offDay)
        }
        val foot = Ui.text(footText, 9.5f, "medium", Ui.c("text3"))
        foot.isSingleLine = true
        foot.ellipsize = TextUtils.TruncateAt.END
        card.addView(foot, Ui.lpMatchWrap(top = 8))
        return card
    }

    private fun worldCard(items: List<FxItem>): LinearLayout {
        val card = Ui.card("surface", "border", 18f, 8, 6)
        val shown = if (worldExpanded) items else items.take(8)
        for ((index, item) in shown.withIndex()) {
            if (index > 0) card.addView(Ui.divider("border"), Ui.lpMatchWrap())
            val row = LinearLayout(app)
            row.orientation = LinearLayout.HORIZONTAL
            row.gravity = Gravity.CENTER_VERTICAL
            row.setPadding(dp(6), 0, dp(6), 0)
            row.minimumHeight = dp(40)
            row.addView(
                Ui.pill(
                    item.code, "primary_soft", "on_primary_soft",
                    sizeSp = 10f, heightDp = 22, padXDp = 6, weight = "bold"
                )
            )
            val name = Ui.text(Strings.t(item.name), 10.5f, "medium", Ui.c("text2"))
            name.isSingleLine = true
            name.ellipsize = TextUtils.TruncateAt.END
            row.addView(name, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(8)
                marginEnd = dp(6)
            })
            row.addView(Ui.changePill(item.changePct))
            val rate = Ui.text(
                PresenterCompat.fmtRate(item.official ?: item.mid),
                11.5f, "bold", Ui.c("text"), Gravity.END
            )
            rate.isSingleLine = true
            row.addView(rate, LinearLayout.LayoutParams(dp(84), ViewGroup.LayoutParams.WRAP_CONTENT))
            row.isClickable = true
            row.isFocusable = true
            row.contentDescription = "${item.code} · ${item.name}"
            Ui.applyRipple(row)
            row.setOnClickListener {
                Ui.haptic(it, "tap")
                app.openConverterFor(item.code)
            }
            card.addView(row, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(40)
            ))
        }
        if (items.size > 8) {
            card.addView(Ui.divider("border"), Ui.lpMatchWrap())
            val toggle = Ui.softButton(
                if (worldExpanded) tr("Show fewer") else tr("Show all %d", items.size),
                if (worldExpanded) "expand_less" else "expand_more",
                "ghost", 34
            ) {
                worldExpanded = !worldExpanded
                refresh()
            }
            card.addView(toggle, Ui.lpMatchWrap(top = 6, bottom = 4))
        }
        return card
    }

    private fun cryptoCard(item: CryptoItem): LinearLayout {
        val card = Ui.card("surface", "border", 18f, 14, 12)
        val top = LinearLayout(app)
        top.orientation = LinearLayout.HORIZONTAL
        top.gravity = Gravity.CENTER_VERTICAL
        top.addView(
            Ui.pill(
                item.code, "gold_soft", "gold_text",
                sizeSp = 11f, heightDp = 26, padXDp = 8, weight = "bold"
            )
        )
        val name = Ui.text(Strings.t(item.name), 12.5f, "semibold", Ui.c("text2"))
        name.isSingleLine = true
        name.ellipsize = TextUtils.TruncateAt.END
        top.addView(name, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginStart = dp(8)
            marginEnd = dp(8)
        })
        top.addView(Ui.changePill(item.changePct))
        card.addView(top, Ui.lpMatchWrap())

        val stats = LinearLayout(app)
        stats.orientation = LinearLayout.HORIZONTAL
        stats.setPadding(0, dp(10), 0, 0)
        val spread = if (item.buy != null && item.sell != null) item.buy - item.sell else null
        val spreadTxt = if (spread == null) "—" else String.format(java.util.Locale.US, "%.2f", spread)
        val cells = listOf(
            Triple("Buy", PresenterCompat.fmtRate(item.buy), Ui.c("text")),
            Triple("Sell", PresenterCompat.fmtRate(item.sell), Ui.c("text")),
            Triple("Spread", spreadTxt, Ui.c("gold_text"))
        )
        for (cell in cells) {
            stats.addView(
                Ui.statCell(cell.first, cell.second, cell.third, 13f),
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            )
        }
        card.addView(stats, Ui.lpMatchWrap())
        val unit = Ui.text(item.unit + (if (item.note.isNotEmpty()) " · " + item.note else ""), 9.5f, "medium", Ui.c("text3"))
        unit.isSingleLine = false
        card.addView(unit, Ui.lpMatchWrap(top = 8))
        val foot = Ui.text(
            "${Const.SOURCE_LABELS[item.source] ?: item.source} · ${PresenterCompat.friendlyDay(item.day)}",
            9.5f, "medium", Ui.c("text3")
        )
        foot.isSingleLine = true
        foot.ellipsize = TextUtils.TruncateAt.END
        card.addView(foot, Ui.lpMatchWrap(top = 4))
        return card
    }

    private fun sourceCard(data: Dashboard): LinearLayout {
        val card = Ui.card("surface", "border", 18f, 14, 10)
        val freshness = data.freshness
        if (freshness.isEmpty()) {
            card.addView(Ui.text("No sources synced yet", 11.5f, "regular", Ui.c("text3")))
            return card
        }
        val display = Const.SOURCE_LABELS
        freshness.entries.sortedBy { it.key }.forEachIndexed { index, (src, info) ->
            if (index > 0) card.addView(Ui.separator(), Ui.lpMatchWrap(top = 6, bottom = 6))
            val last = (info.lastDay ?: "").take(10)
            val stale = if (src == "coursdevise") {
                val age = daysBetween(last, data.today)
                age != null && age > 3
            } else false
            val row = LinearLayout(app)
            row.orientation = LinearLayout.HORIZONTAL
            row.gravity = Gravity.CENTER_VERTICAL
            row.addView(
                Ui.circleIcon(
                    if (src == "exchangedz") "verified" else "public",
                    36, if (stale) "warning_soft" else "surface_alt",
                    if (stale) "warning_text" else "primary", 11f, 18f
                )
            )
            val col = LinearLayout(app)
            col.orientation = LinearLayout.VERTICAL
            col.setPadding(dp(10), 0, dp(6), 0)
            col.addView(Ui.text(display[src] ?: src, 13f, "semibold", Ui.c("text")))
            var sub = tr("Last data %s", PresenterCompat.friendlyDay(last))
            if (stale) {
                val age = daysBetween(last, data.today)
                sub += " · " + tr("stale %dd", age ?: 0)
            }
            val subTv = Ui.text(sub, 10.5f, "regular", Ui.c("text3"))
            subTv.isSingleLine = true
            subTv.ellipsize = TextUtils.TruncateAt.END
            col.addView(subTv, Ui.lpMatchWrap(top = 2))
            row.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            val right = LinearLayout(app)
            right.orientation = LinearLayout.VERTICAL
            val fetched = PresenterCompat.relativeTime(info.lastFetch).ifEmpty { "—" }
            right.addView(Ui.text(fetched, 10f, "medium", Ui.c("text3"), Gravity.END))
            right.addView(Ui.text(PresenterCompat.shortDay(last), 9.5f, "regular", Ui.c("text3"), Gravity.END), Ui.lpMatchWrap(top = 2))
            row.addView(right, LinearLayout.LayoutParams(dp(92), ViewGroup.LayoutParams.WRAP_CONTENT))
            card.addView(row, Ui.lpMatchWrap())
        }
        return card
    }
}
