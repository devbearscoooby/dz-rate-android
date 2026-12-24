package org.dzrate.app.core

import java.util.Locale

data class FxComparison(
    val ok: Boolean = false,
    val spread: Double? = null,
    val spreadPct: Double? = null,
    val sellToChanger: Double? = null,
    val buyFromChanger: Double? = null,
    val spreadTotal: Double? = null,
    val officialTotal: Double? = null,
    val officialDiff: Double? = null,
    val officialDiffPct: Double? = null
)

data class GoldKaratValue(val karat: Int, val perGram: Double?, val total: Double?)

data class CsvObservation(
    val day: String,
    val observedAt: String,
    val assetType: String,
    val code: String,
    val karat: Int?,
    val source: String,
    val buy: Double?,
    val sell: Double?,
    val mid: Double?,
    val official: Double?,
    val sourceUrl: String?,
    val backfilled: Boolean
)

/** Pure calculations and export helpers for the extended feature set. */
object FeatureCalc {
    fun compareFx(amount: Double, info: FxItem?): FxComparison {
        if (info == null) return FxComparison()
        val buy = info.buy
        val sell = info.sell
        val spread = if (buy != null && sell != null) sell - buy else null
        val spreadPct = if (spread != null && buy != null && buy != 0.0) spread / buy * 100.0 else null
        val sellTotal = Presenter.moneyTotal(amount, buy)
        val buyTotal = Presenter.moneyTotal(amount, sell)
        val spreadTotal = if (sellTotal != null && buyTotal != null) buyTotal - sellTotal else null
        val officialTotal = Presenter.moneyTotal(amount, info.official)
        val officialDiff = if (sellTotal != null && officialTotal != null) sellTotal - officialTotal else null
        val officialDiffPct =
            if (officialDiff != null && officialTotal != null && officialTotal != 0.0) {
                officialDiff / officialTotal * 100.0
            } else null
        return FxComparison(
            ok = true, spread = spread, spreadPct = spreadPct,
            sellToChanger = sellTotal, buyFromChanger = buyTotal,
            spreadTotal = spreadTotal, officialTotal = officialTotal,
            officialDiff = officialDiff, officialDiffPct = officialDiffPct
        )
    }

    fun compareGold(grams: Double, prices: Map<Int, Double?>): List<GoldKaratValue> {
        return Const.GOLD_KARATS.map { k ->
            val price = prices[k]
            GoldKaratValue(k, price, Presenter.moneyTotal(grams, price))
        }
    }

    fun gramsForBudget(budget: Double, perGram: Double?): Double? {
        if (perGram == null || perGram <= 0.0 || budget < 0.0 || !budget.isFinite()) return null
        return budget / perGram
    }

    fun normalizeFavourites(list: List<String>?): List<String> {
        if (list == null) return emptyList()
        val out = ArrayList<String>()
        for (raw in list) {
            val code = raw.trim().uppercase(Locale.US)
            if (code in Const.ALL_TRACKED && code !in out) out.add(code)
        }
        return out
    }

    fun favouriteCodes(settings: Map<String, Any?>): List<String> {
        val raw = settings["favourites"]
        val list = when (raw) {
            is List<*> -> raw.mapNotNull { it?.toString() }
            is String -> raw.split(',').map { it.trim() }
            else -> emptyList()
        }
        return normalizeFavourites(list)
    }

    fun splitFavourites(
        items: List<FxItem>,
        favourites: List<String>
    ): Pair<List<FxItem>, List<FxItem>> {
        val favSet = favourites.toSet()
        return Pair(items.filter { it.code in favSet }, items.filter { it.code !in favSet })
    }

    /** Compact widget text model (pure so it can be tested offline). */
    data class WidgetData(
        val title: String,
        val updated: String,
        val gold24: String,
        val gold21: String,
        val gold18: String,
        val eur: String,
        val usd: String,
        val empty: Boolean
    )

    fun widgetData(dashboard: Dashboard): WidgetData {
        if (dashboard.empty || (dashboard.fx.isEmpty() && dashboard.gold.isEmpty())) {
            return WidgetData("DZ Rate", Strings.t("No data"), "—", "—", "—", "—", "—", true)
        }
        val goldBy = dashboard.gold.associateBy { it.karat }
        fun g(k: Int): String = goldBy[k]?.price?.let { Presenter.fmtRate(it, 0) } ?: "—"
        val fxBy = dashboard.fx.associateBy { it.code }
        fun fx(code: String): String {
            val item = fxBy[code] ?: return "—"
            val buy = Presenter.fmtRate(item.buy)
            val sell = Presenter.fmtRate(item.sell)
            return "$buy / $sell"
        }
        val updated = Presenter.friendlyDay(dashboard.today)
        return WidgetData("DZ Rate", updated, g(24), g(21), g(18), fx("EUR"), fx("USD"), false)
    }
}

/** RFC 4180 CSV builder, pure and testable. */
object Csv {
    fun escape(value: String?): String {
        if (value == null) return ""
        val needsQuote = value.any { it == ',' || it == '"' || it == '\n' || it == '\r' }
        if (!needsQuote) return value
        return "\"" + value.replace("\"", "\"\"") + "\""
    }

    fun line(values: List<String?>): String = values.joinToString(",") { escape(it) }

    private fun num(value: Double?): String =
        if (value == null) "" else String.format(Locale.US, "%.6f", value).trimEnd('0').trimEnd('.')

    fun observationsCsv(rows: List<CsvObservation>): String {
        val sb = StringBuilder()
        sb.append(line(listOf(
            "date", "observed_at", "asset_type", "code", "karat", "source",
            "buy", "sell", "mid", "official", "backfilled", "source_url"
        ))).append("\r\n")
        for (r in rows) {
            sb.append(line(listOf(
                r.day, r.observedAt, r.assetType, r.code, r.karat?.toString(), r.source,
                num(r.buy), num(r.sell), num(r.mid), num(r.official),
                if (r.backfilled) "1" else "0", r.sourceUrl
            ))).append("\r\n")
        }
        return sb.toString()
    }

    fun seriesCsv(label: String, isGold: Boolean, series: List<SeriesPoint>): String {
        val sb = StringBuilder()
        if (isGold) {
            sb.append(line(listOf("date", "asset", "price_dzd_per_g", "source"))).append("\r\n")
            for (p in series) {
                sb.append(line(listOf(p.day, label, num(p.price), p.source))).append("\r\n")
            }
        } else {
            sb.append(line(listOf(
                "date", "asset", "buy", "sell", "mid", "official", "gap_pct", "source"
            ))).append("\r\n")
            for (p in series) {
                sb.append(line(listOf(
                    p.day, label, num(p.buy), num(p.sell), num(p.mid),
                    num(p.official), num(p.gapPct), p.source
                ))).append("\r\n")
            }
        }
        return sb.toString()
    }
}
