package org.dzrate.app.core

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.roundToLong

data class SeriesStats(
    val count: Int,
    val firstDay: String?,
    val lastDay: String?,
    val open: Double?,
    val last: Double?,
    val high: Double?,
    val low: Double?,
    val changeAbs: Double?,
    val changePct: Double?,
    val highDay: String? = null,
    val lowDay: String? = null
)

data class SeriesGap(
    val startDay: String,
    val endDay: String,
    val days: Int,
    val nextDay: String
)

data class AlertLevel(val kind: String, val key: String, val label: String, val value: Any?)

data class ConverterFxResult(
    val ok: Boolean,
    val code: String? = null,
    val buyRate: Double? = null,
    val sellRate: Double? = null,
    val midRate: Double? = null,
    val sellToChanger: Double? = null,
    val buyFromChanger: Double? = null,
    val officialTotal: Double? = null,
    val gapPct: Double? = null,
    val day: String? = null,
    val source: String? = null
)

data class ConverterGoldResult(
    val ok: Boolean,
    val karat: Int? = null,
    val total: Double? = null,
    val perGram: Double? = null,
    val day: String? = null,
    val source: String? = null
)

/** UI-facing formatting and small calculations (pure, unit-testable). */
object Presenter {
    fun fmtNum(value: Double?, digits: Int = 2): String {
        if (value == null) return "—"
        return String.format(Locale.US, "%,.${digits}f", value)
    }

    fun fmtRate(value: Double?, digits: Int = 2): String {
        if (value == null) return "—"
        val a = abs(value)
        if (a > 0.0 && a < 1.0) {
            val dec = when {
                a < 0.001 -> 6
                a < 0.01 -> 5
                a < 0.1 -> 4
                else -> 3
            }
            return String.format(Locale.US, "%,.${dec}f", value)
        }
        return fmtNum(value, digits)
    }

    fun fmtDzd(value: Double?): String {
        if (value == null) return "—"
        return if (abs(value) < 100.0) fmtRate(value) else fmtInt(value)
    }

    fun fmtInt(value: Double?): String {
        if (value == null) return "—"
        return String.format(Locale.US, "%,.0f", value)
    }

    fun fmtPct(value: Double?, digits: Int = 2): String {
        if (value == null) return "—"
        return String.format(Locale.US, "%+.${digits}f%%", value)
    }

    fun fmtCompact(value: Double?): String {
        if (value == null) return "—"
        val a = abs(value)
        return when {
            a >= 1_000_000 -> String.format(Locale.US, "%.1fM", value / 1_000_000.0)
            a >= 1000 -> String.format(Locale.US, "%.1fk", value / 1000.0)
            a >= 100 -> String.format(Locale.US, "%.0f", value)
            else -> String.format(Locale.US, "%.1f", value)
        }
    }

    /** Axis label precision that stays readable (and distinct) for narrow ranges. */
    fun fmtAxis(value: Double, span: Double): String {
        val a = abs(value)
        val s = abs(span)
        if (a >= 1_000_000) return String.format(Locale.US, "%.2fM", value / 1_000_000.0)
        if (a >= 1000) {
            val digits = if (s < 100) 2 else if (s < 1000) 1 else 0
            return String.format(Locale.US, "%,.${digits}f", value)
        }
        val decimals = when {
            s < 0.1 -> 3
            s < 2 -> 2
            s < 20 -> 1
            else -> 0
        }
        return String.format(Locale.US, "%.${decimals}f", value)
    }

    /** Python-style `:g` for alert levels / thresholds. */
    fun fmtG(value: Any?): String {
        val d = value.asNumber() ?: return value?.toString() ?: "—"
        if (d == Math.floor(d) && abs(d) < 1e15) return d.toLong().toString()
        return String.format(Locale.US, "%.6f", d).trimEnd('0').trimEnd('.')
    }

    fun direction(value: Double?, eps: Double = 0.005): String {
        if (value == null) return "flat"
        if (value > eps) return "up"
        if (value < -eps) return "down"
        return "flat"
    }

    fun trendLabel(changePct: Double?): String = when (direction(changePct)) {
        "up" -> "Rising"
        "down" -> "Falling"
        else -> "Steady"
    }

    // ------------------------------------------------------------ timestamps
    private val FRACTION_RE = Regex("^(\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2})\\.\\d+")
    private val HAS_ZONE_RE = Regex("[+-]\\d{2}:?\\d{2}$")
    private val COMPACT_OFFSET_RE = Regex("([+-]\\d{2})(\\d{2})$")

    fun parseIso(value: String?): Long? {
        if (value.isNullOrBlank()) return null
        var text = value.trim().replace(' ', 'T')
        // strip fractional seconds
        text = FRACTION_RE.replace(text, "$1")
        if (text.endsWith("Z")) text = text.substring(0, text.length - 1) + "+00:00"
        val hasZone = HAS_ZONE_RE.containsMatchIn(text)
        // Normalize +HHMM to +HH:MM
        text = COMPACT_OFFSET_RE.replace(text, "$1:$2")
        val patterns = if (hasZone) listOf("yyyy-MM-dd'T'HH:mm:ssXXX") else listOf("yyyy-MM-dd'T'HH:mm:ss")
        if (text.length == 10) {
            return try {
                SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
                    timeZone = TimeZone.getTimeZone("UTC"); isLenient = false
                }.parse(text)?.time
            } catch (_: Exception) {
                null
            }
        }
        for (p in patterns) {
            try {
                val fmt = SimpleDateFormat(p, Locale.US).apply {
                    timeZone = if (hasZone) TimeZone.getDefault() else TimeZone.getTimeZone("UTC")
                    isLenient = false
                }
                val date = fmt.parse(text)
                if (date != null) return date.time
            } catch (_: Exception) {
            }
        }
        return null
    }

    fun relativeTime(value: String?, nowMs: Long = System.currentTimeMillis()): String {
        val ts = parseIso(value) ?: return ""
        val secs = maxOf(0L, (nowMs - ts) / 1000L)
        if (secs < 60) return Strings.t("just now")
        if (secs < 3600) return Strings.t("%d min ago", secs / 60)
        if (secs < 86400) return Strings.t("%d h ago", secs / 3600)
        val days = secs / 86400
        if (days == 1L) return Strings.t("yesterday")
        if (days < 14) return Strings.t("%d days ago", days)
        val cal = java.util.Calendar.getInstance(TimeZone.getTimeZone("UTC"))
        cal.timeInMillis = ts
        val d = cal.get(java.util.Calendar.DAY_OF_MONTH)
        val m = cal.get(java.util.Calendar.MONTH) + 1
        val y = cal.get(java.util.Calendar.YEAR)
        return (if (d < 10) "0$d" else "$d") + " " + Strings.monthShort(m) + " " + y
    }

    /** Pack civil YYYY-MM-DD into a Long (year*10000 + month*100 + day) without allocations. */
    private fun civilPacked(ordinal: Long): Long {
        val z = ordinal + 719468
        val era = (if (z >= 0) z else z - 146096) / 146097
        val doe = z - era * 146097
        val yoe = (doe - doe / 1460 + doe / 36524 - doe / 146096) / 365
        val y = yoe + era * 400
        val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
        val mp = (5 * doy + 2) / 153
        val d = doy - (153 * mp + 2) / 5 + 1
        val m = mp + if (mp < 10) 3 else -9
        val yr = y + if (m <= 2) 1 else 0
        return yr * 10000L + m * 100L + d
    }

    fun friendlyDay(day: String?): String {
        if (day == null) return ""
        val ord = dayOrdinal(day) ?: return day
        val packed = civilPacked(ord)
        val d = (packed % 100).toInt()
        val m = ((packed / 100) % 100).toInt()
        val y = (packed / 10000).toInt()
        if (m !in 1..12) return day
        return (if (d < 10) "0$d" else "$d") + " " + Strings.monthShort(m) + " " + y
    }

    fun shortDay(day: String?): String {
        if (day == null) return ""
        val ord = dayOrdinal(day) ?: return day
        val packed = civilPacked(ord)
        val d = (packed % 100).toInt()
        val m = ((packed / 100) % 100).toInt()
        if (m !in 1..12) return day
        return (if (d < 10) "0$d" else "$d") + " " + Strings.monthShort(m)
    }

    // ---------------------------------------------------------------- series
    private fun shiftDay(day: String, offsetDays: Int): String? {
        val ord = dayOrdinal(day) ?: return null
        return ordinalToDay(ord + offsetDays)
    }

    /** Missing calendar-day ranges between observed dates (never extrapolated). */
    fun gapsForDays(daysIn: List<String>): List<SeriesGap> {
        if (daysIn.size < 2) return emptyList()
        val ords = ArrayList<Long>(daysIn.size)
        for (raw in daysIn) {
            val ord = dayOrdinal(raw) ?: continue
            ords.add(ord)
        }
        if (ords.size < 2) return emptyList()
        ords.sort()
        val gaps = ArrayList<SeriesGap>()
        var prev = ords[0]
        for (i in 1 until ords.size) {
            val cur = ords[i]
            if (cur == prev) continue
            val diff = (cur - prev).toInt()
            if (diff > 1) {
                gaps.add(
                    SeriesGap(
                        ordinalToDay(prev + 1), ordinalToDay(cur - 1),
                        diff - 1, ordinalToDay(cur)
                    )
                )
            }
            prev = cur
        }
        return gaps
    }

    fun seriesGaps(
        series: List<SeriesPoint>,
        isGold: Boolean = false,
        official: Boolean = false
    ): List<SeriesGap> {
        val days = series.mapNotNull { p ->
            if (official) {
                if (p.official != null) p.day else null
            } else {
                val v = if (isGold) p.price else p.mid
                if (v != null) p.day else null
            }
        }
        return gapsForDays(days)
    }

    fun seriesStats(series: List<SeriesPoint>, isGold: Boolean = false): SeriesStats {
        val pts = ArrayList<Pair<String, Double>>()
        for (item in series) {
            val value = if (isGold) item.price else item.mid
            if (value != null) pts.add(Pair(item.day, value))
        }
        if (pts.isEmpty()) {
            return SeriesStats(0, null, null, null, null, null, null, null, null)
        }
        val firstDay = pts.first().first
        val first = pts.first().second
        val lastDay = pts.last().first
        val last = pts.last().second
        val highPt = pts.maxByOrNull { it.second }!!
        val lowPt = pts.minByOrNull { it.second }!!
        val high = highPt.second
        val low = lowPt.second
        val change = last - first
        val pct = if (first != 0.0) change / first * 100.0 else null
        return SeriesStats(pts.size, firstDay, lastDay, first, last, high, low, change, pct, highPt.first, lowPt.first)
    }

    // -------------------------------------------------------------- alerts
    fun alertKind(message: String?): String {
        val text = (message ?: "").lowercase(Locale.US)
        return when {
            text.contains("crossed above") ||
                (text.contains("franchi") && text.contains("hausse")) ||
                (text.contains("تجاوز") && text.contains("صعود")) -> "above"
            text.contains("crossed below") ||
                (text.contains("franchi") && text.contains("baisse")) ||
                (text.contains("تجاوز") && text.contains("هبوط")) -> "below"
            else -> "move"
        }
    }

    fun alertTitle(message: String?): String {
        val text = (message ?: "").trim()
        val colon = text.indexOf(':')
        if (colon >= 0) return text.substring(0, colon).trim()
        for (marker in listOf(" crossed above ", " crossed below ", " a franchi ", " تجاوز ")) {
            val at = text.indexOf(marker)
            if (at >= 0) return text.substring(0, at).trim()
        }
        return text.take(24)
    }

    fun alertDetail(message: String?): String {
        val text = (message ?: "").trim()
        val colon = text.indexOf(':')
        if (colon >= 0) return text.substring(colon + 1).trim()
        val crossed = text.indexOf(" crossed ")
        if (crossed >= 0) return "crossed " + text.substring(crossed + 9).trim()
        for (marker in listOf(" a franchi ", " تجاوز ")) {
            val at = text.indexOf(marker)
            if (at >= 0) return marker.trim() + " " + text.substring(at + marker.length).trim()
        }
        return text
    }

    fun parseLevels(cfg: Map<String, Any?>?): List<AlertLevel> {
        val rows = ArrayList<AlertLevel>()
        if (cfg == null) return rows
        for (kind in listOf("above", "below")) {
            val mapping = cfg[kind].asStringMap() ?: continue
            for (key in mapping.keys.sorted()) {
                var label = key
                if (key.startsWith("gold_")) {
                    val digits = key.substringAfter("gold_")
                    if (digits.isNotEmpty() && digits.all { it.isDigit() }) {
                        label = "Gold ${digits}K"
                    }
                }
                rows.add(AlertLevel(kind, key, label, mapping[key]))
            }
        }
        return rows
    }

    fun thresholds(cfg: Map<String, Any?>?, default: Double = 1.5): Double {
        val raw = cfg?.get("threshold_pct")
        val value = if (raw is Number) raw.toDouble() else raw?.toString()?.toDoubleOrNull()
        return if (value != null && value > 0) value else default
    }

    // ----------------------------------------------------------- converter
    fun moneyTotal(amount: Double?, rate: Double?): Double? {
        if (amount == null || rate == null) return null
        return amount * rate
    }

    fun converterFx(amount: Double, info: FxItem?): ConverterFxResult {
        if (info == null) return ConverterFxResult(false)
        return ConverterFxResult(
            ok = true,
            code = info.code,
            buyRate = info.buy,
            sellRate = info.sell,
            midRate = info.mid,
            sellToChanger = moneyTotal(amount, info.buy),
            buyFromChanger = moneyTotal(amount, info.sell),
            officialTotal = moneyTotal(amount, info.official),
            gapPct = info.gapPct,
            day = info.day,
            source = info.source
        )
    }

    fun converterGold(grams: Double, info: GoldItem?): ConverterGoldResult {
        if (info == null) return ConverterGoldResult(false)
        return ConverterGoldResult(
            ok = true,
            karat = info.karat,
            total = moneyTotal(grams, info.price),
            perGram = info.price,
            day = info.day,
            source = info.source
        )
    }

    fun parseAmount(text: String?, default: Double = 0.0): Double {
        val value = text?.replace(',', '.')?.trim()?.toDoubleOrNull() ?: return default
        if (!value.isFinite() || value < 0) return default
        return value
    }

    fun assetIsGold(label: String?): Boolean =
        (label ?: "").trim().lowercase(Locale.US).startsWith("gold")

    fun assetKarat(label: String?, default: Int = 18): Int {
        val digits = (label ?: "").filter { it.isDigit() }
        val value = digits.toIntOrNull() ?: default
        return if (value in listOf(24, 21, 18)) value else default
    }

    @Suppress("unused")
    private fun round(value: Double): Long = value.roundToLong()
}
