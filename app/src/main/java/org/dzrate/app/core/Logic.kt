package org.dzrate.app.core

import org.dzrate.app.data.DbStats
import org.dzrate.app.data.FxSnap
import org.dzrate.app.data.GoldSnap
import org.dzrate.app.data.SourceHealth
import org.dzrate.app.data.Store
import org.dzrate.app.data.UpdateLock
import java.io.File
import java.io.InputStream
import java.net.URI
import java.util.Locale
import java.util.concurrent.Callable
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.Semaphore

data class FxItem(
    val code: String,
    val name: String,
    val buy: Double?,
    val sell: Double?,
    val mid: Double?,
    val day: String,
    val source: String,
    val observedAt: String,
    val official: Double?,
    val officialDay: String?,
    val gapPct: Double?,
    val changePct: Double?,
    val officialSource: String? = null
)

data class GoldItem(
    val karat: Int,
    val price: Double?,
    val day: String,
    val source: String,
    val observedAt: String,
    val changePct: Double?
)

data class CryptoItem(
    val code: String,
    val name: String,
    val unit: String,
    val buy: Double?,
    val sell: Double?,
    val mid: Double?,
    val day: String,
    val source: String,
    val observedAt: String,
    val changePct: Double?,
    val note: String = ""
)

data class Freshness(val lastDay: String?, val lastFetch: String?)

data class Dashboard(
    val empty: Boolean,
    val today: String,
    val generatedAt: String,
    val fx: List<FxItem>,
    val gold: List<GoldItem>,
    val freshness: Map<String, Freshness>,
    val stats: DbStats,
    val alerts: List<String>,
    val crypto: List<CryptoItem> = emptyList(),
    /** Per-source failure streaks from fetch_log; degraded sources never block healthy ones. */
    val sourceHealth: Map<String, SourceHealth> = emptyMap()
)

data class SeriesPoint(
    val day: String,
    val karat: Int? = null,
    val price: Double? = null,
    val buy: Double? = null,
    val sell: Double? = null,
    val mid: Double? = null,
    val official: Double? = null,
    val gapPct: Double? = null,
    val source: String = ""
)

data class QuoteSummary(val buy: Double?, val sell: Double?, val observedAt: String)
data class GoldSummary(val price: Double?, val observedAt: String)

data class SyncSummary(
    val ok: Boolean = false,
    val inserted: Int = 0,
    val skipped: Int = 0,
    val fetchDate: String = "",
    val fx: Map<String, QuoteSummary> = emptyMap(),
    val gold: Map<Int, GoldSummary> = emptyMap(),
    val errors: List<String> = emptyList(),
    val pages: Int = 0,
    val error: String? = null,
    val busy: Boolean = false
)

/**
 * Bounds concurrent requests per host (domain) while allowing different hosts
 * to proceed in parallel across the shared sync worker pool.
 */
class HostLimiter(private val maxPerHost: Int = 3) {
    private val permits = ConcurrentHashMap<String, Semaphore>()

    fun hostOf(url: String): String = try {
        URI(url).host?.lowercase(Locale.US) ?: url
    } catch (_: Exception) {
        url
    }

    fun <T> withPermit(url: String, block: () -> T): T {
        val semaphore = permits.computeIfAbsent(hostOf(url)) {
            Semaphore(maxPerHost.coerceAtLeast(1), true)
        }
        try {
            semaphore.acquire()
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            throw e
        }
        try {
            return block()
        } finally {
            semaphore.release()
        }
    }
}

/** Shared data layer: sync, dashboard/series, alerts and seed bootstrap. */
object Logic {
    val DEFAULT_ALERTS: Map<String, Any?> = linkedMapOf(
        "threshold_pct" to 1.5,
        "above" to linkedMapOf("EUR" to 300L, "USD" to 280L, "gold_18" to 25000L),
        "below" to linkedMapOf("EUR" to 250L, "USD" to 230L, "gold_18" to 18000L)
    )

    private fun defaultAlertsCopy(): LinkedHashMap<String, Any?> {
        val out = LinkedHashMap<String, Any?>()
        out["threshold_pct"] = 1.5
        out["above"] = linkedMapOf("EUR" to 300L, "USD" to 280L, "gold_18" to 25000L)
        out["below"] = linkedMapOf("EUR" to 250L, "USD" to 230L, "gold_18" to 18000L)
        return out
    }

    // -------------------------------------------------------------- fetching
    private data class FetchRequest(
        val key: String,
        val url: String,
        val method: String = "GET",
        val body: String? = null
    )

    private fun binanceBody(tradeType: String): String =
        "{\"fiat\":\"DZD\",\"page\":1,\"rows\":20,\"tradeType\":\"$tradeType\"," +
            "\"asset\":\"USDT\",\"countries\":[],\"proMerchantAds\":false," +
            "\"shieldMerchantAds\":false,\"publisherType\":null,\"payTypes\":[]}"

    private fun sourceRequests(): List<FetchRequest> {
        val reqs = ArrayList<FetchRequest>()
        reqs.add(FetchRequest("exdz_hub", Const.EXDZ_HUB))
        for (code in Const.PARALLEL_TRACKED) {
            reqs.add(FetchRequest("exdz_${code.lowercase(Locale.US)}", "${Const.EXDZ_BASE}/taux/${code.lowercase(Locale.US)}-vers-dzd"))
        }
        reqs.add(FetchRequest("exdz_gold", Const.EXDZ_GOLD))
        reqs.add(FetchRequest("coursdevise", Const.COURSDEVISE_RATES))
        reqs.add(FetchRequest("eurodz", Const.EURODZ_DATA))
        reqs.add(FetchRequest("world_fx", Const.WORLD_RATES_URL))
        reqs.add(FetchRequest("binance_p2p_buy", Const.BINANCE_P2P_SEARCH, "POST", binanceBody("BUY")))
        reqs.add(FetchRequest("binance_p2p_sell", Const.BINANCE_P2P_SEARCH, "POST", binanceBody("SELL")))
        return reqs
    }

    fun sourceUrls(): List<Pair<String, String>> = sourceRequests().map { it.key to it.url }

    private const val MAX_PER_HOST = 3
    private val NO_QUOTE_RE = Regex("^[A-Z]{3}: no current quote parsed")

    private data class FetchOutcome(val key: String, val page: String?, val error: String?)

    fun fetchPages(
        fetchFn: (String) -> String = { Sources.fetchUrl(it) },
        delayMs: Long = 0,
        sleepFn: (Long) -> Unit = { Thread.sleep(it) },
        postFn: (String, String) -> String = { url, body -> Sources.fetchPostUrl(url, body) }
    ): Pair<Map<String, String>, List<String>> {
        val reqs = sourceRequests()
        val pages = LinkedHashMap<String, String>()
        val errors = ArrayList<String>()
        fun run(req: FetchRequest): String =
            if (req.method == "POST") postFn(req.url, req.body ?: "") else fetchFn(req.url)
        // Callers that explicitly ask for a throttle keep the polite sequential path.
        if (delayMs > 0) {
            reqs.forEachIndexed { i, req ->
                try {
                    val text = run(req)
                    if (text.isNotEmpty()) pages[req.key] = text else errors.add("${req.key}: empty response")
                } catch (e: Exception) {
                    errors.add("${req.key}: ${e.message ?: e.javaClass.simpleName}")
                }
                if (i + 1 < reqs.size) {
                    try {
                        sleepFn(delayMs)
                    } catch (_: InterruptedException) {
                        Thread.currentThread().interrupt()
                    }
                }
            }
            return Pair(pages, errors)
        }
        // Default sync: fetch all independent pages concurrently (one connection
        // per source page), capped at 3 concurrent requests per host so a source
        // with many pages never starves the other domains in the 12-worker pool.
        val hostLimiter = HostLimiter(MAX_PER_HOST)
        val pool = Executors.newFixedThreadPool(minOf(12, reqs.size)) { r ->
            Thread(r, "dzrate-fetch").apply { isDaemon = true }
        }
        try {
            val futures = reqs.map { req ->
                pool.submit(Callable {
                    try {
                        val text = hostLimiter.withPermit(req.url) { run(req) }
                        if (text.isNotEmpty()) FetchOutcome(req.key, text, null)
                        else FetchOutcome(req.key, null, "${req.key}: empty response")
                    } catch (e: Exception) {
                        FetchOutcome(req.key, null, "${req.key}: ${e.message ?: e.javaClass.simpleName}")
                    }
                })
            }
            for ((i, future) in futures.withIndex()) {
                val outcome = try {
                    future.get()
                } catch (e: Exception) {
                    val key = reqs[i].key
                    FetchOutcome(key, null, "$key: ${e.message ?: e.javaClass.simpleName}")
                }
                if (outcome.page != null) {
                    pages[outcome.key] = outcome.page
                } else {
                    errors.add(outcome.error ?: "${outcome.key}: error")
                }
            }
        } finally {
            pool.shutdownNow()
        }
        return Pair(pages, errors)
    }

    private data class ParsedPages(
        val live: Pair<List<Obs>, List<String>>,
        val backfill: Pair<List<Obs>, List<String>>
    )

    /**
     * Parse every fetched page once and split into live + historical observations.
     * sync() uses both halves; public parseLive/parseBackfill keep the same contract.
     */
    private fun parsePagesSplit(
        pages: Map<String, String>,
        today: String,
        includeLive: Boolean,
        includeBackfill: Boolean
    ): ParsedPages {
        val liveObs = if (includeLive) ArrayList<Obs>() else null
        val histObs = if (includeBackfill) ArrayList<Obs>() else null
        val liveErrors = if (includeLive) ArrayList<String>() else null
        val histErrors = if (includeBackfill) ArrayList<String>() else null

        val hub = if (includeLive && pages.containsKey("exdz_hub")) {
            try {
                Sources.parseExdzHub(pages.getValue("exdz_hub"))
            } catch (e: ParseException) {
                liveErrors!!.add("exdz_hub parse: ${e.message}")
                null
            }
        } else null

        for (code in Const.PARALLEL_TRACKED) {
            val key = "exdz_${code.lowercase(Locale.US)}"
            val url = "${Const.EXDZ_BASE}/taux/${code.lowercase(Locale.US)}-vers-dzd"
            var page: ExdzPage? = null
            if (pages.containsKey(key)) {
                try {
                    page = Sources.parseExdzCurrency(pages.getValue(key), code)
                } catch (e: ParseException) {
                    if (includeLive) liveErrors!!.add("exdz_$code parse: ${e.message}")
                    if (includeBackfill) histErrors!!.add("exdz_$code history: ${e.message}")
                }
            }
            if (includeLive && page != null && page.buy != null && page.sell != null &&
                page.updatedAt.isNullOrEmpty() && hub != null
            ) {
                page.updatedAt = hub.updatedAt
            }
            val pageObs = if (page != null) Sources.exdzCurrencyObservations(page, url) else emptyList()
            if (includeLive) {
                if (page != null && page.buy != null && page.sell != null) {
                    liveObs!!.addAll(pageObs.filter { !it.backfilled })
                } else if (hub != null && hub.quotes.containsKey(code)) {
                    val q = hub.quotes.getValue(code)
                    val stamp = hub.updatedAt ?: nowAlgiersIso()
                    liveObs!!.add(
                        Obs("fx", code, null, "exchangedz", stamp, q.buy, q.sell, null, Const.EXDZ_HUB, rawHash = hub.rawHash)
                    )
                } else if (page != null) {
                    liveErrors!!.add("$code: no current quote parsed")
                }
            }
            if (includeBackfill && page != null) {
                histObs!!.addAll(pageObs.filter { it.backfilled })
            }
        }

        if (pages.containsKey("exdz_gold")) {
            val gold = try {
                Sources.parseExdzGold(pages.getValue("exdz_gold"))
            } catch (e: ParseException) {
                if (includeLive) liveErrors!!.add("exdz_gold parse: ${e.message}")
                if (includeBackfill) histErrors!!.add("exdz_gold history: ${e.message}")
                null
            }
            if (gold != null) {
                val goldObs = Sources.exdzGoldObservations(gold, Const.EXDZ_GOLD)
                if (includeLive) liveObs!!.addAll(goldObs.filter { !it.backfilled })
                if (includeBackfill) histObs!!.addAll(goldObs.filter { it.backfilled })
            }
        }

        if (pages.containsKey("coursdevise")) {
            val cd = try {
                Sources.parseCoursdeviseJs(pages.getValue("coursdevise"))
            } catch (e: ParseException) {
                if (includeLive) liveErrors!!.add("coursdevise parse: ${e.message}")
                if (includeBackfill) histErrors!!.add("coursdevise history: ${e.message}")
                null
            }
            if (cd != null) {
                val cdObs = Sources.coursdeviseObservations(cd, Const.COURSDEVISE_RATES)
                if (includeLive) {
                    liveObs!!.addAll(cdObs.filter { !it.backfilled })
                    val releve = (cd["releve"] as? String ?: "").take(10)
                    val age = daysBetween(releve, today)
                    if (age != null && age > 3) {
                        liveErrors!!.add("coursdevise data stale ($age days old: $releve)")
                    }
                }
                if (includeBackfill) histObs!!.addAll(cdObs.filter { it.backfilled })
            }
        }

        if (includeBackfill && pages.containsKey("eurodz")) {
            try {
                val ed = Sources.parseEurodzData(pages.getValue("eurodz"))
                histObs!!.addAll(Sources.eurodzObservations(ed, Const.EURODZ_DATA).filter { it.backfilled })
            } catch (e: ParseException) {
                histErrors!!.add("eurodz history: ${e.message}")
            }
        }

        if (includeLive) {
            val buyText = pages["binance_p2p_buy"]
            val sellText = pages["binance_p2p_sell"]
            if (buyText != null && sellText != null) {
                try {
                    liveObs!!.addAll(Sources.binanceP2pObservations(buyText, sellText))
                } catch (e: ParseException) {
                    liveErrors!!.add("binance_p2p parse: ${e.message}")
                }
            } else if (buyText != null || sellText != null) {
                liveErrors!!.add("binance_p2p: incomplete response (need BUY and SELL)")
            }
        }

        if (includeLive && pages.containsKey("world_fx")) {
            try {
                val wr = Sources.parseWorldRates(pages.getValue("world_fx"))
                // Anchor on the best live official USD/DZD quote (exchangedz,
                // then coursdevise) — never on the parallel rate.
                val anchor = liveObs!!
                    .filter {
                        it.assetType == "official_fx" && it.code == "USD" &&
                            (it.official ?: it.mid) != null
                    }
                    .minByOrNull { Const.sourceRank(it.source) }
                    ?.let { it.official ?: it.mid }
                if (anchor == null) {
                    liveErrors!!.add("world_cross: no official USD/DZD anchor in live pages")
                } else {
                    liveObs.addAll(Sources.worldCrossObservations(wr, anchor))
                }
            } catch (e: ParseException) {
                liveErrors!!.add("world_fx parse: ${e.message}")
            }
        }

        val liveValid = ArrayList<Obs>()
        if (includeLive && liveObs != null) {
            for (o in liveObs) {
                try {
                    validateObs(o)
                    liveValid.add(o)
                } catch (e: ParseException) {
                    liveErrors!!.add("validation skipped ${o.code}: ${e.message}")
                }
            }
        }
        val histValid = ArrayList<Obs>()
        if (includeBackfill && histObs != null) {
            for (o in histObs) {
                try {
                    validateObs(o)
                    histValid.add(o)
                } catch (e: ParseException) {
                    histErrors!!.add("validation skipped backfill ${o.code} ${o.karat}: ${e.message}")
                }
            }
        }
        return ParsedPages(
            Pair(liveValid, liveErrors ?: emptyList()),
            Pair(histValid, histErrors ?: emptyList())
        )
    }

    fun parseLive(pages: Map<String, String>, today: String = todayAlgiers()): Pair<List<Obs>, List<String>> {
        return parsePagesSplit(pages, today, includeLive = true, includeBackfill = false).live
    }

    fun parseBackfill(pages: Map<String, String>): Pair<List<Obs>, List<String>> {
        return parsePagesSplit(pages, todayAlgiers(), includeLive = false, includeBackfill = true).backfill
    }

    fun corePresent(obsList: List<Obs>): Boolean {
        var have = obsList.filter { it.assetType == "fx" && it.source == "exchangedz" }.map { it.code }.toSet()
        if (have.isEmpty()) have = obsList.filter { it.assetType == "fx" }.map { it.code }.toSet()
        return Const.CORE.all { it in have }
    }

    // -------------------------------------------------------------- storage
    fun bootstrapDb(seed: InputStream, dbPath: String): Boolean {
        if (File(dbPath).exists()) return false
        val target = File(dbPath)
        target.parentFile?.mkdirs()
        val tmp = File(dbPath + ".seedtmp")
        seed.use { input ->
            tmp.outputStream().use { output -> input.copyTo(output, 64 * 1024) }
        }
        if (!tmp.renameTo(target)) {
            tmp.copyTo(target, overwrite = true)
            tmp.delete()
        }
        return true
    }

    fun bootstrapDbFromFile(seedPath: String, dbPath: String): Boolean {
        val seedFile = File(seedPath)
        if (File(dbPath).exists() || !seedFile.exists()) return false
        return bootstrapDb(seedFile.inputStream(), dbPath)
    }

    fun isStale(dbPath: String, today: String? = null, maxAgeDays: Int = 1): Boolean {
        if (!File(dbPath).exists()) return true
        return try {
            val db = Store.open(dbPath, readonly = true)
            try {
                var last: String? = null
                var count = 0
                db.rawQuery("SELECT MAX(observed_at), COUNT(*) FROM observations", null).use { c ->
                    if (c.moveToFirst()) {
                        last = if (c.isNull(0) || c.getString(0).length < 10) null else c.getString(0).substring(0, 10)
                        count = c.getInt(1)
                    }
                }
                if (count == 0) return true
                val age = daysBetween(last, today ?: todayAlgiers()) ?: return true
                age >= maxAgeDays
            } finally {
                db.close()
            }
        } catch (_: Exception) {
            true
        }
    }

    /**
     * Health rows are recorded per real observation source so the UI can show
     * which source is failing without hiding healthy sources. Unknown errors
     * stay in the aggregate error list instead of being attributed randomly.
     */
    private fun classifySource(msg: String): String? {
        val m = msg.trim()
        return when {
            m.startsWith("exdz") || m.startsWith("exchangedz") -> "exchangedz"
            m.startsWith("coursdevise") -> "coursdevise"
            m.startsWith("eurodz") -> "eurodz"
            m.startsWith("world_fx") || m.startsWith("world_cross") -> "world_cross"
            m.startsWith("binance_p2p") -> "binance_p2p"
            NO_QUOTE_RE.containsMatchIn(m) -> "exchangedz"
            else -> null
        }
    }

    private data class SourceOutcome(val source: String, val ok: Boolean, val error: String)

    private fun outcomeFor(
        source: String,
        errors: List<String>,
        producedSources: Set<String>
    ): SourceOutcome {
        val own = errors.filter { classifySource(it) == source }
        val hasData = source in producedSources
        val ok = own.isEmpty() && hasData
        val err = when {
            ok -> ""
            own.isNotEmpty() -> own.joinToString("; ").take(500)
            else -> "no data produced"
        }
        return SourceOutcome(source, ok, err)
    }

    private fun recordSourceOutcomes(dbPath: String, started: String, outcomes: List<SourceOutcome>) {
        if (!File(dbPath).exists()) return
        try {
            val db = Store.open(dbPath)
            try {
                Store.initDb(db)
                val finished = nowAlgiersIso()
                for (o in outcomes) {
                    Store.recordFetch(
                        db, started, finished,
                        if (o.ok) "ok" else "error", o.source,
                        notes = "source_result", error = o.error
                    )
                }
            } finally {
                db.close()
            }
        } catch (_: Exception) {
        }
    }

    fun sync(
        dbPath: String,
        backupDir: String? = null,
        fetchFn: (String) -> String = { Sources.fetchUrl(it) },
        today: String? = null,
        delayMs: Long = 0,
        sleepFn: (Long) -> Unit = { Thread.sleep(it) },
        keepBackups: Int = 7
    ): SyncSummary {
        val started = nowAlgiersIso()
        val fetchDate = today ?: todayAlgiers()
        val (pages, fetchErrors) = fetchPages(fetchFn, delayMs, sleepFn)
        val parsed = parsePagesSplit(pages, fetchDate, includeLive = true, includeBackfill = true)
        val (live, liveErrors) = parsed.live
        val (hist, histErrors) = parsed.backfill
        val errors = fetchErrors + liveErrors + histErrors
        val base = SyncSummary(
            fetchDate = fetchDate, errors = errors, pages = pages.size
        )
        val producedSources = (live + hist).map { it.source }.toSet()
        val outcomes = listOf(
            "exchangedz", "coursdevise", "eurodz", "world_cross", "binance_p2p"
        ).map { outcomeFor(it, errors, producedSources) }
        if (!corePresent(live)) {
            var msg = "No complete core FX quote (EUR/USD/GBP/CAD)"
            if (errors.isNotEmpty()) msg += ": " + errors.take(4).joinToString("; ")
            recordSourceOutcomes(dbPath, started, outcomes)
            return base.copy(error = msg)
        }
        val fx = LinkedHashMap<String, QuoteSummary>()
        for (o in live) {
            if (o.assetType == "fx" && o.source == "exchangedz" && !fx.containsKey(o.code)) {
                fx[o.code] = QuoteSummary(o.buy, o.sell, o.observedAt)
            }
        }
        val gold = LinkedHashMap<Int, GoldSummary>()
        for (o in live) {
            if (o.assetType == "gold" && o.source == "exchangedz" && !o.backfilled && o.karat != null) {
                gold[o.karat] = GoldSummary(o.buy, o.observedAt)
            }
        }
        val withQuotes = base.copy(fx = fx, gold = gold)
        val lockPath = File(dbPath).parentFile?.absolutePath?.let { "$it/.update.lock" } ?: ".update.lock"
        try {
            UpdateLock(lockPath).use {
                File(dbPath).parentFile?.mkdirs()
                if (backupDir != null) Store.backupDb(dbPath, backupDir, keepBackups)
                val db = Store.open(dbPath)
                var inserted = 0
                var skipped = 0
                try {
                    Store.initDb(db)
                    val pair = Store.insertMany(db, live + hist, fetchDate, nowUtcIso())
                    inserted = pair.first
                    skipped = pair.second
                    val finished = nowAlgiersIso()
                    for (o in outcomes) {
                        val notes = if (o.source == "exchangedz") {
                            "inserted=$inserted skipped=$skipped"
                        } else {
                            "source_result"
                        }
                        Store.recordFetch(
                            db, started, finished,
                            if (o.ok) "ok" else "error", o.source,
                            notes = notes, error = o.error
                        )
                    }
                } finally {
                    db.close()
                }
                clearSeriesCache()
                return withQuotes.copy(ok = true, inserted = inserted, skipped = skipped)
            }
        } catch (_: BusyException) {
            return withQuotes.copy(busy = true, error = "Another sync is already running")
        } catch (e: Exception) {
            return withQuotes.copy(error = "${e.javaClass.simpleName}: ${e.message}")
        }
    }

    // ---------------------------------------------------------------- alerts
    fun loadAlerts(path: String?): Map<String, Any?> {
        if (path == null || !File(path).exists()) return emptyMap()
        return try {
            val text = File(path).readText(Charsets.UTF_8)
            Json.parse(text).asStringMap() ?: emptyMap()
        } catch (_: Exception) {
            emptyMap()
        }
    }

    fun loadAlertsText(path: String?): String {
        if (path != null && File(path).exists()) {
            try {
                return File(path).readText(Charsets.UTF_8)
            } catch (_: Exception) {
            }
        }
        return Json.stringify(DEFAULT_ALERTS, pretty = true)
    }

    fun validateAlertsText(text: String): Map<String, Any?> {
        val parsed = try {
            Json.parse(text)
        } catch (e: Exception) {
            throw IllegalArgumentException("Invalid JSON: ${e.message}")
        }
        val cfg = parsed.asStringMap()
            ?: throw IllegalArgumentException("Alerts config must be a JSON object")
        if (cfg.containsKey("threshold_pct")) {
            cfg["threshold_pct"].asNumber()
                ?: throw IllegalArgumentException("threshold_pct must be a number")
        }
        for (key in listOf("above", "below")) {
            if (cfg.containsKey(key)) {
                val mapping = cfg[key].asStringMap()
                    ?: throw IllegalArgumentException("'$key' must be an object like {\"EUR\": 300}")
                for ((k, v) in mapping) {
                    v.asNumber() ?: throw IllegalArgumentException("$key.$k must be a number")
                }
            }
        }
        return cfg
    }

    fun saveAlertsText(path: String, text: String): Map<String, Any?> {
        val cfg = validateAlertsText(text)
        val file = File(path)
        file.parentFile?.mkdirs()
        val tmp = File(path + ".tmp")
        tmp.writeText(Json.stringify(cfg, pretty = true) + "\n", Charsets.UTF_8)
        if (!tmp.renameTo(file)) {
            tmp.copyTo(file, overwrite = true)
            tmp.delete()
        }
        return cfg
    }

    fun saveThreshold(path: String, thresholdPct: Double): Map<String, Any?> {
        var cfg = loadAlerts(path)
        if (cfg.isEmpty()) cfg = defaultAlertsCopy()
        val mutable = LinkedHashMap<String, Any?>(cfg)
        if (mutable["above"].asStringMap() == null) mutable["above"] = LinkedHashMap<String, Any?>()
        if (mutable["below"].asStringMap() == null) mutable["below"] = LinkedHashMap<String, Any?>()
        mutable["threshold_pct"] = thresholdPct
        return saveAlertsText(path, Json.stringify(mutable, pretty = true))
    }

    fun levelKey(label: String): String? {
        val trimmed = label.trim()
        val upper = trimmed.uppercase(Locale.US)
        if (upper in Const.ALL_TRACKED || upper in Const.CRYPTO) return upper
        val digits = trimmed.filter { it.isDigit() }
        if (trimmed.lowercase(Locale.US).startsWith("gold")) {
            val k = digits.toIntOrNull() ?: return null
            return if (k in Const.GOLD_KARATS) "gold_$k" else null
        }
        return null
    }

    fun saveLevel(path: String, kind: String, key: String, value: Double): Map<String, Any?> {
        if (kind != "above" && kind != "below") throw IllegalArgumentException("Unknown level kind")
        if (!value.isFinite() || value <= 0.0) throw IllegalArgumentException("Enter a positive number")
        var cfg = loadAlerts(path)
        if (cfg.isEmpty()) cfg = defaultAlertsCopy()
        val mutable = LinkedHashMap<String, Any?>(cfg)
        val kindMap = LinkedHashMap<String, Any?>()
        mutable[kind].asStringMap()?.let { kindMap.putAll(it) }
        kindMap[key] = value
        mutable[kind] = kindMap
        return saveAlertsText(path, Json.stringify(mutable, pretty = true))
    }

    fun removeLevel(path: String, kind: String, key: String): Map<String, Any?> {
        if (kind != "above" && kind != "below") throw IllegalArgumentException("Unknown level kind")
        var cfg = loadAlerts(path)
        if (cfg.isEmpty()) cfg = defaultAlertsCopy()
        val mutable = LinkedHashMap<String, Any?>(cfg)
        val kindMap = LinkedHashMap<String, Any?>()
        mutable[kind].asStringMap()?.let { kindMap.putAll(it) }
        kindMap.remove(key)
        mutable[kind] = kindMap
        return saveAlertsText(path, Json.stringify(mutable, pretty = true))
    }

    /** Export the append-only observation table as RFC 4180 CSV. */
    fun buildCsv(dbPath: String): String {
        if (!File(dbPath).exists()) return ""
        val db = Store.open(dbPath, readonly = true)
        try {
            val rows = Store.dailyRows(db)
            if (rows.isEmpty()) return ""
            val out = ArrayList<CsvObservation>(rows.size)
            for (r in rows) {
                out.add(
                    CsvObservation(
                        day = r.day, observedAt = r.observedAt, assetType = r.assetType,
                        code = r.code, karat = r.karat, source = r.source,
                        buy = r.buy, sell = r.sell, mid = r.mid, official = r.official,
                        sourceUrl = r.sourceUrl, backfilled = r.backfilled
                    )
                )
            }
            return Csv.observationsCsv(out)
        } finally {
            db.close()
        }
    }

    fun notableMoves(
        db: android.database.sqlite.SQLiteDatabase,
        cfg: Map<String, Any?>?,
        today: String? = null,
        latestRows: List<org.dzrate.app.data.DbRow>? = null,
        preloadedSnap: org.dzrate.app.data.Snapshot? = null,
        prevFx: Map<String, Double?>? = null,
        prevGold: Map<Int, Double?>? = null
    ): List<String> {
        val config = cfg ?: emptyMap()
        val threshold = config["threshold_pct"].asNumber() ?: 1.5
        val above = config["above"].asStringMap() ?: emptyMap()
        val below = config["below"].asStringMap() ?: emptyMap()
        val msgs = ArrayList<String>()
        val rows = latestRows ?: Store.latestBySource(db, today)
        val snap = preloadedSnap ?: Store.snapshot(db, today, rows)
        val fxRow = HashMap<String, org.dzrate.app.data.DbRow>()
        val goldRow = HashMap<String, org.dzrate.app.data.DbRow>()
        for (r in rows) {
            if (r.assetType == "fx") fxRow["${r.code}|${r.source}"] = r
            else if (r.assetType == "gold" && r.karat != null) goldRow["${r.karat}|${r.source}"] = r
        }

        for ((code, info) in snap.fx) {
            val src = info.source
            val row = fxRow["$code|$src"]
            val isParallel = row != null && info.mid != null
            val cur = if (isParallel) info.mid else info.official
            if (cur != null) {
                val prev = if (isParallel) {
                    if (prevFx != null) prevFx[code]
                    else Store.previousDayValues(db, "fx", code, null, src, info.day)
                } else {
                    if (prevFx != null) prevFx[code]
                    else Store.previousDayValues(db, "official_fx", code, null, src, info.day)
                }
                if (prev != null && prev != 0.0) {
                    val pct = (cur - prev) / prev * 100.0
                    if (Math.abs(pct) >= threshold) {
                        val suffix = when {
                            isParallel -> " (parallel)"
                            src == "world_cross" -> " (derived official-equivalent)"
                            else -> " (official)"
                        }
                        msgs.add(Strings.t(
                            "%s: %s to %s DZD%s", code,
                            String.format(Locale.US, "%+.2f%%", pct),
                            String.format(Locale.US, "%.2f", cur),
                            suffix
                        ))
                    }
                }
            }
            if (above.containsKey(code) && cur != null) {
                val lvl = above[code].asNumber()
                if (lvl != null && cur >= lvl) {
                    val tag = if (info.officialSource == "world_cross") " (derived, not BoA)" else ""
                    msgs.add(Strings.t(
                        "%s crossed above %s DZD (now %s)", code,
                        Presenter.fmtG(above[code]),
                        String.format(Locale.US, "%.2f", cur)
                    ) + tag)
                }
            }
            if (below.containsKey(code) && cur != null) {
                val lvl = below[code].asNumber()
                if (lvl != null && cur <= lvl) {
                    val tag = if (info.officialSource == "world_cross") " (derived, not BoA)" else ""
                    msgs.add(Strings.t(
                        "%s crossed below %s DZD (now %s)", code,
                        Presenter.fmtG(below[code]),
                        String.format(Locale.US, "%.2f", cur)
                    ) + tag)
                }
            }
        }
        for ((karat, info) in snap.gold) {
            val src = info.source
            val row = goldRow["$karat|$src"]
            if (row != null) {
                val prev = if (prevGold != null) prevGold[karat] else Store.previousDayValues(db, "gold", "XAU_GRAM", karat, src, info.day)
                val cur = info.price
                if (prev != null && prev != 0.0 && cur != null) {
                    val pct = (cur - prev) / prev * 100.0
                    if (Math.abs(pct) >= threshold) {
                        msgs.add(Strings.t(
                            "gold %dK: %s to %s DZD/g", karat,
                            String.format(Locale.US, "%+.2f%%", pct),
                            String.format(Locale.US, "%.0f", cur)
                        ))
                    }
                }
            }
            val key = "gold_$karat"
            if (above.containsKey(key) && info.price != null) {
                val lvl = above[key].asNumber()
                if (lvl != null && info.price >= lvl) {
                    msgs.add(Strings.t(
                        "gold %dK crossed above %s DZD/g (now %s)", karat,
                        Presenter.fmtG(above[key]),
                        String.format(Locale.US, "%.0f", info.price)
                    ))
                }
            }
            if (below.containsKey(key) && info.price != null) {
                val lvl = below[key].asNumber()
                if (lvl != null && info.price <= lvl) {
                    msgs.add(Strings.t(
                        "gold %dK crossed below %s DZD/g (now %s)", karat,
                        Presenter.fmtG(below[key]),
                        String.format(Locale.US, "%.0f", info.price)
                    ))
                }
            }
        }
        return msgs
    }

    // --------------------------------------------------------------- reading
    private fun emptyDashboard(today: String): Dashboard = Dashboard(
        empty = true,
        today = today,
        generatedAt = nowAlgiersIso(),
        fx = emptyList(),
        gold = emptyList(),
        freshness = emptyMap(),
        stats = DbStats(0, null, null, emptyMap(), emptyMap(), null),
        alerts = emptyList(),
        crypto = emptyList()
    )

    fun loadDashboard(dbPath: String, today: String? = null, alertsCfg: Map<String, Any?>? = null): Dashboard {
        val day = today ?: todayAlgiers()
        if (!File(dbPath).exists()) return emptyDashboard(day)
        return try {
            val db = Store.open(dbPath, readonly = true)
            try {
                val rows = Store.latestBySource(db, day)
                val snap = Store.snapshot(db, day, rows)
                val rowByFx = HashMap<String, org.dzrate.app.data.DbRow>()
                val rowByGold = HashMap<String, org.dzrate.app.data.DbRow>()
                for (r in rows) {
                    if (r.assetType == "fx") rowByFx["${r.code}|${r.source}"] = r
                    else if (r.assetType == "gold" && r.karat != null) rowByGold["${r.karat}|${r.source}"] = r
                }
                val prevFx = HashMap<String, Double?>()
                val prevGold = HashMap<Int, Double?>()
                val fx = ArrayList<FxItem>()
                for (code in Const.ALL_TRACKED) {
                    val info = snap.fx[code] ?: continue
                    val row = rowByFx["$code|${info.source}"]
                    var chg: Double? = null
                    // Official-only currencies have no parallel quote; compute the
                    // daily change from the official/cross-rate series instead.
                    val parallel = row != null && info.mid != null
                    val cur = if (parallel) info.mid else info.official
                    val prev = Store.previousDayValues(
                        db, if (parallel) "fx" else "official_fx",
                        code, null, info.source, info.day
                    )
                    prevFx[code] = prev
                    if (cur != null && prev != null && prev != 0.0) {
                        chg = (cur - prev) / prev * 100.0
                    }
                    fx.add(
                        FxItem(
                            code = code,
                            name = Const.CURRENCY_NAMES[code] ?: code,
                            buy = info.buy, sell = info.sell, mid = info.mid,
                            day = info.day, source = info.source, observedAt = info.observedAt,
                            official = info.official, officialDay = info.officialDay,
                            gapPct = info.gapPct, changePct = chg,
                            officialSource = info.officialSource
                        )
                    )
                }
                val gold = ArrayList<GoldItem>()
                for (k in listOf(24, 21, 18)) {
                    val info = snap.gold[k] ?: continue
                    val row = rowByGold["$k|${info.source}"]
                    var chg: Double? = null
                    val prev = Store.previousDayValues(db, "gold", "XAU_GRAM", k, info.source, info.day)
                    prevGold[k] = prev
                    if (row != null && info.price != null && prev != null && prev != 0.0) {
                        chg = (info.price - prev) / prev * 100.0
                    }
                    gold.add(
                        GoldItem(
                            karat = k, price = info.price, day = info.day,
                            source = info.source, observedAt = info.observedAt, changePct = chg
                        )
                    )
                }
                val crypto = ArrayList<CryptoItem>()
                val usdt = snap.crypto["USDT"]
                if (usdt != null) {
                    val row = rowByFx["USDT|${usdt.source}"]
                    var chg: Double? = null
                    val prev = Store.previousDayValues(db, "fx", "USDT", null, usdt.source, usdt.day)
                    if (row != null && usdt.mid != null && prev != null && prev != 0.0) {
                        chg = (usdt.mid - prev) / prev * 100.0
                    }
                    crypto.add(
                        CryptoItem(
                            code = "USDT",
                            name = Const.CURRENCY_NAMES["USDT"] ?: "Tether",
                            unit = "DZD / USDT",
                            buy = usdt.buy, sell = usdt.sell, mid = usdt.mid,
                            day = usdt.day, source = usdt.source, observedAt = usdt.observedAt,
                            changePct = chg
                        )
                    )
                    // RedotPay is USD-denominated and tops up 1:1 with USDT; show the
                    // implied DZD cost using the Binance P2P USDT ask, never a fake quote.
                    if (usdt.buy != null) {
                        crypto.add(
                            CryptoItem(
                                code = "RDPAY",
                                name = "RedotPay USD (est.)",
                                unit = "DZD / USD",
                                buy = usdt.buy, sell = null, mid = usdt.buy,
                                day = usdt.day, source = usdt.source, observedAt = usdt.observedAt,
                                changePct = chg,
                                note = "Est. via 1 USD ≈ 1 USDT · card fees not included"
                            )
                        )
                    }
                }
                val freshness = LinkedHashMap<String, Freshness>()
                db.rawQuery(
                    "SELECT source, MAX(substr(observed_at,1,10)) AS last_day, MAX(fetched_at) AS last_fetch FROM observations GROUP BY source",
                    null
                ).use { c ->
                    while (c.moveToNext()) {
                        freshness[c.getString(0)] = Freshness(
                            if (c.isNull(1)) null else c.getString(1),
                            if (c.isNull(2)) null else c.getString(2)
                        )
                    }
                }
                var alerts: List<String> = emptyList()
                if (!alertsCfg.isNullOrEmpty()) {
                    try {
                        alerts = notableMoves(
                            db, alertsCfg, day, latestRows = rows, preloadedSnap = snap,
                            prevFx = prevFx, prevGold = prevGold
                        )
                    } catch (_: Exception) {
                        alerts = emptyList()
                    }
                }
                Dashboard(
                    false, day, nowAlgiersIso(), fx, gold, freshness,
                    Store.dbStats(db), alerts, crypto, Store.sourceHealth(db)
                )
            } finally {
                db.close()
            }
        } catch (_: Exception) {
            emptyDashboard(day)
        }
    }

    private fun betterSource(candidate: String, current: String?): Boolean {
        if (current == null) return true
        return Const.sourceRank(candidate) < Const.sourceRank(current)
    }

    private data class SeriesKey(
        val path: String, val label: String, val days: Int?,
        val today: String, val mtime: Long, val size: Long
    )

    /**
     * Small access-ordered LRU (max 8 entries) of computed chart series.
     *
     * Cache-key assumptions: a series depends on the database path (canonical
     * base-name resolved by the caller), the normalised label, the day window,
     * the reference "today" date, and the DB file's mtime+size. Any write to
     * the database reliably changes mtime/length (including WAL checkpoints
     * that back up/restore), so stale series are never served; concurrent
     * access is guarded by synchronizing on [seriesCache].
     */
    private val seriesCache = object : LinkedHashMap<SeriesKey, Pair<String, List<SeriesPoint>>>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<SeriesKey, Pair<String, List<SeriesPoint>>>?): Boolean =
            size > 8
    }

    fun clearSeriesCache() {
        synchronized(seriesCache) { seriesCache.clear() }
    }

    /** Instant cache lookup for UI-driven switches; null when a DB load is needed. */
    fun peekSeries(dbPath: String, labelIn: String, days: Int?, today: String? = null): Pair<String, List<SeriesPoint>>? {
        val file = File(dbPath)
        if (!file.exists()) return null
        val dayRef = today ?: todayAlgiers()
        val key = SeriesKey(dbPath, labelIn.trim(), days, dayRef, file.lastModified(), file.length())
        synchronized(seriesCache) { return seriesCache[key] }
    }

    fun loadSeries(dbPath: String, labelIn: String, days: Int?, today: String? = null): Pair<String, List<SeriesPoint>> {
        val file = File(dbPath)
        if (!file.exists()) return Pair(labelIn, emptyList())
        val dayRef = today ?: todayAlgiers()
        val label = labelIn.trim()
        val key = SeriesKey(dbPath, label, days, dayRef, file.lastModified(), file.length())
        synchronized(seriesCache) { seriesCache[key]?.let { return it } }
        val computed = computeSeries(dbPath, label, days, today)
        synchronized(seriesCache) { seriesCache[key] = computed }
        return computed
    }

    private fun computeSeries(
        dbPath: String, label: String, days: Int?, today: String?
    ): Pair<String, List<SeriesPoint>> {
        val db = try {
            Store.open(dbPath, readonly = true)
        } catch (_: Exception) {
            return Pair(label, emptyList())
        }
        try {
            if (label.lowercase(Locale.US).startsWith("gold")) {
                val digits = label.filter { it.isDigit() }
                var karat = digits.toIntOrNull() ?: 18
                if (karat !in listOf(24, 21, 18)) karat = 18
                val rows = Store.dailyRows(db, assetType = "gold", code = "XAU_GRAM", karat = karat, days = days, today = today)
                val chosen = LinkedHashMap<String, org.dzrate.app.data.DbRow>()
                for (r in rows) {
                    val cur = chosen[r.day]
                    if (cur == null || betterSource(r.source, cur.source)) chosen[r.day] = r
                }
                val out = chosen.keys.sorted().map { d ->
                    val r = chosen.getValue(d)
                    SeriesPoint(day = d, karat = karat, price = r.buy ?: r.mid, source = r.source)
                }
                return Pair("Gold ${karat}K", out)
            }
            val code = label.uppercase(Locale.US)
            if (code !in Const.ALL_TRACKED && code !in Const.CRYPTO) return Pair(code, emptyList())
            val fxRows = Store.dailyRows(db, assetType = "fx", code = code, days = days, today = today)
            val offRows = Store.dailyRows(db, assetType = "official_fx", code = code, days = days, today = today)
            fun pick(rows: List<org.dzrate.app.data.DbRow>): Map<String, org.dzrate.app.data.DbRow> {
                val byDay = LinkedHashMap<String, org.dzrate.app.data.DbRow>()
                for (r in rows) {
                    val cur = byDay[r.day]
                    if (cur == null || betterSource(r.source, cur.source)) byDay[r.day] = r
                }
                return byDay
            }
            val fx = pick(fxRows)
            val off = pick(offRows)
            val allDays = sortedSetOf<String>()
            allDays.addAll(fx.keys)
            allDays.addAll(off.keys)
            val out = allDays.map { d ->
                val r = fx[d]
                val o = off[d]
                val om = o?.let { it.official ?: it.mid }
                if (r != null) {
                    SeriesPoint(
                        day = d, buy = r.buy, sell = r.sell, mid = r.mid,
                        official = om, gapPct = Store.gapPct(r.mid, om), source = r.source
                    )
                } else {
                    // Official-only currency (e.g. BDA-published CHF/JPY/KWD): plot the
                    // official reference line without inventing a parallel quote.
                    SeriesPoint(
                        day = d, mid = om, official = om,
                        gapPct = null, source = o?.source ?: ""
                    )
                }
            }
            return Pair(code, out)
        } finally {
            db.close()
        }
    }
}
