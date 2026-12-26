package org.dzrate.app.core

import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** Data model, constants and validation shared by parsers, storage and UI. */
data class Obs(
    val assetType: String,
    val code: String,
    val karat: Int?,
    val source: String,
    val observedAt: String,
    val buy: Double?,
    val sell: Double?,
    val official: Double?,
    val sourceUrl: String,
    val backfilled: Boolean = false,
    val rawHash: String = ""
) {
    val mid: Double?
        get() {
            if (buy == null && sell == null) return null
            val vals = listOfNotNull(buy, sell)
            return vals.sum() / vals.size
        }
}

class ParseException(message: String) : RuntimeException(message)
class BusyException(message: String) : RuntimeException(message)

object Const {
    val PARALLEL_TRACKED = listOf("EUR", "USD", "GBP", "CAD", "AED", "SAR", "TND", "TRY")
    val OFFICIAL_EXTRA = listOf(
        "CHF", "CNY", "DKK", "JPY", "KWD", "LYD", "MAD", "MRU", "NOK", "SEK", "XDR"
    )
    val TRACKED = PARALLEL_TRACKED + OFFICIAL_EXTRA
    /** Additional world currencies derived from the BoA official USD/DZD anchor. */
    val WORLD_CROSS = WorldCurrencies.CODES
    /** Every fiat currency shown in Market/Converter/History. */
    val ALL_TRACKED = (TRACKED + WORLD_CROSS).distinct()
    val CRYPTO = listOf("USDT")
    val CORE = listOf("EUR", "USD", "GBP", "CAD")
    val GOLD_KARATS = listOf(24, 21, 18)
    val SOURCE_PRIORITY = listOf(
        "exchangedz", "eurodz", "eurdzd_mit", "bda", "dzforex", "coursdevise",
        "world_cross", "binance_p2p"
    )
    val SOURCE_LABELS = mapOf(
        "exchangedz" to "Exchange DZ",
        "eurodz" to "EuroDZ",
        "eurdzd_mit" to "EUR/DZD open dataset (MIT)",
        "bda" to "BoA (AllRatesToday)",
        "dzforex" to "DZForex archive",
        "coursdevise" to "CoursDevise",
        "world_cross" to "World cross (BoA USD)",
        "binance_p2p" to "Binance P2P"
    )

    val EXDZ_BASE = "https://www.exchangedz.com/fr"
    val EXDZ_HUB = "$EXDZ_BASE/taux"
    val EXDZ_GOLD = "$EXDZ_BASE/or"
    val COURSDEVISE_RATES = "https://coursdevise.com/assets/rates.js"
    val EURODZ_DATA = "https://eurodz.com/data.json"
    val EURODZ_HISTORY_CODES = listOf("EUR", "USD", "GBP")
    val WORLD_RATES_URL = "https://cdn.jsdelivr.net/npm/@fawazahmed0/currency-api@latest/v1/currencies/usd.min.json"
    val BINANCE_P2P_SEARCH = "https://p2p.binance.com/bapi/c2c/v2/friendly/c2c/adv/search"
    val REDOTPAY_URL = "https://www.redotpay.com/"
    const val UA = "dz-rate/0.0.2 (+local informational rate tracker; polite)"

    const val FX_MIN = 0.1
    const val FX_MAX = 5000.0
    const val OFFICIAL_MIN = 0.05
    const val OFFICIAL_MAX = 3000.0
    /** Derived world cross-rates can be worth less than 0.05 DZD (e.g. IRR/LBP). */
    const val WORLD_CROSS_MIN = 0.0001
    const val GOLD_MIN = 500.0
    const val GOLD_MAX = 200000.0

    val GOLD_LABELS = mapOf(24 to "Gold 24K", 21 to "Gold 21K", 18 to "Gold 18K")
    val ASSET_LABELS = TRACKED + CRYPTO + listOf("Gold 24K", "Gold 21K", "Gold 18K")
    val ALL_ASSET_LABELS = (ALL_TRACKED + CRYPTO + listOf("Gold 24K", "Gold 21K", "Gold 18K")).distinct()
    val CURRENCY_NAMES: Map<String, String> = linkedMapOf(
        "EUR" to "Euro",
        "USD" to "US Dollar",
        "GBP" to "British Pound",
        "CAD" to "Canadian Dollar",
        "AED" to "UAE Dirham",
        "SAR" to "Saudi Riyal",
        "TND" to "Tunisian Dinar",
        "TRY" to "Turkish Lira",
        "CHF" to "Swiss Franc",
        "CNY" to "Chinese Yuan",
        "DKK" to "Danish Krone",
        "JPY" to "Japanese Yen",
        "KWD" to "Kuwaiti Dinar",
        "LYD" to "Libyan Dinar",
        "MAD" to "Moroccan Dirham",
        "MRU" to "Mauritanian Ouguiya",
        "NOK" to "Norwegian Krone",
        "SEK" to "Swedish Krona",
        "XDR" to "IMF SDR",
        "USDT" to "Tether · Binance P2P"
    ).apply {
        for ((code, name) in WorldCurrencies.NAMES) {
            if (!containsKey(code)) put(code, name)
        }
    }

    val ALGIERS: TimeZone = TimeZone.getTimeZone("GMT+1")
    val UTC: TimeZone = TimeZone.getTimeZone("UTC")

    fun sourceRank(source: String): Int {
        val i = SOURCE_PRIORITY.indexOf(source)
        return if (i < 0) SOURCE_PRIORITY.size else i
    }
}

fun sha256Prefix(text: String): String {
    val digest = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
    val hex = "0123456789abcdef"
    val sb = StringBuilder(16)
    for (i in 0 until 8) {
        val b = digest[i].toInt() and 0xff
        sb.append(hex[b ushr 4]).append(hex[b and 15])
    }
    return sb.toString()
}

fun newDateFormat(pattern: String, tz: TimeZone = Const.UTC): SimpleDateFormat =
    SimpleDateFormat(pattern, Locale.US).apply {
        timeZone = tz
        isLenient = false
    }

fun todayAlgiers(): String = newDateFormat("yyyy-MM-dd", Const.ALGIERS).format(Date())
fun nowAlgiersIso(): String = newDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", Const.ALGIERS).format(Date())
fun nowUtcIso(): String = newDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", Const.UTC).format(Date())

fun parseDay(value: String?): Date? {
    if (value == null || value.length < 10) return null
    return try {
        newDateFormat("yyyy-MM-dd").parse(value.substring(0, 10))
    } catch (_: Exception) {
        null
    }
}

/** Civil date (YYYY-MM-DD) from a day ordinal, without SimpleDateFormat/Date allocation. */
fun ordinalToDay(ordinal: Long): String {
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
    val sb = StringBuilder(10)
    val ys = yr.toString()
    for (i in ys.length until 4) sb.append('0')
    sb.append(ys).append('-')
    if (m < 10) sb.append('0')
    sb.append(m).append('-')
    if (d < 10) sb.append('0')
    sb.append(d)
    return sb.toString()
}

/** Fast civil-day ordinal (days since 1970-01-01) without allocating a DateFormat. */
fun dayOrdinal(value: String?): Long? {
    if (value == null || value.length < 10) return null
    if (value[4] != '-' || value[7] != '-') return null
    val y = value.substring(0, 4).toIntOrNull() ?: return null
    val m = value.substring(5, 7).toIntOrNull() ?: return null
    val d = value.substring(8, 10).toIntOrNull() ?: return null
    if (m !in 1..12) return null
    val leap = (y % 4 == 0 && y % 100 != 0) || y % 400 == 0
    val maxDay = when (m) {
        2 -> if (leap) 29 else 28
        4, 6, 9, 11 -> 30
        else -> 31
    }
    if (d !in 1..maxDay) return null
    val yAdj = if (m <= 2) y - 1 else y
    val era = (if (yAdj >= 0) yAdj else yAdj - 399) / 400
    val yoe = yAdj - era * 400
    val doy = (153 * (m + if (m > 2) -3 else 9) + 2) / 5 + d - 1
    val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
    return era * 146097L + doe - 719468L
}

fun daysBetween(dateStr: String?, today: String): Int? {
    if (dateStr.isNullOrBlank()) return null
    val a = dayOrdinal(dateStr) ?: return null
    val b = dayOrdinal(today) ?: return null
    return (b - a).toInt()
}

fun msToDate(ms: String): String {
    val millis = ms.toLongOrNull() ?: return ms
    return ordinalToDay(Math.floorDiv(millis, 86_400_000L))
}

private val DATE_ONLY_RE = Regex("^\\d{4}-\\d{2}-\\d{2}$")
private val ISO_STAMP_RE = Regex("^(\\d{4})-(\\d{2})-(\\d{2})T(\\d{2}):(\\d{2}):(\\d{2})(?:\\.\\d+)?(Z|[+-]\\d{2}:?\\d{2})$")
private val JS_DATE_RE = Regex("^\\w{3} (\\w{3}) (\\d{1,2}) (\\d{4}) (\\d{2}:\\d{2}:\\d{2}) GMT([+-]\\d{4})")

fun normalizeExdzTime(value: String?): String? {
    if (value.isNullOrBlank()) return null
    val v = value.trim()
    if (DATE_ONLY_RE.matches(v)) return v
    // ISO-8601: 2026-12-23T13:00:36+01:00 / Z
    val m = ISO_STAMP_RE.matchEntire(v)
    if (m != null) {
        val g = m.groupValues
        val cal = Calendar.getInstance(Const.UTC)
        cal.clear()
        cal.set(g[1].toInt(), g[2].toInt() - 1, g[3].toInt(), g[4].toInt(), g[5].toInt(), g[6].toInt())
        val offset = g[7]
        var offsetMs = 0L
        if (offset != "Z") {
            val clean = offset.replace(":", "")
            val sign = if (clean.startsWith("-")) -1 else 1
            val hh = clean.substring(1, 3).toInt()
            val mm = clean.substring(3, 5).toInt()
            offsetMs = sign * ((hh * 60L + mm) * 60_000L)
        }
        val utc = Date(cal.timeInMillis - offsetMs)
        return newDateFormat("yyyy-MM-dd'T'HH:mm:ss'+00:00'", Const.UTC).format(utc)
    }
    // JS Date string: Wed Dec 23 2026 12:00:36 GMT+0000 (...)
    val jm = JS_DATE_RE.find(v)
    if (jm != null) {
        return try {
            val fmt = SimpleDateFormat("yyyy MMM dd HH:mm:ss Z", Locale.US).apply {
                timeZone = Const.UTC
                isLenient = false
            }
            val date = fmt.parse("${jm.groupValues[3]} ${jm.groupValues[1]} ${jm.groupValues[2]} ${jm.groupValues[4]} ${jm.groupValues[5]}")
                ?: return null
            newDateFormat("yyyy-MM-dd'T'HH:mm:ss'+00:00'", Const.UTC).format(date)
        } catch (_: Exception) {
            null
        }
    }
    return null
}

/**
 * Reject corrupt/implausible observations before they reach storage.
 *
 * Bounds: parallel `fx` buy/sell must be within [Const.FX_MIN]..[Const.FX_MAX]
 * and buy may not exceed sell by more than 2%; `official_fx` values must fall
 * in [Const.OFFICIAL_MIN]..[Const.OFFICIAL_MAX] (world cross-rates use the
 * smaller [Const.WORLD_CROSS_MIN]); gold karats are limited to
 * [Const.GOLD_KARATS] with prices in [Const.GOLD_MIN]..[Const.GOLD_MAX].
 */
fun validateObs(obs: Obs) {
    when (obs.assetType) {
        "fx" -> {
            val b = obs.buy ?: throw ParseException("${obs.code}: missing buy/sell")
            val s = obs.sell ?: throw ParseException("${obs.code}: missing buy/sell")
            if (b !in Const.FX_MIN..Const.FX_MAX || s !in Const.FX_MIN..Const.FX_MAX) {
                throw ParseException("${obs.code}: implausible rate buy=$b sell=$s")
            }
            if (b > s * 1.02) throw ParseException("${obs.code}: inverted buy/sell $b > $s")
        }
        "official_fx" -> {
            val value = obs.official ?: obs.mid
            val min = if (obs.source == "world_cross") Const.WORLD_CROSS_MIN else Const.OFFICIAL_MIN
            if (value == null || value !in min..Const.OFFICIAL_MAX) {
                throw ParseException("${obs.code}: implausible official $value")
            }
        }
        "gold" -> {
            val k = obs.karat
            if (k == null || k !in Const.GOLD_KARATS) throw ParseException("invalid karat ${obs.karat}")
            val value = obs.buy ?: obs.mid
            if (value == null || value !in Const.GOLD_MIN..Const.GOLD_MAX) {
                throw ParseException("gold ${obs.karat}K: implausible price $value")
            }
        }
        else -> throw ParseException("unknown asset_type ${obs.assetType}")
    }
}

/**
 * Validate each gold karat price plus the expected karat ratios: 18K/24K in
 * 0.68..0.82 and 21K/24K in 0.81..0.94 (wider than 18/24=0.75 and 21/24=0.875
 * to tolerate rounding and market premiums).
 */
fun validateGoldTriplet(prices: Map<Int, Double>) {
    for ((k, v) in prices) {
        validateObs(Obs("gold", "XAU_GRAM", k, "validation", "2020-01-01", v, v, null, ""))
    }
    val p24 = prices[24]
    if (p24 != null) {
        prices[18]?.let { p18 ->
            val ratio = p18 / p24
            if (ratio < 0.68 || ratio > 0.82) {
                throw ParseException("gold 18K/24K ratio out of range: $p18/$p24")
            }
        }
        prices[21]?.let { p21 ->
            val ratio = p21 / p24
            if (ratio < 0.81 || ratio > 0.94) {
                throw ParseException("gold 21K/24K ratio out of range: $p21/$p24")
            }
        }
    }
}
