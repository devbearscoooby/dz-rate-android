package org.dzrate.app.core

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.zip.GZIPInputStream

data class ExdzQuote(val buy: Double, val sell: Double)
data class ExdzHub(val quotes: Map<String, ExdzQuote>, val updatedAt: String?, val rawHash: String)
data class ExdzHistory(val date: String, val source: String, val buy: Double, val sell: Double)
data class ExdzPage(
    val code: String,
    var buy: Double?,
    var sell: Double?,
    var official: Double?,
    var updatedAt: String?,
    val history: MutableList<ExdzHistory>,
    val rawHash: String
)
data class GoldRow(val date: String, val prices: Map<Int, Double>)
data class ExdzGold(val latest: GoldRow?, val history: MutableList<GoldRow>, val rawHash: String)
data class WorldRates(val date: String, val unitsPerUsd: Map<String, Double>, val rawHash: String)

/** Remote sources and HTML/JS parsers (stdlib only, no third-party network libs). */
object Sources {
    private const val TIMEOUT_MS = 20_000

    // Compile once: parsing fetched pages runs across 12 parallel sync tasks.
    private val HUB_ROW_RE = Regex("<tr\\b[^>]*class=\"[^\"]*rate-row[^\"]*\"[^>]*>")
    private val HUB_CODE_RE = Regex("data-currency-code=\"([A-Z]{3})\"")
    private val HUB_BUY_RE = Regex("data-buy-rate=\"([\\d.]+)\"")
    private val HUB_SELL_RE = Regex("data-sell-rate=\"([\\d.]+)\"")
    private val HUB_UPDATED_RE = Regex(
        "table-freshness.{0,800}?<time[^>]*datetime=\"([^\"]+)\"",
        RegexOption.DOT_MATCHES_ALL
    )
    private val HERO_RE = Regex(
        "Informel</span>\\s*<strong>Achat\\s+([\\d.,]+)\\s*[·.]\\s*Vente\\s+([\\d.,]+)\\s*DZD</strong>"
    )
    private val FALLBACK_RES = Const.PARALLEL_TRACKED.associateWith { code ->
        Regex(
            "data-currency-code=\"$code\"[^>]*data-buy-rate=\"([\\d.]+)\"[^>]*data-sell-rate=\"([\\d.]+)\""
        )
    }
    private val OFFICIAL_RE = Regex("Taux Officiel</span>\\s*<strong>([\\d.,]+)\\s*DZD</strong>")
    private val UPDATED_AT_RE = Regex(
        "Dernière mise à jour</span>\\s*<strong><time[^>]*datetime=\"([^\"]+)\""
    )
    private val EXDZ_HISTORY_RE = Regex(
        "\\{id:\"[^\"]+\",assetId:\"[^\"]+\",date:new Date\\((\\d+)\\),source:\"([^\"]+)\"," +
            "buyRate:([\\d.]+),sellRate:([\\d.]+),scrapedAt:new Date\\((\\d+)\\),currency:\"([A-Z]{3})\"\\}"
    )
    private val GOLD_LATEST_RE = Regex(
        "latest:\\{id:\"gold_[^\"]*\",date:\"(\\d{4}-\\d{2}-\\d{2})\"," +
            "price18k:(\\d+),price21k:(\\d+),price24k:(\\d+)"
    )
    private val GOLD_HISTORY_RE = Regex(
        "\\{date:\"(\\d{4}-\\d{2}-\\d{2})\",price18k:(\\d+),price21k:(\\d+),price24k:(\\d+)\\}"
    )
    private val GOLD_TABLE_RE = Regex(
        "<tr><th scope=\"row\" class=\"mono\">1 g</th>\\s*<td class=\"num\">([\\d\\u202f\\u00a0 ]+)</td>" +
            "<td class=\"num\">([\\d\\u202f\\u00a0 ]+)</td>" +
            "<td class=\"num\">([\\d\\u202f\\u00a0 ]+)</td>"
    )

    private class HttpStatusException(message: String) : RuntimeException(message)

    fun fetchUrl(
        url: String,
        timeoutMs: Int = TIMEOUT_MS,
        retries: Int = 2,
        sleepFn: (Long) -> Unit = { Thread.sleep(it) }
    ): String {
        var last: Exception? = null
        for (attempt in 0..retries) {
            var conn: HttpURLConnection? = null
            try {
                conn = URL(url).openConnection() as HttpURLConnection
                conn.connectTimeout = timeoutMs
                conn.readTimeout = timeoutMs
                conn.instanceFollowRedirects = true
                conn.setRequestProperty("User-Agent", Const.UA)
                conn.setRequestProperty("Accept", "text/html,application/javascript;q=0.9,*/*;q=0.5")
                conn.setRequestProperty("Accept-Language", "fr,en;q=0.8")
                conn.setRequestProperty("Accept-Encoding", "gzip")
                val status = conn.responseCode
                if (status !in 200..299) throw HttpStatusException("HTTP $status")
                val encoding = conn.contentEncoding ?: ""
                val rawStream = conn.inputStream
                val stream = if (encoding.contains("gzip", ignoreCase = true)) GZIPInputStream(rawStream) else rawStream
                val bytes = stream.use { input ->
                    val out = ByteArrayOutputStream()
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                    }
                    out.toByteArray()
                }
                if (bytes.isEmpty()) throw ParseException("$url: empty response")
                return String(bytes, Charsets.UTF_8)
            } catch (e: Exception) {
                last = e
                if (attempt < retries) {
                    try {
                        sleepFn(800L * (1L shl attempt))
                    } catch (_: InterruptedException) {
                        Thread.currentThread().interrupt()
                        break
                    }
                }
            } finally {
                conn?.disconnect()
            }
        }
        throw ParseException("$url: ${last?.javaClass?.simpleName}: ${last?.message}")
    }

    /** POST a JSON body and return the response text (used by the public Binance P2P API). */
    fun fetchPostUrl(
        url: String,
        body: String,
        timeoutMs: Int = TIMEOUT_MS,
        retries: Int = 2,
        sleepFn: (Long) -> Unit = { Thread.sleep(it) }
    ): String {
        var last: Exception? = null
        for (attempt in 0..retries) {
            var conn: HttpURLConnection? = null
            try {
                conn = URL(url).openConnection() as HttpURLConnection
                conn.requestMethod = "POST"
                conn.doOutput = true
                conn.connectTimeout = timeoutMs
                conn.readTimeout = timeoutMs
                conn.instanceFollowRedirects = true
                conn.setRequestProperty("User-Agent", Const.UA)
                conn.setRequestProperty("Content-Type", "application/json")
                conn.setRequestProperty("Accept", "application/json")
                conn.setRequestProperty("Accept-Encoding", "gzip")
                conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                val status = conn.responseCode
                if (status !in 200..299) throw HttpStatusException("HTTP $status")
                val encoding = conn.contentEncoding ?: ""
                val rawStream = conn.inputStream
                val stream = if (encoding.contains("gzip", ignoreCase = true)) GZIPInputStream(rawStream) else rawStream
                val bytes = stream.use { input ->
                    val out = ByteArrayOutputStream()
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                    }
                    out.toByteArray()
                }
                if (bytes.isEmpty()) throw ParseException("$url: empty response")
                return String(bytes, Charsets.UTF_8)
            } catch (e: Exception) {
                last = e
                if (attempt < retries) {
                    try {
                        sleepFn(800L * (1L shl attempt))
                    } catch (_: InterruptedException) {
                        Thread.currentThread().interrupt()
                        break
                    }
                }
            } finally {
                conn?.disconnect()
            }
        }
        throw ParseException("$url: ${last?.javaClass?.simpleName}: ${last?.message}")
    }

    fun parseNum(text: String?): Double? {
        if (text == null) return null
        val cleaned = text.replace("\u202f", "").replace("\u00a0", "")
            .replace(" ", "").replace(",", ".").trim()
        if (cleaned.isEmpty() || cleaned in setOf("-", "—", "–", "null", "None")) return null
        return cleaned.toDoubleOrNull()
    }

    private fun balancedSlice(text: String, start: Int, openCh: Char, closeCh: Char): String {
        var depth = 0
        var inStr = false
        var esc = false
        for (i in start until text.length) {
            val c = text[i]
            if (inStr) {
                if (esc) esc = false
                else if (c == '\\') esc = true
                else if (c == '"') inStr = false
            } else {
                if (c == '"') inStr = true
                else if (c == openCh) depth++
                else if (c == closeCh) {
                    depth--
                    if (depth == 0) return text.substring(start, i + 1)
                }
            }
        }
        throw ParseException("unbalanced embedded data block")
    }

    // ------------------------------------------------------------ EXDZ
    fun parseExdzHub(html: String): ExdzHub {
        val quotes = LinkedHashMap<String, ExdzQuote>()
        for (m in HUB_ROW_RE.findAll(html)) {
            val tag = m.value
            val code = HUB_CODE_RE.find(tag)?.groupValues?.get(1)
            val buy = HUB_BUY_RE.find(tag)?.groupValues?.get(1)?.toDoubleOrNull()
            val sell = HUB_SELL_RE.find(tag)?.groupValues?.get(1)?.toDoubleOrNull()
            if (code != null && buy != null && sell != null) {
                quotes[code] = ExdzQuote(buy, sell)
            }
        }
        if (quotes.isEmpty()) throw ParseException("EXDZ hub: no rate rows found")
        val updated = HUB_UPDATED_RE.find(html)?.groupValues?.get(1)?.let { normalizeExdzTime(it) }
        return ExdzHub(quotes, updated, sha256Prefix(html))
    }

    fun parseExdzCurrency(html: String, codeIn: String): ExdzPage {
        val code = codeIn.uppercase(Locale.US)
        val out = ExdzPage(code, null, null, null, null, ArrayList(), sha256Prefix(html))

        val hero = HERO_RE.find(html)
        if (hero != null) {
            out.buy = parseNum(hero.groupValues[1])
            out.sell = parseNum(hero.groupValues[2])
        }
        if (out.buy == null || out.sell == null) {
            val fallback = FALLBACK_RES[code]?.find(html)
            if (fallback != null) {
                out.buy = fallback.groupValues[1].toDoubleOrNull()
                out.sell = fallback.groupValues[2].toDoubleOrNull()
            }
        }
        OFFICIAL_RE.find(html)?.let {
            out.official = parseNum(it.groupValues[1])
        }
        UPDATED_AT_RE.find(html)?.let {
            out.updatedAt = normalizeExdzTime(it.groupValues[1])
        }

        val idx = html.indexOf("historicalRates:[")
        if (idx >= 0) {
            val start = html.indexOf('[', idx)
            val blob = try {
                if (start < 0) "" else balancedSlice(html, start, '[', ']')
            } catch (_: ParseException) {
                ""
            }
            for (rm in EXDZ_HISTORY_RE.findAll(blob)) {
                val g = rm.groupValues
                if (g[6] != code) continue
                out.history.add(
                    ExdzHistory(
                        msToDate(g[1]), g[2], g[3].toDouble(), g[4].toDouble()
                    )
                )
            }
        }
        return out
    }

    fun parseExdzGold(html: String): ExdzGold {
        var latest: GoldRow? = null
        val history = ArrayList<GoldRow>()
        val rawHash = sha256Prefix(html)
        GOLD_LATEST_RE.find(html)?.let { m ->
            val g = m.groupValues
            latest = GoldRow(
                g[1],
                mapOf(18 to g[2].toDouble(), 24 to g[4].toDouble(), 21 to g[3].toDouble())
            )
        }
        val idx = html.indexOf("history:[{date:")
        if (idx >= 0) {
            val start = html.indexOf('[', idx)
            val blob = try {
                if (start < 0) "" else balancedSlice(html, start, '[', ']')
            } catch (_: ParseException) {
                ""
            }
            for (rm in GOLD_HISTORY_RE.findAll(blob)) {
                val g = rm.groupValues
                history.add(
                    GoldRow(
                        g[1],
                        mapOf(18 to g[2].toDouble(), 24 to g[4].toDouble(), 21 to g[3].toDouble())
                    )
                )
            }
        }
        if (latest == null && history.isNotEmpty()) latest = history[0]
        if (latest == null) {
            val tm = GOLD_TABLE_RE.find(html)
            if (tm != null) {
                val p24 = parseNum(tm.groupValues[1])
                val p21 = parseNum(tm.groupValues[2])
                val p18 = parseNum(tm.groupValues[3])
                if (p24 != null && p21 != null && p18 != null) {
                    latest = GoldRow(
                        newDateFormat("yyyy-MM-dd", Const.ALGIERS).format(java.util.Date()),
                        mapOf(24 to p24, 21 to p21, 18 to p18)
                    )
                }
            }
        }
        if (latest == null) throw ParseException("EXDZ gold: no price data found")
        return ExdzGold(latest, history, rawHash)
    }

    private fun canonical(value: Any?): Any? = when (value) {
        is Map<*, *> -> {
            val sorted = java.util.TreeMap<String, Any?>()
            for ((k, v) in value) sorted[k.toString()] = canonical(v)
            sorted
        }
        is List<*> -> value.map { canonical(it) }
        else -> value
    }

    // ------------------------------------------------------- World cross-rates
    /** Parse the CC0 fawazahmed0 usd.min.json feed (units of each currency per USD). */
    fun parseWorldRates(text: String): WorldRates {
        val parsed = try {
            Json.parse(text)
        } catch (e: Exception) {
            throw ParseException("world_fx: invalid JSON: ${e.message}")
        }
        val map = parsed.asStringMap() ?: throw ParseException("world_fx: unexpected shape")
        val date = map["date"]?.toString() ?: ""
        if (date.length < 10 || parseDay(date) == null) {
            throw ParseException("world_fx: invalid date")
        }
        val usd = map["usd"].asStringMap() ?: throw ParseException("world_fx: missing usd map")
        val out = LinkedHashMap<String, Double>()
        for ((rawCode, rawValue) in usd) {
            val code = rawCode.uppercase(Locale.US)
            val value = rawValue.asNumber() ?: continue
            if (value.isFinite() && value > 0.0) out[code] = value
        }
        if (out.isEmpty()) throw ParseException("world_fx: no rates")
        return WorldRates(date, out, sha256Prefix(text))
    }

    /**
     * Derive official-equivalent DZD cross-rates for world currencies not
     * published by the Bank of Algeria:
     *   DZD per 1 unit = BoA official USD/DZD / (units of currency per USD)
     * Source is kept distinct as `world_cross` so it can never overwrite or
     * mix with direct BoA official rows.
     */
    fun worldCrossObservations(
        rates: WorldRates,
        officialUsdDzd: Double,
        url: String = Const.WORLD_RATES_URL
    ): List<Obs> {
        if (!officialUsdDzd.isFinite() || officialUsdDzd <= 0.0) {
            throw ParseException("world_fx: invalid official USD anchor")
        }
        val rh = sha256Prefix("${rates.rawHash}|$officialUsdDzd")
        val out = ArrayList<Obs>()
        for (code in Const.WORLD_CROSS) {
            val perUsd = rates.unitsPerUsd[code] ?: continue
            val value = officialUsdDzd / perUsd
            if (!value.isFinite() || value <= 0.0) continue
            out.add(
                Obs(
                    "official_fx", code, null, "world_cross", rates.date,
                    value, value, value, url, rawHash = rh
                )
            )
        }
        if (out.isEmpty()) throw ParseException("world_fx: no matching world currencies")
        return out
    }

    // ------------------------------------------------------------ Binance P2P
    /** Median advertised price from one Binance P2P search response (robust to outliers). */
    fun parseBinanceP2pSide(text: String): Double? {
        val parsed = try {
            Json.parse(text)
        } catch (e: Exception) {
            throw ParseException("binance_p2p: invalid JSON: ${e.message}")
        }
        val map = parsed.asStringMap() ?: throw ParseException("binance_p2p: unexpected shape")
        val data = map["data"] as? List<*> ?: return null
        val prices = ArrayList<Double>()
        for (raw in data) {
            val ad = raw.asStringMap() ?: continue
            val adv = ad["adv"].asStringMap() ?: continue
            val price = adv["price"].asNumber() ?: continue
            if (price.isFinite() && price > 0.0) prices.add(price)
        }
        if (prices.isEmpty()) return null
        prices.sort()
        val n = prices.size
        return if (n % 2 == 1) prices[n / 2] else (prices[n / 2 - 1] + prices[n / 2]) / 2.0
    }

    fun binanceP2pObservations(
        buyText: String,
        sellText: String,
        url: String = Const.BINANCE_P2P_SEARCH,
        stamp: String = nowAlgiersIso()
    ): List<Obs> {
        val buy = parseBinanceP2pSide(buyText)
            ?: throw ParseException("binance_p2p: no buy ads")
        val sell = parseBinanceP2pSide(sellText)
            ?: throw ParseException("binance_p2p: no sell ads")
        val rh = sha256Prefix(buyText + "\n" + sellText)
        return listOf(
            Obs("fx", "USDT", null, "binance_p2p", stamp, buy, sell, null, url, rawHash = rh)
        )
    }

    // ------------------------------------------------------------ EXDZ -> Obs
    fun exdzHubObservations(hub: ExdzHub, url: String = Const.EXDZ_HUB): List<Obs> {
        val out = ArrayList<Obs>()
        val stamp = hub.updatedAt ?: ""
        for (code in Const.PARALLEL_TRACKED) {
            val q = hub.quotes[code] ?: continue
            out.add(
                Obs("fx", code, null, "exchangedz", stamp, q.buy, q.sell, null, url, rawHash = hub.rawHash)
            )
        }
        return out
    }

    fun exdzCurrencyObservations(page: ExdzPage, url: String): List<Obs> {
        val out = ArrayList<Obs>()
        val stamp = page.updatedAt ?: newDateFormat("yyyy-MM-dd", Const.ALGIERS).format(java.util.Date())
        val rh = page.rawHash
        if (page.buy != null && page.sell != null) {
            out.add(Obs("fx", page.code, null, "exchangedz", stamp, page.buy, page.sell, null, url, rawHash = rh))
        }
        if (page.official != null) {
            val v = page.official
            out.add(Obs("official_fx", page.code, null, "exchangedz", stamp, v, v, v, url, rawHash = rh))
        }
        for (h in page.history) {
            if (h.source == "official") {
                val mid = (h.buy + h.sell) / 2.0
                out.add(
                    Obs("official_fx", page.code, null, "exchangedz", h.date, h.buy, h.sell, mid, url, true, rh)
                )
            } else {
                out.add(
                    Obs("fx", page.code, null, "exchangedz", h.date, h.buy, h.sell, null, url, true, rh)
                )
            }
        }
        return out
    }

    fun exdzGoldObservations(page: ExdzGold, url: String = Const.EXDZ_GOLD): List<Obs> {
        val out = ArrayList<Obs>()
        val rh = page.rawHash
        page.latest?.let { latest ->
            val prices = LinkedHashMap<Int, Double>()
            for (k in Const.GOLD_KARATS) latest.prices[k]?.let { prices[k] = it }
            validateGoldTriplet(prices)
            for (k in Const.GOLD_KARATS) {
                prices[k]?.let { v ->
                    out.add(Obs("gold", "XAU_GRAM", k, "exchangedz", latest.date, v, v, null, url, rawHash = rh))
                }
            }
        }
        for (row in page.history) {
            val prices = LinkedHashMap<Int, Double>()
            for (k in Const.GOLD_KARATS) row.prices[k]?.let { prices[k] = it }
            validateGoldTriplet(prices)
            for (k in Const.GOLD_KARATS) {
                prices[k]?.let { v ->
                    if (row.date != page.latest?.date) {
                        out.add(Obs("gold", "XAU_GRAM", k, "exchangedz", row.date, v, v, null, url, true, rh))
                    }
                }
            }
        }
        return out
    }

    // -------------------------------------------------------------- eurodz
    fun parseEurodzData(text: String): Map<String, Any?> {
        val parsed = try {
            Json.parse(text)
        } catch (e: Exception) {
            throw ParseException("eurodz: invalid JSON: ${e.message}")
        }
        val map = parsed.asStringMap() ?: throw ParseException("eurodz: unexpected shape")
        if (map["histo"] !is List<*>) throw ParseException("eurodz: unexpected shape (missing histo list)")
        return map
    }

    fun eurodzObservations(data: Map<String, Any?>, url: String = Const.EURODZ_DATA): List<Obs> {
        val out = ArrayList<Obs>()
        val rh = sha256Prefix(Json.stringify(canonical(data)))
        val histo = (data["histo"] as? List<*>) ?: return out
        for (rawRow in histo) {
            val row = rawRow.asStringMap() ?: continue
            val day = (row["date"] as? String)?.takeIf { it.length >= 10 }?.substring(0, 10) ?: continue
            for (code in Const.EURODZ_HISTORY_CODES) {
                val buy: Double?
                val sell: Double?
                if (code == "EUR") {
                    buy = row["buyRate"].asNumber()
                    sell = row["sellRate"].asNumber()
                } else {
                    val prefix = code.lowercase(Locale.US)
                    buy = row[prefix + "BuyRate"].asNumber()
                    sell = row[prefix + "SellRate"].asNumber()
                }
                if (buy != null && sell != null) {
                    out.add(
                        Obs("fx", code, null, "eurodz", day, buy, sell, null, url, true, rh)
                    )
                }
            }
            val ob = row["officialBuyRate"].asNumber()
            val os = row["officialSellRate"].asNumber()
            if (ob != null && os != null && ob > 0 && os > 0) {
                val mid = (ob + os) / 2.0
                out.add(
                    Obs("official_fx", "EUR", null, "eurodz", day, ob, os, mid, url, true, rh)
                )
            }
        }
        return out
    }

    // ---------------------------------------------------- coursdevise
    fun parseCoursdeviseJs(text: String): Map<String, Any?> {
        val idx = text.indexOf("window.CD_DATA")
        if (idx < 0) throw ParseException("coursdevise: CD_DATA not found")
        val brace = text.indexOf('{', idx)
        if (brace < 0) throw ParseException("coursdevise: no JSON object")
        val data = try {
            Json.parse(text.substring(brace))
        } catch (e: Exception) {
            throw ParseException("coursdevise: invalid JSON: ${e.message}")
        }
        val map = data.asStringMap() ?: throw ParseException("coursdevise: unexpected shape")
        if (!map.containsKey("devises")) throw ParseException("coursdevise: unexpected shape")
        return map
    }

    fun coursdeviseObservations(data: Map<String, Any?>, url: String = Const.COURSDEVISE_RATES): List<Obs> {
        val out = ArrayList<Obs>()
        val releve = (data["releve"] as? String) ?: ""
        val rh = sha256Prefix(Json.stringify(canonical(data)))
        val devises = (data["devises"] as? List<*>) ?: emptyList<Any?>()
        for (rawRow in devises) {
            val row = rawRow.asStringMap() ?: continue
            val code = (row["code"] as? String)?.uppercase(Locale.US) ?: continue
            if (code !in Const.TRACKED) continue
            val achat = row["achat"].asNumber() ?: continue
            val vente = row["vente"].asNumber() ?: continue
            out.add(Obs("fx", code, null, "coursdevise", releve, achat, vente, null, url, rawHash = rh))
            val off = row["officiel"].asNumber()
            if (off != null) {
                out.add(Obs("official_fx", code, null, "coursdevise", releve, off, off, off, url, rawHash = rh))
            }
        }
        val gold = data["or"].asStringMap()
        if (gold != null) {
            val greleve = (gold["releve"] as? String) ?: ""
            val prix = gold["prix"].asStringMap()
            if (prix != null && prix.isNotEmpty()) {
                val prices = LinkedHashMap<Int, Double>()
                for ((k, v) in prix) {
                    val kk = k.toIntOrNull()
                    val vv = v.asNumber()
                    if (kk != null && kk in Const.GOLD_KARATS && vv != null) prices[kk] = vv
                }
                if (prices.isNotEmpty()) {
                    validateGoldTriplet(prices)
                    for (k in Const.GOLD_KARATS) {
                        prices[k]?.let { v ->
                            out.add(Obs("gold", "XAU_GRAM", k, "coursdevise", greleve, v, v, null, url, rawHash = rh))
                        }
                    }
                }
            }
            val hist = (gold["historique"] as? List<*>) ?: emptyList<Any?>()
            for (rawRow in hist) {
                val row = rawRow.asStringMap() ?: continue
                val date = row["date"] as? String ?: continue
                val prices = LinkedHashMap<Int, Double>()
                for ((k, v) in row) {
                    val kk = k.toIntOrNull()
                    val vv = v.asNumber()
                    if (kk != null && kk in Const.GOLD_KARATS && vv != null) prices[kk] = vv
                }
                if (prices.isEmpty()) continue
                try {
                    validateGoldTriplet(prices)
                } catch (_: ParseException) {
                    continue
                }
                for (k in Const.GOLD_KARATS) {
                    prices[k]?.let { v ->
                        out.add(Obs("gold", "XAU_GRAM", k, "coursdevise", date, v, v, null, url, true, rh))
                    }
                }
            }
        }
        return out
    }
}
