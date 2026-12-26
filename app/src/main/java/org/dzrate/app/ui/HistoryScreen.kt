package org.dzrate.app.ui

import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.AbsListView
import android.widget.BaseAdapter
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import org.dzrate.app.MainActivity
import org.dzrate.app.core.Const
import org.dzrate.app.core.Logic
import org.dzrate.app.core.Presenter
import org.dzrate.app.core.SeriesGap
import org.dzrate.app.core.SeriesPoint
import java.util.Locale

private data class RangeDef(val name: String, val short: String, val days: Int?)

private sealed class HistoryRow
private object TableHeaderRow : HistoryRow()
private object EmptyHistoryRow : HistoryRow()
private data class PriceHistoryRow(val item: SeriesPoint) : HistoryRow()
private data class GapHistoryRow(val gap: SeriesGap) : HistoryRow()

private class CellsHolder(val cells: Array<TextView>)
private class GapHolder(val text: TextView)

class HistoryScreen(private val app: MainActivity) {
    private val ranges = listOf(
        RangeDef("7 days", "7D", 7),
        RangeDef("30 days", "30D", 30),
        RangeDef("90 days", "90D", 90),
        RangeDef("180 days", "180D", 180),
        RangeDef("1 year", "1Y", 365),
        RangeDef("All", "All", null)
    )

    val view: View
    var asset: String = (app.settings["history_asset"] as? String)
        ?.takeIf { it in Const.ALL_ASSET_LABELS } ?: "EUR"
        private set
    var rangeLabel: String = (app.settings["history_range"] as? String)
        ?.takeIf { name -> ranges.any { it.name == name } } ?: "90 days"
        private set
    var showOfficial: Boolean = (app.settings["history_official"] as? Boolean) ?: true
        private set
    var series: List<SeriesPoint> = emptyList()
        private set
    var isGold: Boolean = false
        private set
    private var officialOnly: Boolean = false
    private var derivedOnly: Boolean = false
    private var hasDerivedOfficial: Boolean = false

    private val chipRow: FlowLayout
    private val chipViews = LinkedHashMap<String, Pair<LinearLayout, TextView>>()
    private val capLab: TextView
    private val lastLab: TextView
    private val changeHolder: LinearLayout
    private val highVal: TextView
    private val highDay: TextView
    private val lowVal: TextView
    private val lowDay: TextView
    private val daysVal: TextView
    private val legendRow: LinearLayout
    private val chart: ChartView
    private val readoutLab: TextView
    private val gapLab: TextView
    private val officialBox: LinearLayout
    private val officialSwitch: Ui.ToggleSwitch
    private val chartWrap: LinearLayout
    private val list: ListView
    private val adapter: PriceAdapter
    private var rows: List<HistoryRow> = listOf(TableHeaderRow)
    private var loadToken = 0

    init {
        val root = LinearLayout(app)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(Ui.c("bg"))
        val shareBtn = Ui.iconButton("share", contentDesc = tr("Share")) {
            app.shareText(tr("DZ Rate history"), app.historySummary(series, isGold, tr(asset), rangeLabel))
        }
        root.addView(
            Ui.topBar("History", "Long-run series & daily table", actions = listOf(shareBtn)),
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        )

        chipRow = FlowLayout(app, 6f)
        chipRow.setPadding(Ui.dp(16), Ui.dp(2), Ui.dp(16), Ui.dp(4))
        root.addView(
            chipRow,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )

        val controls = LinearLayout(app)
        controls.orientation = LinearLayout.HORIZONTAL
        controls.gravity = Gravity.CENTER_VERTICAL
        controls.setPadding(Ui.dp(16), Ui.dp(6), Ui.dp(16), Ui.dp(8))
        val currentShort = ranges.first { it.name == rangeLabel }.short
        val seg = Ui.SegmentedControl(
            ranges.map { SegOption(it.short, it.short) }, currentShort, 48
        ) { short -> selectRange(short) }
        controls.addView(seg, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        officialBox = LinearLayout(app)
        officialBox.orientation = LinearLayout.HORIZONTAL
        officialBox.gravity = Gravity.CENTER_VERTICAL
        officialBox.minimumHeight = Ui.dp(48)
        officialBox.setPadding(Ui.dp(8), 0, Ui.dp(4), 0)
        val offLabel = Ui.text("Official", 11f, "semibold", Ui.c("text2"))
        offLabel.setPadding(Ui.dp(4), Ui.dp(6), Ui.dp(2), Ui.dp(6))
        officialBox.addView(offLabel)
        officialSwitch = Ui.ToggleSwitch(app, showOfficial)
        (officialSwitch.layoutParams as LinearLayout.LayoutParams).apply {
            marginStart = Ui.dp(2)
        }
        officialSwitch.onChanged = { checked -> applyOfficialToggle(checked) }
        officialSwitch.contentDescription = tr("Official")
        officialBox.addView(officialSwitch)
        officialBox.contentDescription = tr("Official")
        officialBox.isClickable = true
        officialBox.isFocusable = true
        Ui.applyRipple(officialBox)
        officialBox.setOnClickListener {
            if (isGold || officialOnly) return@setOnClickListener
            Ui.haptic(it, "tap")
            applyOfficialToggle(!showOfficial)
        }
        controls.addView(officialBox)
        root.addView(controls, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        // Chart card (lives as the ListView header so the whole page scrolls freely).
        chartWrap = LinearLayout(app)
        chartWrap.orientation = LinearLayout.VERTICAL
        chartWrap.setPadding(Ui.dp(16), 0, Ui.dp(16), Ui.dp(8))
        chartWrap.layoutParams = AbsListView.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        )
        val card = Ui.card("surface", "border", 18f, 14, 10)
        val head = LinearLayout(app)
        head.orientation = LinearLayout.HORIZONTAL
        head.gravity = Gravity.CENTER_VERTICAL
        val left = LinearLayout(app)
        left.orientation = LinearLayout.VERTICAL
        capLab = Ui.text(tr("%s · Parallel", "EUR"), 10.5f, "semibold", Ui.c("text3"))
        lastLab = Ui.text("—", 22f, "extrabold", Ui.c("text"))
        left.addView(capLab)
        left.addView(lastLab, Ui.lpMatchWrap(top = 2))
        head.addView(left, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val right = LinearLayout(app)
        right.orientation = LinearLayout.VERTICAL
        right.gravity = Gravity.END
        changeHolder = LinearLayout(app)
        changeHolder.orientation = LinearLayout.HORIZONTAL
        changeHolder.gravity = Gravity.END
        right.addView(changeHolder)
        val rangeCap = Ui.text("range change", 9f, "medium", Ui.c("text3"), Gravity.END)
        right.addView(rangeCap, Ui.lpMatchWrap(top = 2))
        head.addView(right, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { marginStart = Ui.dp(8) })
        card.addView(head, Ui.lpMatchWrap())

        val stats = LinearLayout(app)
        stats.orientation = LinearLayout.HORIZONTAL
        stats.gravity = Gravity.CENTER_VERTICAL
        stats.background = Ui.roundedBg(Ui.c("surface_alt"), 12f)
        stats.setPadding(Ui.dp(12), Ui.dp(4), Ui.dp(12), Ui.dp(4))
        val highRef = statWithRef("High")
        highVal = highRef.value
        highDay = highRef.sub
        val lowRef = statWithRef("Low")
        lowVal = lowRef.value
        lowDay = lowRef.sub
        val daysRef = statWithRef("Days")
        daysVal = daysRef.value
        stats.addView(highRef.cell, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        stats.addView(lowRef.cell, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        stats.addView(daysRef.cell, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        card.addView(stats, Ui.lpMatchWrap(top = 8))

        legendRow = LinearLayout(app)
        legendRow.orientation = LinearLayout.HORIZONTAL
        legendRow.gravity = Gravity.CENTER_VERTICAL
        card.addView(legendRow, Ui.lpMatchWrap(top = 6))

        chart = ChartView(app)
        chart.onPick = { item -> readoutLab.text = readoutText(item) }
        card.addView(chart, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = Ui.dp(6) })

        val readoutBox = LinearLayout(app)
        readoutBox.orientation = LinearLayout.HORIZONTAL
        readoutBox.gravity = Gravity.CENTER_VERTICAL
        readoutBox.background = Ui.roundedBg(Ui.c("surface_alt"), 10f)
        readoutBox.setPadding(Ui.dp(10), 0, Ui.dp(10), 0)
        readoutLab = Ui.text("", 9.5f, "medium", Ui.c("text2"))
        readoutLab.isSingleLine = true
        readoutLab.ellipsize = TextUtils.TruncateAt.END
        readoutBox.addView(readoutLab, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        card.addView(readoutBox, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply {
            topMargin = Ui.dp(6)
            readoutBox.minimumHeight = Ui.dp(28)
        })
        gapLab = Ui.text("", 9.5f, "semibold", Ui.c("gold_text"))
        gapLab.setPadding(Ui.dp(2), Ui.dp(6), Ui.dp(2), 0)
        gapLab.visibility = View.GONE
        card.addView(gapLab, Ui.lpMatchWrap())
        chartWrap.addView(card, Ui.lpMatchWrap())

        // One scrollable list: chart card header + fixed table header + recycled price rows.
        list = ListView(app)
        list.divider = ColorDrawable(Ui.c("border"))
        list.dividerHeight = Ui.dp(1).coerceAtLeast(1)
        list.setSelector(ColorDrawable(Color.TRANSPARENT))
        list.setBackgroundColor(Ui.c("bg"))
        list.cacheColorHint = Ui.c("bg")
        list.overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
        list.isVerticalScrollBarEnabled = false
        list.clipToPadding = false
        list.setPadding(0, 0, 0, Ui.dp(18))
        list.addHeaderView(chartWrap, null, false)
        adapter = PriceAdapter()
        list.adapter = adapter
        root.addView(list, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        view = root
        rebuildChips()
        refresh()
    }

    private class StatRef(val cell: LinearLayout, val value: TextView, val sub: TextView)

    private fun statWithRef(caption: String): StatRef {
        val col = LinearLayout(app)
        col.orientation = LinearLayout.VERTICAL
        col.addView(Ui.text(caption, 8.5f, "semibold", Ui.c("text3")))
        val value = Ui.text("—", 12.5f, "bold", Ui.c("text"))
        value.isSingleLine = true
        col.addView(value, Ui.lpMatchWrap(top = 1))
        val sub = Ui.text("", 8.5f, "medium", Ui.c("text3"))
        sub.isSingleLine = true
        col.addView(sub)
        return StatRef(col, value, sub)
    }

    private fun applyOfficialToggle(checked: Boolean) {
        showOfficial = checked
        app.settings["history_official"] = checked
        app.scheduleSave()
        officialSwitch.setChecked(checked)
        chart.showOfficial = showOfficial && !isGold
        refreshLegend()
        updateGapWarning(primaryGaps())
    }

    private fun primaryGaps(): List<SeriesGap> =
        if (officialOnly) Presenter.seriesGaps(series, official = true)
        else Presenter.seriesGaps(series, isGold = isGold)

    private fun dot(key: String): View {
        val v = View(app)
        v.background = Ui.roundedBg(Ui.c(key), 4f)
        v.layoutParams = LinearLayout.LayoutParams(Ui.dp(8), Ui.dp(8))
        return v
    }

    private fun rebuildChips() {
        chipRow.removeAllViews()
        chipViews.clear()
        val labels = ArrayList<String>(Const.ASSET_LABELS)
        if (asset in Const.WORLD_CROSS && asset !in labels) labels.add(asset)
        for (name in labels) {
            val chip = LinearLayout(app)
            chip.orientation = LinearLayout.HORIZONTAL
            chip.gravity = Gravity.CENTER
            chip.setPadding(Ui.dp(8), 0, Ui.dp(8), 0)
            val label = Ui.text(name, 11f, "semibold", Ui.c("text2"))
            label.isSingleLine = true
            chip.addView(label)
            chip.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(48))
            chip.minimumHeight = Ui.dp(48)
            chip.isClickable = true
            chip.isFocusable = true
            Ui.applyRipple(chip)
            chip.setOnClickListener {
                Ui.haptic(it, "tap")
                selectAsset(name)
            }
            chipRow.addView(chip)
            chipViews[name] = Pair(chip, label)
        }
        // 140+ world currencies live in a scrollable picker instead of flooding the chip row.
        val more = LinearLayout(app)
        more.orientation = LinearLayout.HORIZONTAL
        more.gravity = Gravity.CENTER
        more.setPadding(Ui.dp(8), 0, Ui.dp(8), 0)
        val moreLabel = Ui.text(
            if (asset in Const.WORLD_CROSS) tr("World currencies · %s", asset) else tr("World currencies…"),
            11f, "semibold", Ui.c("text2")
        )
        moreLabel.isSingleLine = true
        more.addView(moreLabel)
        more.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(48))
        more.minimumHeight = Ui.dp(48)
        more.background = Ui.roundedBg(Ui.c("surface"), 15f, Ui.c("border"))
        more.isClickable = true
        more.isFocusable = true
        Ui.applyRipple(more)
        more.setOnClickListener {
            Ui.haptic(it, "tap")
            openWorldSheet()
        }
        chipRow.addView(more)
        updateChipStyles()
    }

    private fun openWorldSheet() {
        app.openSheet(
            title = tr("World currencies"),
            options = Const.WORLD_CROSS.map { it to it },
            selected = asset.takeIf { it in Const.WORLD_CROSS },
            columns = 4,
            caption = tr("Derived official-equivalent cross-rates · not Bank of Algeria publications")
        ) { picked ->
            selectAsset(picked)
        }
    }

    private fun updateChipStyles() {
        for ((name, pair) in chipViews) {
            val selected = name == asset
            val (chip, label) = pair
            chip.background = Ui.roundedBg(
                if (selected) Ui.c("primary") else Ui.c("surface"), 24f,
                if (selected) Ui.c("primary") else Ui.c("border")
            )
            label.setTextColor(if (selected) Ui.c("on_primary") else Ui.c("text2"))
        }
    }

    private fun selectAsset(key: String) {
        if (key == asset || key !in Const.ALL_ASSET_LABELS) return
        asset = key
        app.settings["history_asset"] = key
        app.scheduleSave()
        rebuildChips()
        refresh()
    }

    private fun selectRange(short: String) {
        val def = ranges.firstOrNull { it.short == short } ?: return
        if (def.name == rangeLabel) return
        rangeLabel = def.name
        app.settings["history_range"] = def.name
        app.scheduleSave()
        refresh()
    }

    private fun refreshLegend() {
        legendRow.removeAllViews()
        fun addLegend(key: String, text: String) {
            legendRow.addView(dot(key))
            val tv = Ui.text(text, 9.5f, "semibold", Ui.c("text2"))
            tv.setPadding(Ui.dp(6), 0, Ui.dp(8), 0)
            legendRow.addView(tv)
        }
        if (isGold) {
            addLegend("chart_gold", tr("Gold DZD/g"))
        } else if (derivedOnly) {
            addLegend("chart_official", tr("Derived cross-rate (not BoA)"))
        } else if (officialOnly) {
            addLegend("chart_official", tr("Official BoA"))
        } else {
            addLegend("chart_primary", tr("Parallel mid"))
            if (showOfficial) {
                if (hasDerivedOfficial) {
                    addLegend("chart_official", tr("Derived cross-rate (not BoA)"))
                } else {
                    addLegend("chart_official", tr("Official BoA"))
                }
            }
        }
        legendRow.addView(Ui.spacer())
        legendRow.addView(Ui.text("drag to inspect", 9f, "medium", Ui.c("text3"), Gravity.END))
    }

    fun refresh() {
        isGold = Presenter.assetIsGold(asset)
        officialOnly = false
        val days = ranges.firstOrNull { it.name == rangeLabel }?.days
        officialBox.alpha = if (isGold) 0.4f else 1f
        officialSwitch.disabled = isGold
        officialBox.isEnabled = !isGold
        val shownAsset = tr(asset)
        capLab.text = if (isGold) tr("%s · DZD per gram", shownAsset) else tr("%s · Parallel vs official", shownAsset)
        loadToken++
        val token = loadToken

        val cached = Logic.peekSeries(app.dbPath, asset, days)
        if (cached != null) {
            applySeries(cached.first, cached.second)
            return
        }

        // Don't block the UI thread on DB queries; apply only the latest request.
        readoutLab.text = tr("Loading %s…", tr(asset))
        Thread {
            val loaded = try {
                Logic.loadSeries(app.dbPath, asset, days)
            } catch (_: Exception) {
                Pair(asset, emptyList())
            }
            app.runOnUiThread {
                if (token == loadToken && !app.isFinishing && !app.isDestroyed) {
                    applySeries(loaded.first, loaded.second)
                }
            }
        }.apply {
            isDaemon = true
            priority = Thread.MIN_PRIORITY
            start()
        }
    }

    private fun applySeries(label: String, data: List<SeriesPoint>) {
        series = data
        val shownLabel = tr(label)
        derivedOnly = !isGold && series.isNotEmpty() &&
            series.all { it.source == "world_cross" }
        hasDerivedOfficial = !isGold && series.any { it.source == "world_cross" }
        officialOnly = !isGold && series.isNotEmpty() &&
            series.all { it.buy == null && it.sell == null && it.official != null }
        capLab.text = when {
            isGold -> tr("%s · DZD per gram", shownLabel)
            derivedOnly -> tr("%s · Derived cross-rate", shownLabel)
            officialOnly -> tr("%s · Official BoA", shownLabel)
            hasDerivedOfficial -> tr("%s · Parallel vs derived cross-rate", shownLabel)
            else -> tr("%s · Parallel vs official", shownLabel)
        }
        val hideOfficialControl = isGold || officialOnly
        officialBox.alpha = if (hideOfficialControl) 0.4f else 1f
        officialSwitch.disabled = hideOfficialControl
        officialBox.isEnabled = !hideOfficialControl
        chart.showOfficial = if (officialOnly) true else showOfficial && !isGold
        chart.setData(series, isGold, officialOnly)
        refreshLegend()
        val gaps = primaryGaps()
        val stats = Presenter.seriesStats(series, isGold)
        if (stats.count > 0) {
            val unit = if (isGold) " DZD/g" else " DZD"
            val digits = if (isGold) 0 else 2
            lastLab.text = Presenter.fmtRate(stats.last, digits) + unit
            changeHolder.removeAllViews()
            changeHolder.addView(Ui.changePill(stats.changePct))
            highVal.text = Presenter.fmtRate(stats.high, digits)
            lowVal.text = Presenter.fmtRate(stats.low, digits)
            highDay.text = stats.highDay?.let { Presenter.shortDay(it) } ?: ""
            lowDay.text = stats.lowDay?.let { Presenter.shortDay(it) } ?: ""
            daysVal.text = stats.count.toString()
            readoutLab.text = readoutText(series.last())
        } else {
            lastLab.text = "—"
            changeHolder.removeAllViews()
            changeHolder.addView(Ui.changePill(null))
            highVal.text = "—"
            lowVal.text = "—"
            highDay.text = ""
            lowDay.text = ""
            daysVal.text = "—"
            readoutLab.text = tr("No observations in this range")
        }
        updateGapWarning(gaps)
        rebuildRows(gaps)
    }

    private fun rebuildRows(primaryGaps: List<SeriesGap>) {
        val next = ArrayList<HistoryRow>(series.size + 2)
        next.add(TableHeaderRow)
        if (series.isEmpty()) {
            next.add(EmptyHistoryRow)
        } else {
            val gapByNextDay = primaryGaps.associateBy { it.nextDay }
            for (i in series.indices.reversed()) {
                val item = series[i]
                next.add(PriceHistoryRow(item))
                val missing = gapByNextDay[item.day]
                if (missing != null) next.add(GapHistoryRow(missing))
            }
        }
        rows = next
        adapter.notifyDataSetChanged()
        list.setSelection(0)
    }

    private fun gapSummary(gaps: List<SeriesGap>): String {
        val missing = gaps.sumOf { it.days }
        val largest = gaps.maxByOrNull { it.days } ?: return ""
        val start = Presenter.friendlyDay(largest.startDay)
        val end = Presenter.friendlyDay(largest.endDay)
        val span = if (largest.startDay == largest.endDay) start else "$start → $end"
        return tr(
            "%d missing days in %d gaps · largest %s (%dd)",
            missing, gaps.size, span, largest.days
        )
    }

    private fun updateGapWarning(primaryGaps: List<SeriesGap>) {
        val parts = ArrayList<String>()
        if (primaryGaps.isNotEmpty()) {
            parts.add(
                when {
                    isGold -> gapSummary(primaryGaps)
                    derivedOnly -> tr("Derived: %s", gapSummary(primaryGaps))
                    officialOnly -> tr("Official: %s", gapSummary(primaryGaps))
                    else -> tr("Parallel: %s", gapSummary(primaryGaps))
                }
            )
        }
        if (!isGold && showOfficial && !officialOnly) {
            val officialGaps = Presenter.seriesGaps(series, isGold = false, official = true)
            if (officialGaps.isNotEmpty()) parts.add(tr("Official: %s", gapSummary(officialGaps)))
        }
        if (parts.isEmpty() || series.isEmpty()) {
            gapLab.visibility = View.GONE
        } else {
            gapLab.text = tr("Missing history (real gaps, not interpolated): ") + parts.joinToString(" · ")
            gapLab.visibility = View.VISIBLE
        }
    }

    private fun readoutText(item: SeriesPoint): String {
        val day = Presenter.friendlyDay(item.day)
        if (item.price != null) {
            return "$day  ·  ${Presenter.fmtRate(item.price, 0)} DZD/g  ·  ${item.source}"
        }
        if (officialOnly) {
            val kind = if (derivedOnly) tr("Derived cross-rate") else tr("Official")
            return "$day  ·  $kind ${Presenter.fmtRate(item.official)}  ·  ${item.source}"
        }
        val gap = item.gapPct?.let { String.format(Locale.US, "%.1f%%", it) } ?: "—"
        val base = "$day  ·  ${tr("Buy")} ${Presenter.fmtRate(item.buy)}  ·  ${tr("Sell")} ${Presenter.fmtRate(item.sell)}"
        return if (showOfficial) {
            val offKind = if (item.source == "world_cross") tr("Derived") else tr("Official")
            base + "  ·  $offKind ${Presenter.fmtRate(item.official)}  ·  ${tr("Gap")} $gap"
        } else base
    }

    // ------------------------------------------------------ recycled list rows
    private fun newCellsRow(heightDp: Int): Pair<LinearLayout, Array<TextView>> {
        val row = LinearLayout(app)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        row.setPadding(Ui.dp(16), 0, Ui.dp(16), 0)
        val cells = Array(5) {
            val tv = TextView(app)
            tv.isSingleLine = true
            tv.includeFontPadding = false
            row.addView(tv, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
            tv
        }
        row.layoutParams = AbsListView.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(heightDp)
        )
        return Pair(row, cells)
    }

    private fun setCell(
        tv: TextView, text: String, weight: Float, gravity: Int,
        sizeSp: Float, weightName: String, colorKey: String
    ) {
        tv.visibility = View.VISIBLE
        tv.text = text
        Ui.styleText(tv, sizeSp, weightName, Ui.c(colorKey), gravity)
        val lp = tv.layoutParams as? LinearLayout.LayoutParams
            ?: LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, weight)
        lp.width = 0
        lp.height = ViewGroup.LayoutParams.MATCH_PARENT
        lp.weight = weight
        lp.gravity = gravity
        tv.layoutParams = lp
    }

    private inner class PriceAdapter : BaseAdapter() {
        override fun getCount(): Int = rows.size
        override fun getItem(position: Int): Any = rows[position]
        override fun getItemId(position: Int): Long = position.toLong()
        override fun getViewTypeCount(): Int = 4
        override fun areAllItemsEnabled(): Boolean = false
        override fun isEnabled(position: Int): Boolean = false
        override fun getItemViewType(position: Int): Int = when (rows[position]) {
            TableHeaderRow -> 0
            is PriceHistoryRow -> 1
            is GapHistoryRow -> 2
            else -> 3
        }

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            return when (val row = rows[position]) {
                TableHeaderRow -> bindHeader(convertView)
                is PriceHistoryRow -> bindPrice(convertView, row.item)
                is GapHistoryRow -> bindGap(convertView, row.gap)
                else -> bindEmpty(convertView)
            }
        }

        private fun bindHeader(convertView: View?): View {
            val root: LinearLayout
            val cells: Array<TextView>
            if (convertView == null) {
                val made = newCellsRow(28)
                root = made.first
                cells = made.second
                root.tag = CellsHolder(cells)
            } else {
                root = convertView as LinearLayout
                cells = (root.tag as CellsHolder).cells
            }
            if (isGold) {
                setCell(cells[0], tr("Day"), 1.25f, Gravity.START, 9.5f, "semibold", "text3")
                setCell(cells[1], tr("DZD/g"), 1.0f, Gravity.END, 9.5f, "semibold", "text3")
                setCell(cells[2], tr("Source"), 1.0f, Gravity.END, 9.5f, "semibold", "text3")
                cells[3].visibility = View.GONE
                cells[4].visibility = View.GONE
            } else {
                setCell(cells[0], tr("Day"), 1.25f, Gravity.START, 9.5f, "semibold", "text3")
                setCell(cells[1], tr("Buy"), 0.9f, Gravity.END, 9.5f, "semibold", "text3")
                setCell(cells[2], tr("Sell"), 0.9f, Gravity.END, 9.5f, "semibold", "text3")
                setCell(
                    cells[3],
                    if (derivedOnly) tr("Derived") else tr("Official"),
                    0.95f, Gravity.END, 9.5f, "semibold", "text3"
                )
                setCell(cells[4], tr("Gap"), 0.78f, Gravity.END, 9.5f, "semibold", "text3")
            }
            return root
        }

        private fun bindPrice(convertView: View?, item: SeriesPoint): View {
            val root: LinearLayout
            val cells: Array<TextView>
            if (convertView == null) {
                val made = newCellsRow(34)
                root = made.first
                cells = made.second
                root.tag = CellsHolder(cells)
            } else {
                root = convertView as LinearLayout
                cells = (root.tag as CellsHolder).cells
            }
            if (isGold) {
                setCell(cells[0], Presenter.friendlyDay(item.day), 1.25f, Gravity.START, 10f, "medium", "text2")
                setCell(cells[1], Presenter.fmtRate(item.price, 0), 1.0f, Gravity.END, 10f, "semibold", "text")
                setCell(cells[2], item.source, 1.0f, Gravity.END, 10f, "medium", "text3")
                cells[3].visibility = View.GONE
                cells[4].visibility = View.GONE
            } else {
                val gap = item.gapPct?.let { String.format(Locale.US, "%.1f%%", it) } ?: "—"
                setCell(cells[0], Presenter.friendlyDay(item.day), 1.25f, Gravity.START, 10f, "medium", "text2")
                setCell(cells[1], Presenter.fmtRate(item.buy), 0.9f, Gravity.END, 10f, "semibold", "text")
                setCell(cells[2], Presenter.fmtRate(item.sell), 0.9f, Gravity.END, 10f, "semibold", "text")
                setCell(cells[3], Presenter.fmtRate(item.official), 0.95f, Gravity.END, 10f, "semibold", "text")
                setCell(cells[4], gap, 0.78f, Gravity.END, 10f, "semibold", "gold_text")
            }
            return root
        }

        private fun bindGap(convertView: View?, gap: SeriesGap): View {
            val tv: TextView
            if (convertView == null) {
                tv = Ui.text("", 9.5f, "semibold", Ui.c("gold_text"), Gravity.CENTER)
                tv.setPadding(Ui.dp(16), 0, Ui.dp(16), 0)
                tv.layoutParams = AbsListView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(22)
                )
                tv.tag = GapHolder(tv)
            } else {
                tv = (convertView.tag as GapHolder).text
            }
            tv.text = "⋯ " + tr(
                "Missing %d days: %s → %s",
                gap.days, Presenter.friendlyDay(gap.startDay), Presenter.friendlyDay(gap.endDay)
            )
            return tv
        }

        private fun bindEmpty(convertView: View?): View {
            if (convertView != null) return convertView
            val box = LinearLayout(app)
            box.orientation = LinearLayout.VERTICAL
            box.gravity = Gravity.CENTER_HORIZONTAL
            box.setPadding(Ui.dp(16), Ui.dp(28), Ui.dp(16), Ui.dp(28))
            box.addView(Ui.text("No observations in this range", 12f, "semibold", Ui.c("text2"), Gravity.CENTER))
            box.addView(
                Ui.text("Try a longer range or sync for fresh data", 10.5f, "regular", Ui.c("text3"), Gravity.CENTER),
                Ui.lpMatchWrap(top = 4)
            )
            box.layoutParams = AbsListView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            )
            return box
        }
    }
}
