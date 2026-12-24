package org.dzrate.app.core

import org.dzrate.app.AutoSync
import org.dzrate.app.data.DbStats
import org.dzrate.app.ui.Theme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException
import java.nio.file.Files

class CoreTest {
    private fun fixture(name: String): String {
        val stream = javaClass.classLoader!!.getResourceAsStream("fixtures/$name")
        assertNotNull("missing fixture $name", stream)
        return stream!!.use { it.readBytes().toString(Charsets.UTF_8) }
    }

    private fun fixturePages(): Map<String, String> = mapOf(
        "exdz_hub" to fixture("exdz_taux.html"),
        "exdz_eur" to fixture("exdz_eur.html"),
        "exdz_gold" to fixture("exdz_gold.html"),
        "coursdevise" to fixture("coursdevise_rates.js"),
        "eurodz" to fixture("eurodz_history.json"),
        "world_fx" to fixture("world_rates.json"),
        "binance_p2p_buy" to fixture("binance_p2p_buy.json"),
        "binance_p2p_sell" to fixture("binance_p2p_sell.json")
    )

    private fun fixtureFetch(url: String): String {
        return when {
            url.endsWith("/taux") -> fixture("exdz_taux.html")
            url.endsWith("/eur-vers-dzd") -> fixture("exdz_eur.html")
            url.endsWith("/or") -> fixture("exdz_gold.html")
            url.endsWith("rates.js") -> fixture("coursdevise_rates.js")
            url.endsWith("data.json") -> fixture("eurodz_history.json")
            url.contains("currency-api") -> fixture("world_rates.json")
            url.contains("-vers-dzd") -> "<html></html>"
            else -> throw IOException("no fixture for $url")
        }
    }

    private fun fixturePost(url: String, body: String): String {
        if (!url.contains("binance.com")) throw IOException("no fixture for POST $url")
        return if (body.contains("\"BUY\"")) fixture("binance_p2p_buy.json")
        else fixture("binance_p2p_sell.json")
    }

    @Test
    fun jsonRoundTripAndParsing() {
        val parsed = Json.parse(
            """{"a": 1, "b": 2.5, "c": [true, false, null, "hi\n\"x\""], "d": {"k": "v"}}"""
        ).asStringMap()
        assertNotNull(parsed)
        assertEquals(1.0, parsed!!["a"].asNumber()!!, 0.0)
        assertEquals(2.5, parsed["b"].asNumber()!!, 0.0)
        val list = parsed["c"].asListValue()!!
        assertEquals(true, list[0])
        assertEquals(false, list[1])
        assertNull(list[2])
        assertEquals("hi\n\"x\"", list[3])
        assertEquals("v", parsed["d"].asStringMap()!!["k"])
        val text = Json.stringify(parsed, pretty = true)
        val again = Json.parse(text).asStringMap()!!
        assertEquals("v", again["d"].asStringMap()!!["k"])
        assertThrows(Json.ParseException::class.java) { Json.parse("{bad") }
    }

    @Test
    fun sourcePriorityAndLabels() {
        assertEquals(
            listOf(
                "exchangedz", "eurodz", "eurdzd_mit", "bda", "dzforex",
                "coursdevise", "world_cross", "binance_p2p"
            ),
            Const.SOURCE_PRIORITY
        )
        assertTrue(Const.sourceRank("eurdzd_mit") < Const.sourceRank("bda"))
        assertTrue(Const.sourceRank("bda") < Const.sourceRank("dzforex"))
        assertTrue(Const.sourceRank("bda") < Const.sourceRank("world_cross"))
        assertTrue(Const.sourceRank("coursdevise") < Const.sourceRank("world_cross"))
        assertTrue(Const.sourceRank("world_cross") < Const.sourceRank("binance_p2p"))
        assertEquals(Const.SOURCE_LABELS.keys, Const.SOURCE_PRIORITY.toSet())
    }

    @Test
    fun allBdaOfficialCurrenciesTracked() {
        val bdaPublished = setOf(
            "EUR", "USD", "GBP", "CAD", "AED", "SAR", "TND",
            "CHF", "CNY", "DKK", "JPY", "KWD", "LYD", "MAD", "MRU",
            "NOK", "SEK", "XDR"
        )
        assertEquals(18, bdaPublished.size)
        assertTrue(Const.TRACKED.containsAll(bdaPublished))
        assertEquals(
            bdaPublished + "TRY",
            Const.TRACKED.toSet()
        )
        assertEquals(8, Const.PARALLEL_TRACKED.size)
        assertTrue(Const.CURRENCY_NAMES.keys.containsAll(Const.ALL_TRACKED))
        assertEquals(140, Const.WORLD_CROSS.size)
        assertEquals(158, Const.ALL_TRACKED.size)
        assertTrue(Const.ALL_TRACKED.containsAll(bdaPublished))
        assertTrue(Const.ALL_TRACKED.containsAll(Const.WORLD_CROSS))
        assertTrue(Const.WORLD_CROSS.none { it in bdaPublished || it == "DZD" })
        assertEquals(WorldCurrencies.CODES.size, WorldCurrencies.NAMES.size)
        assertTrue(WorldCurrencies.NAMES.keys.containsAll(WorldCurrencies.CODES))
        assertTrue(Const.ALL_ASSET_LABELS.containsAll(Const.ALL_TRACKED))
        validateObs(Obs("official_fx", "JPY", null, "bda", "2026-11-20", null, null, 0.900931, "u"))
        validateObs(Obs("official_fx", "XDR", null, "bda", "2026-11-20", null, null, 184.0, "u"))
        validateObs(Obs("official_fx", "LBP", null, "world_cross", "2026-12-23", null, null, 0.001534, "u"))
        assertThrows(ParseException::class.java) {
            validateObs(Obs("official_fx", "LBP", null, "bda", "2026-12-23", null, null, 0.001534, "u"))
        }
        assertEquals(272.15, Sources.parseBinanceP2pSide(fixture("binance_p2p_buy.json"))!!, 0.0)
        assertEquals(272.10, Sources.parseBinanceP2pSide(fixture("binance_p2p_sell.json"))!!, 0.0)
        assertNull(Sources.parseBinanceP2pSide("""{"code":"000000","data":[]}"""))
    }

    @Test
    fun timeHelpers() {
        assertEquals("2026-12-23", normalizeExdzTime("2026-12-23"))
        assertEquals("2026-12-23T12:00:36+00:00", normalizeExdzTime("2026-12-23T13:00:36+01:00"))
        assertEquals("2026-12-23T13:00:36+00:00", normalizeExdzTime("2026-12-23T13:00:36Z"))
        assertNull(normalizeExdzTime("not a date"))
        assertEquals(4, daysBetween("2026-12-20", "2026-12-24"))
        assertEquals(0, daysBetween("2026-12-24", "2026-12-24"))
        assertEquals(2, daysBetween("2024-02-28", "2024-03-01"))
        assertNull(daysBetween("2026-02-30", "2026-12-24"))
        assertNull(daysBetween(null, "2026-12-24"))
        assertEquals("1970-01-01", ordinalToDay(0))
        assertEquals("1970-01-01", msToDate("0"))
        assertEquals(0L, dayOrdinal("1970-01-01"))
        assertNull(dayOrdinal("2026-13-01"))
    }

    @Test
    fun observationValidation() {
        validateObs(Obs("fx", "EUR", null, "exchangedz", "2026-12-23", 275.0, 277.0, null, "u"))
        validateObs(Obs("official_fx", "EUR", null, "exchangedz", "2026-12-23", 149.79, 149.79, 149.79, "u"))
        validateObs(Obs("gold", "XAU_GRAM", 24, "exchangedz", "2026-12-23", 29280.0, 29280.0, null, "u"))
        assertThrows(ParseException::class.java) {
            validateObs(Obs("fx", "EUR", null, "exchangedz", "2026-12-23", 300.0, 250.0, null, "u"))
        }
        assertThrows(ParseException::class.java) {
            validateObs(Obs("fx", "EUR", null, "exchangedz", "2026-12-23", 9999.0, 9999.0, null, "u"))
        }
        assertThrows(ParseException::class.java) {
            validateObs(Obs("official_fx", "EUR", null, "exchangedz", "2026-12-23", null, null, 0.01, "u"))
        }
        assertThrows(ParseException::class.java) {
            validateObs(Obs("gold", "XAU_GRAM", 99, "exchangedz", "2026-12-23", 29280.0, 29280.0, null, "u"))
        }
        assertThrows(ParseException::class.java) {
            validateGoldTriplet(mapOf(24 to 29280.0, 18 to 10000.0))
        }
    }

    @Test
    fun formattingAndDirection() {
        assertEquals("275.33", Presenter.fmtRate(275.326))
        assertEquals("—", Presenter.fmtRate(null))
        assertEquals("29,280", Presenter.fmtInt(29280.0))
        assertEquals("+1.23%", Presenter.fmtPct(1.234))
        assertEquals("-0.50%", Presenter.fmtPct(-0.5))
        assertEquals("—", Presenter.fmtPct(null))
        assertEquals("29.3k", Presenter.fmtCompact(29280.0))
        assertEquals("150", Presenter.fmtCompact(149.79))
        assertEquals("2.5M", Presenter.fmtCompact(2_500_000.0))
        assertEquals("up", Presenter.direction(1.0))
        assertEquals("down", Presenter.direction(-1.0))
        assertEquals("flat", Presenter.direction(0.001))
        assertEquals("flat", Presenter.direction(null))
        assertEquals("Rising", Presenter.trendLabel(0.4))
        assertEquals("Falling", Presenter.trendLabel(-0.4))
        assertEquals("Steady", Presenter.trendLabel(null))
    }

    @Test
    fun relativeTimeAndDays() {
        val now = Presenter.parseIso("2026-12-24T12:00:00+00:00")!!
        assertEquals("just now", Presenter.relativeTime("2026-12-24T11:59:30+00:00", now))
        assertEquals("12 min ago", Presenter.relativeTime("2026-12-24T11:48:00+00:00", now))
        assertEquals("3 h ago", Presenter.relativeTime("2026-12-24T09:00:00+00:00", now))
        assertEquals("yesterday", Presenter.relativeTime("2026-12-23T11:00:00+00:00", now))
        assertEquals("4 days ago", Presenter.relativeTime("2026-12-20T11:00:00+00:00", now))
        assertEquals("", Presenter.relativeTime(null, now))
        assertEquals("", Presenter.relativeTime("not a date", now))
        assertEquals("5 min ago", Presenter.relativeTime("2026-12-24T11:55:00", now))
        assertEquals("23 Dec 2026", Presenter.friendlyDay("2026-12-23"))
        assertEquals("23 Dec", Presenter.shortDay("2026-12-23"))
        assertEquals("oops", Presenter.friendlyDay("oops"))
    }

    @Test
    fun amountsAndSeriesStats() {
        assertEquals(100.0, Presenter.parseAmount("100"), 0.0)
        assertEquals(12.5, Presenter.parseAmount("12,5"), 0.0)
        assertEquals(0.0, Presenter.parseAmount(""), 0.0)
        assertEquals(0.0, Presenter.parseAmount("-5"), 0.0)
        assertEquals(3.0, Presenter.parseAmount("abc", 3.0), 0.0)

        val series = listOf(
            SeriesPoint("2026-12-20", mid = 270.0, official = 150.0),
            SeriesPoint("2026-12-21", mid = 280.0, official = 150.0),
            SeriesPoint("2026-12-22", mid = 260.0, official = 150.0),
            SeriesPoint("2026-12-23", mid = 275.0, official = 150.0)
        )
        val stats = Presenter.seriesStats(series, false)
        assertEquals(4, stats.count)
        assertEquals(270.0, stats.open!!, 0.0)
        assertEquals(275.0, stats.last!!, 0.0)
        assertEquals(280.0, stats.high!!, 0.0)
        assertEquals(260.0, stats.low!!, 0.0)
        assertEquals(5.0, stats.changeAbs!!, 0.0)
        assertEquals(5.0 / 270.0 * 100.0, stats.changePct!!, 1e-9)
        assertEquals("2026-12-20", stats.firstDay)
        assertEquals("2026-12-23", stats.lastDay)

        val gold = listOf(
            SeriesPoint("2026-12-22", price = 28000.0),
            SeriesPoint("2026-12-23", price = 29280.0)
        )
        val gs = Presenter.seriesStats(gold, true)
        assertEquals(28000.0, gs.open!!, 0.0)
        assertEquals(29280.0, gs.last!!, 0.0)
        assertEquals(1280.0, gs.changeAbs!!, 0.0)
        assertEquals(0, Presenter.seriesStats(emptyList(), true).count)
        val partial = Presenter.seriesStats(
            listOf(SeriesPoint("x", mid = null), SeriesPoint("y", mid = 10.0)), false
        )
        assertEquals(1, partial.count)
    }

    @Test
    fun alertsParsingAndThresholds() {
        assertEquals("move", Presenter.alertKind("EUR: +2.10% to 279.00 DZD (parallel)"))
        assertEquals("above", Presenter.alertKind("EUR crossed above 300 DZD (now 301.00)"))
        assertEquals("below", Presenter.alertKind("gold 18K crossed below 20000 DZD/g"))
        assertEquals("EUR", Presenter.alertTitle("EUR: +2.10% to 279.00 DZD (parallel)"))
        assertEquals("EUR", Presenter.alertTitle("EUR crossed above 300 DZD"))
        assertEquals("+2.10% to 279.00 DZD", Presenter.alertDetail("EUR: +2.10% to 279.00 DZD"))
        assertEquals("crossed above 300 DZD", Presenter.alertDetail("EUR crossed above 300 DZD"))
        assertEquals("above", Presenter.alertKind("EUR a franchi 300 DZD à la hausse (maintenant 301)"))
        assertEquals("below", Presenter.alertKind("or 18K a franchi 20000 DZD/g à la baisse (maintenant 19000)"))
        assertEquals("EUR", Presenter.alertTitle("EUR a franchi 300 DZD à la hausse (maintenant 301)"))
        assertEquals("a franchi 300 DZD à la hausse (maintenant 301)", Presenter.alertDetail("EUR a franchi 300 DZD à la hausse (maintenant 301)"))
        assertEquals("above", Presenter.alertKind("EUR تجاوز 300 دج صعودًا (الآن 301)"))
        assertEquals("below", Presenter.alertKind("ذهب 18K تجاوز 20000 دج/غ هبوطًا (الآن 19000)"))
        assertEquals("EUR", Presenter.alertTitle("EUR تجاوز 300 دج صعودًا (الآن 301)"))

        val cfg = mapOf(
            "threshold_pct" to 2.0,
            "above" to mapOf("EUR" to 300, "gold_18" to 25000),
            "below" to mapOf("USD" to 230)
        )
        val rows = Presenter.parseLevels(cfg)
        assertEquals(listOf("EUR", "Gold 18K", "USD"), rows.map { it.label })
        assertEquals("above", rows[0].kind)
        assertEquals("below", rows[2].kind)
        assertTrue(Presenter.parseLevels(null).isEmpty())
        assertEquals(2.0, Presenter.thresholds(cfg), 0.0)
        assertEquals(1.5, Presenter.thresholds(emptyMap()), 0.0)
        assertEquals(1.5, Presenter.thresholds(mapOf("threshold_pct" to "x")), 0.0)
        assertEquals(1.5, Presenter.thresholds(mapOf("threshold_pct" to -1)), 0.0)
        assertTrue(Presenter.assetIsGold("Gold 21K"))
        assertFalse(Presenter.assetIsGold("EUR"))
        assertEquals(24, Presenter.assetKarat("Gold 24K"))
        assertEquals(18, Presenter.assetKarat("Gold 99K"))
        assertEquals(18, Presenter.assetKarat("EUR"))
    }

    @Test
    fun converterCalculations() {
        val fx = FxItem(
            code = "EUR", name = "Euro", buy = 275.33, sell = 277.33, mid = 276.33,
            day = "2026-12-23", source = "exchangedz", observedAt = "2026-12-23T12:00:00+00:00",
            official = 149.79, officialDay = "2026-12-23", gapPct = 84.47, changePct = null
        )
        val res = Presenter.converterFx(100.0, fx)
        assertTrue(res.ok)
        assertEquals(27533.0, res.sellToChanger!!, 0.01)
        assertEquals(27733.0, res.buyFromChanger!!, 0.01)
        assertEquals(14979.0, res.officialTotal!!, 0.01)
        assertEquals(84.47, res.gapPct!!, 0.0)
        assertFalse(Presenter.converterFx(100.0, null).ok)
        val partial = Presenter.converterFx(
            10.0,
            FxItem("TRY", "Turkish Lira", 7.5, 7.9, 7.7, "d", "exchangedz", "t", null, null, null, null)
        )
        assertNull(partial.officialTotal)
        assertEquals(75.0, partial.sellToChanger!!, 0.0)

        val gold = GoldItem(18, 21960.0, "2026-12-23", "exchangedz", "t", null)
        val gres = Presenter.converterGold(2.5, gold)
        assertTrue(gres.ok)
        assertEquals(54900.0, gres.total!!, 0.0)
        assertEquals(21960.0, gres.perGram!!, 0.0)
        assertFalse(Presenter.converterGold(1.0, null).ok)
    }

    @Test
    fun parsersUseFixtures() {
        val pages = fixturePages()
        val (live, errors) = Logic.parseLive(pages, today = "2026-12-24")
        assertTrue(Logic.corePresent(live))
        val fx = live.filter { it.assetType == "fx" && it.source == "exchangedz" }
        assertEquals(Const.PARALLEL_TRACKED.toSet(), fx.map { it.code }.toSet())
        val eur = fx.first { it.code == "EUR" }
        assertEquals(275.33, eur.buy!!, 0.0)
        assertEquals(277.33, eur.sell!!, 0.0)
        val usdt = live.first { it.assetType == "fx" && it.source == "binance_p2p" }
        assertEquals("USDT", usdt.code)
        assertEquals(272.15, usdt.buy!!, 0.0)
        assertEquals(272.10, usdt.sell!!, 0.0)
        val off = live.filter {
            it.assetType == "official_fx" && it.source == "exchangedz" && it.code == "EUR"
        }
        assertEquals(1, off.size)
        assertEquals(149.79, off[0].official!!, 0.0)
        val gold = live.filter { it.assetType == "gold" && it.source == "exchangedz" }
        assertEquals(setOf(24, 21, 18), gold.mapNotNull { it.karat }.toSet())
        assertTrue(errors.any { "stale" in it })

        val (hist, histErrors) = Logic.parseBackfill(pages)
        assertTrue(histErrors.isEmpty())
        assertTrue(hist.size > 2000)
        assertTrue(hist.all { it.backfilled })
        assertEquals("2016-01-01", hist.minOf { it.observedAt })
        assertEquals("2026-12-23", hist.maxOf { it.observedAt })
        assertTrue(live.none { it.source == "eurodz" })
        val eurodz = hist.filter { it.source == "eurodz" }
        assertTrue(eurodz.any { it.assetType == "fx" && it.code == "EUR" && it.observedAt == "2016-01-01" })
        assertTrue(eurodz.any { it.assetType == "fx" && it.code == "USD" && it.observedAt == "2026-05-31" })
        assertTrue(eurodz.any { it.assetType == "fx" && it.code == "GBP" && it.observedAt == "2026-05-31" })
        val eurodzOfficial = eurodz.filter { it.assetType == "official_fx" && it.code == "EUR" }
        assertEquals(3, eurodzOfficial.size)
        assertEquals(118.5949, eurodzOfficial[0].official!!, 0.0001)
        assertThrows(ParseException::class.java) { Sources.parseEurodzData("{}") }
        assertThrows(ParseException::class.java) { Sources.parseEurodzData("{bad") }
    }

    @Test
    fun seriesGapsDetectMissingDays() {
        val series = listOf(
            SeriesPoint("2026-12-28", mid = 280.0, price = 29000.0, official = 150.0),
            SeriesPoint("2026-12-20", mid = 270.0, price = 28000.0, official = 150.0),
            SeriesPoint("2026-12-21", mid = 271.0, price = 28100.0, official = 150.0),
            SeriesPoint("2026-12-24", mid = 274.0, price = 28400.0, official = null),
            SeriesPoint("2026-12-25", mid = 275.0, price = 28500.0, official = 151.0)
        )
        val gaps = Presenter.seriesGaps(series, isGold = false)
        assertEquals(2, gaps.size)
        assertEquals("2026-12-22", gaps[0].startDay)
        assertEquals("2026-12-23", gaps[0].endDay)
        assertEquals(2, gaps[0].days)
        assertEquals("2026-12-24", gaps[0].nextDay)
        assertEquals("2026-12-26", gaps[1].startDay)
        assertEquals("2026-12-27", gaps[1].endDay)
        assertEquals(2, gaps[1].days)
        assertEquals("2026-12-28", gaps[1].nextDay)

        val goldGaps = Presenter.seriesGaps(series, isGold = true)
        assertEquals(gaps, goldGaps)
        val officialGaps = Presenter.seriesGaps(series, isGold = false, official = true)
        assertEquals(2, officialGaps.size)
        assertEquals("2026-12-22", officialGaps[0].startDay)
        assertEquals("2026-12-24", officialGaps[0].endDay)
        assertEquals(3, officialGaps[0].days)
        assertEquals("2026-12-25", officialGaps[0].nextDay)
        assertEquals("2026-12-26", officialGaps[1].startDay)
        assertEquals("2026-12-27", officialGaps[1].endDay)
        assertEquals(2, officialGaps[1].days)
        assertEquals("2026-12-28", officialGaps[1].nextDay)

        assertTrue(Presenter.gapsForDays(listOf("2026-12-23")).isEmpty())
        assertTrue(Presenter.gapsForDays(listOf("2026-12-22", "2026-12-23")).isEmpty())
        assertTrue(
            Presenter.seriesGaps(
                listOf(
                    SeriesPoint("2026-12-22", mid = 270.0),
                    SeriesPoint("2026-12-23", mid = 275.0)
                )
            ).isEmpty()
        )
    }

    @Test
    fun worldCrossRatesDerivedAndSeparated() {
        val parsed = Sources.parseWorldRates(fixture("world_rates.json"))
        assertEquals("2026-12-23", parsed.date)
        assertEquals(42.0, parsed.unitsPerUsd["TRY"]!!, 0.0)
        val obs = Sources.worldCrossObservations(parsed, 137.25)
        // BDA-published currencies (EUR/JPY/CHF) and DZD/crypto are never derived.
        assertEquals(setOf("TRY", "LBP", "IRR"), obs.map { it.code }.toSet())
        assertTrue(obs.all { it.source == "world_cross" && it.assetType == "official_fx" })
        val tryRow = obs.first { it.code == "TRY" }
        assertEquals(137.25 / 42.0, tryRow.official!!, 1e-9)
        assertEquals(tryRow.official, tryRow.buy)
        assertEquals(tryRow.official, tryRow.sell)
        val lbp = obs.first { it.code == "LBP" }
        assertEquals(137.25 / 89500.0, lbp.official!!, 1e-12)
        assertThrows(ParseException::class.java) {
            Sources.worldCrossObservations(parsed, 0.0)
        }
        assertThrows(ParseException::class.java) { Sources.parseWorldRates("{}") }
        assertThrows(ParseException::class.java) { Sources.parseWorldRates("{bad") }

        val (live, errors) = Logic.parseLive(fixturePages(), today = "2026-12-24")
        val world = live.filter { it.source == "world_cross" }
        assertEquals(setOf("TRY", "LBP", "IRR"), world.map { it.code }.toSet())
        assertTrue(world.all { it.observedAt == "2026-12-23" })
        assertEquals(137.25 / 42.0, world.first { it.code == "TRY" }.official!!, 1e-9)
        assertTrue(errors.none { "world" in it })
        // A parallel TRY quote (EXDZ ticker) stays parallel and is never mixed
        // with the derived official-equivalent world_cross value.
        val tryFx = live.first { it.assetType == "fx" && it.code == "TRY" && it.buy != null }
        assertTrue(tryFx.buy != null && tryFx.sell != null)
        assertTrue(tryFx.buy!! != 137.25 / 42.0)
    }

    @Test
    fun fetchPagesMocked() {
        val sleeps = ArrayList<Long>()
        val (pages, errors) = Logic.fetchPages(
            fetchFn = ::fixtureFetch,
            delayMs = 100,
            sleepFn = { sleeps.add(it) },
            postFn = ::fixturePost
        )
        assertTrue(errors.isEmpty())
        assertEquals(15, pages.size)
        assertEquals(14, sleeps.size)
        assertTrue(pages.containsKey("exdz_hub"))
        assertTrue(pages.containsKey("eurodz"))
        assertTrue(pages.containsKey("world_fx"))
        assertTrue(pages.containsKey("binance_p2p_buy"))
        assertTrue(pages.containsKey("binance_p2p_sell"))

        val (partialPages, partialErrors) = Logic.fetchPages(
            fetchFn = { url ->
                if ("gbp" in url) throw IOException("boom") else "<html></html>"
            },
            delayMs = 0,
            sleepFn = {},
            postFn = ::fixturePost
        )
        assertEquals(14, partialPages.size)
        assertTrue(partialErrors.any { "exdz_gbp" in it && "boom" in it })
    }

    @Test
    fun alertsConfigFiles() {
        val tmp = Files.createTempDirectory("dzrate-test").toFile()
        try {
            val alerts = File(tmp, "alerts.json")
            val default = Json.parse(Logic.loadAlertsText(alerts.absolutePath)).asStringMap()!!
            assertTrue(default.containsKey("threshold_pct"))

            Logic.saveAlertsText(
                alerts.absolutePath,
                """{"threshold_pct": 0.5, "above": {"EUR": 274}, "below": {}}"""
            )
            val loaded = Logic.loadAlerts(alerts.absolutePath)
            assertEquals(0.5, loaded["threshold_pct"].asNumber()!!, 0.0)
            assertEquals(274.0, loaded["above"].asStringMap()!!["EUR"].asNumber()!!, 0.0)

            Logic.saveThreshold(alerts.absolutePath, 2.0)
            val cfg = Logic.loadAlerts(alerts.absolutePath)
            assertEquals(2.0, cfg["threshold_pct"].asNumber()!!, 0.0)
            assertEquals(274.0, cfg["above"].asStringMap()!!["EUR"].asNumber()!!, 0.0)

            Logic.saveThreshold(File(tmp, "fresh-alerts.json").absolutePath, 1.25)
            val fresh = Logic.loadAlerts(File(tmp, "fresh-alerts.json").absolutePath)
            assertEquals(1.25, fresh["threshold_pct"].asNumber()!!, 0.0)
            assertNotNull(fresh["above"].asStringMap())

            val badCases = listOf(
                "{bad", "[]", """{"threshold_pct": "x"}""",
                """{"above": []}""", """{"above": {"EUR": "high"}}"""
            )
            for (bad in badCases) {
                assertThrows(IllegalArgumentException::class.java) {
                    Logic.validateAlertsText(bad)
                }
            }
        } finally {
            tmp.deleteRecursively()
        }
    }

    @Test
    fun themeResolutionAndPalette() {
        assertEquals("light", Theme.resolveTheme("system", false))
        assertEquals("dark", Theme.resolveTheme("system", true))
        assertEquals("light", Theme.resolveTheme("light", true))
        assertEquals("dark", Theme.resolveTheme("dark", false))
        assertEquals("light", Theme.resolveTheme("bogus", false))
        assertEquals("dark", Theme.resolveTheme(null, true))
        assertEquals(Theme.LIGHT.keys, Theme.DARK.keys)
        for (palette in listOf(Theme.LIGHT, Theme.DARK)) {
            for ((key, value) in palette) {
                assertTrue("$key=$value", Regex("^#[0-9A-Fa-f]{6}$").matches(value))
            }
        }
        assertEquals("#F5F3EE", Theme.tokens(false)["bg"])
        assertEquals("#0C1210", Theme.tokens(true)["bg"])
    }

    @Test
    fun csvEscapingAndBuilders() {
        assertEquals("plain", Csv.escape("plain"))
        assertEquals("", Csv.escape(null))
        assertEquals("\"a,b\"", Csv.escape("a,b"))
        assertEquals("\"say \"\"hi\"\"\"", Csv.escape("say \"hi\""))
        assertEquals("\"line1\nline2\"", Csv.escape("line1\nline2"))
        assertEquals("a,\"b,c\",", Csv.line(listOf("a", "b,c", null)))

        val rows = listOf(
            CsvObservation(
                day = "2026-12-23", observedAt = "2026-12-23T12:00:00+00:00",
                assetType = "fx", code = "EUR", karat = null, source = "exchangedz",
                buy = 275.33, sell = 277.33, mid = 276.33, official = 149.79,
                sourceUrl = "https://example.test/a,b", backfilled = false
            ),
            CsvObservation(
                day = "2026-12-22", observedAt = "2026-12-22T12:00:00+00:00",
                assetType = "gold", code = "XAU_GRAM", karat = 24, source = "bda",
                buy = null, sell = null, mid = null, official = 29000.0,
                sourceUrl = null, backfilled = true
            )
        )
        val csv = Csv.observationsCsv(rows)
        assertTrue(csv.startsWith("date,observed_at,asset_type,code,karat,source,buy,sell,mid,official,backfilled,source_url\r\n"))
        assertTrue(csv.contains("2026-12-23,2026-12-23T12:00:00+00:00,fx,EUR,,exchangedz,275.33,277.33,276.33,149.79,0,\"https://example.test/a,b\"\r\n"))
        assertTrue(csv.contains("2026-12-22,2026-12-22T12:00:00+00:00,gold,XAU_GRAM,24,bda,,,,29000,1,\r\n"))
        assertTrue(csv.endsWith("\r\n"))

        val series = listOf(
            SeriesPoint("2026-12-22", price = 29000.0, source = "exchangedz"),
            SeriesPoint("2026-12-23", price = 29280.0, source = "exchangedz")
        )
        val gcsv = Csv.seriesCsv("Gold 24K", true, series)
        assertTrue(gcsv.startsWith("date,asset,price_dzd_per_g,source\r\n"))
        assertTrue(gcsv.contains("2026-12-23,Gold 24K,29280,exchangedz\r\n"))

        val fxSeries = listOf(
            SeriesPoint(
                "2026-12-23", buy = 275.33, sell = 277.33, mid = 276.33,
                official = 149.79, gapPct = 84.47, source = "exchangedz"
            )
        )
        val fcsv = Csv.seriesCsv("EUR", false, fxSeries)
        assertTrue(fcsv.startsWith("date,asset,buy,sell,mid,official,gap_pct,source\r\n"))
        assertTrue(fcsv.contains("2026-12-23,EUR,275.33,277.33,276.33,149.79,84.47,exchangedz\r\n"))
    }

    @Test
    fun featureComparisonsAndGoldCalculator() {
        val fx = FxItem(
            code = "EUR", name = "Euro", buy = 275.33, sell = 277.33, mid = 276.33,
            day = "2026-12-23", source = "exchangedz", observedAt = "t",
            official = 149.79, officialDay = "2026-12-23", gapPct = 84.47, changePct = null
        )
        val cmp = FeatureCalc.compareFx(100.0, fx)
        assertTrue(cmp.ok)
        assertEquals(2.0, cmp.spread!!, 1e-9)
        assertEquals(2.0 / 275.33 * 100.0, cmp.spreadPct!!, 1e-9)
        assertEquals(27533.0, cmp.sellToChanger!!, 1e-9)
        assertEquals(27733.0, cmp.buyFromChanger!!, 1e-9)
        assertEquals(200.0, cmp.spreadTotal!!, 1e-9)
        assertEquals(14979.0, cmp.officialTotal!!, 1e-9)
        assertEquals(27533.0 - 14979.0, cmp.officialDiff!!, 1e-9)
        assertEquals((27533.0 - 14979.0) / 14979.0 * 100.0, cmp.officialDiffPct!!, 1e-9)
        val missing = FeatureCalc.compareFx(10.0, fx.copy(official = null, buy = null, sell = null))
        assertNull(missing.spread)
        assertNull(missing.spreadPct)
        assertNull(missing.sellToChanger)
        assertNull(missing.buyFromChanger)
        assertNull(missing.spreadTotal)
        assertNull(missing.officialTotal)
        assertNull(missing.officialDiff)
        assertNull(missing.officialDiffPct)
        assertFalse(FeatureCalc.compareFx(10.0, null).ok)

        val gold = FeatureCalc.compareGold(
            2.5, mapOf(24 to 29280.0, 21 to 25620.0, 18 to null)
        )
        assertEquals(listOf(24, 21, 18), gold.map { it.karat })
        assertEquals(29280.0, gold[0].perGram!!, 1e-9)
        assertEquals(73200.0, gold[0].total!!, 1e-9)
        assertEquals(64050.0, gold[1].total!!, 1e-9)
        assertNull(gold[2].perGram)
        assertNull(gold[2].total)

        assertEquals(100000.0 / 29280.0, FeatureCalc.gramsForBudget(100000.0, 29280.0)!!, 1e-9)
        assertNull(FeatureCalc.gramsForBudget(100.0, null))
        assertNull(FeatureCalc.gramsForBudget(100.0, 0.0))
        assertNull(FeatureCalc.gramsForBudget(-1.0, 29280.0))
        assertNull(FeatureCalc.gramsForBudget(Double.NaN, 29280.0))
    }


    @Test
    fun favouritesAndWidgetModel() {
        assertEquals(
            listOf("EUR", "USD", "GBP"),
            FeatureCalc.normalizeFavourites(listOf(" eur ", "USD", "eur", "XYZ", "gbp"))
        )
        assertTrue(FeatureCalc.normalizeFavourites(null).isEmpty())
        assertEquals(
            listOf("USD", "EUR"),
            FeatureCalc.favouriteCodes(mapOf("favourites" to listOf("usd", "eur", "usd", "bad")))
        )
        assertEquals(
            listOf("GBP", "EUR"),
            FeatureCalc.favouriteCodes(mapOf("favourites" to " gbp, EUR ,gbp"))
        )
        assertTrue(FeatureCalc.favouriteCodes(emptyMap()).isEmpty())

        val items = Const.TRACKED.map { code ->
            FxItem(code, code, 10.0, 11.0, 10.5, "2026-12-23", "exchangedz", "t", null, null, null, null)
        }
        val (fav, rest) = FeatureCalc.splitFavourites(items, listOf("USD", "GBP"))
        assertEquals(listOf("USD", "GBP"), fav.map { it.code })
        assertEquals(
            Const.TRACKED.filter { it !in setOf("USD", "GBP") },
            rest.map { it.code }
        )

        val dashboard = Dashboard(
            empty = false, today = "2026-12-23", generatedAt = "2026-12-23T12:00:00+00:00",
            fx = listOf(
                FxItem("EUR", "Euro", 275.33, 277.33, 276.33, "2026-12-23", "exchangedz", "t", 149.79, "2026-12-23", 84.47, null),
                FxItem("USD", "US Dollar", 252.0, 254.0, 253.0, "2026-12-23", "exchangedz", "t", 132.5, "2026-12-23", null, null)
            ),
            gold = listOf(
                GoldItem(24, 29280.0, "2026-12-23", "exchangedz", "t", 1.0),
                GoldItem(21, 25620.0, "2026-12-23", "exchangedz", "t", null),
                GoldItem(18, 21960.0, "2026-12-23", "exchangedz", "t", null)
            ),
            freshness = emptyMap(),
            stats = DbStats(10, "2026-12-20", "2026-12-23", emptyMap(), emptyMap(), null),
            alerts = emptyList()
        )
        val w = FeatureCalc.widgetData(dashboard)
        assertFalse(w.empty)
        assertEquals("29,280", w.gold24)
        assertEquals("25,620", w.gold21)
        assertEquals("21,960", w.gold18)
        assertEquals("275.33 / 277.33", w.eur)
        assertEquals("252.00 / 254.00", w.usd)
        assertEquals("23 Dec 2026", w.updated)

        val empty = FeatureCalc.widgetData(
            dashboard.copy(empty = true, fx = emptyList(), gold = emptyList())
        )
        assertTrue(empty.empty)
        assertEquals("—", empty.gold24)
        assertEquals("—", empty.eur)
    }

    @Test
    fun localizationAndRtlNormalization() {
        val previous = Strings.lang
        try {
            Strings.setLanguage("FR")
            assertEquals("fr", Strings.lang)
            assertFalse(Strings.isRtl)
            assertEquals("Marché", Strings.t("Market"))
            assertEquals("Or 24K", Strings.t("%dK gold", 24))
            assertEquals("%s · Parallèle", Strings.t("%s · Parallel"))
            assertEquals("janv.", Strings.monthShort(1))
            assertEquals("hier", Presenter.relativeTime("2026-12-23T11:00:00+00:00", Presenter.parseIso("2026-12-24T12:00:00+00:00")!!))
            assertTrue(Strings.longText("method").contains("Banque d'Algérie"))

            Strings.setLanguage(" ar ")
            assertEquals("ar", Strings.lang)
            assertTrue(Strings.isRtl)
            assertEquals("السوق", Strings.t("Market"))
            assertEquals("ذهب 24K", Strings.t("%dK gold", 24))
            assertEquals("جانفي", Strings.monthShort(1))
            assertEquals("3", Strings.t("%d", 3))
            assertEquals("DZ Rate · EUR · 30ي", Strings.t("DZ Rate · %s · %s", "EUR", Strings.t("30D")))
            assertTrue(Strings.longText("license").contains("MIT"))

            Strings.setLanguage("es")
            assertEquals("en", Strings.lang)
            assertFalse(Strings.isRtl)
            assertEquals("Market", Strings.t("Market"))
            assertEquals("unknown key", Strings.t("unknown key"))
            assertEquals("fr", Strings.normalize(" FR "))
            assertEquals("en", Strings.normalize(null))
        } finally {
            Strings.setLanguage(previous)
        }
    }

    @Test
    fun axisFormattingAndHighLowDays() {
        assertNotEquals(Presenter.fmtAxis(276.0, 4.0), Presenter.fmtAxis(276.4, 4.0))
        assertEquals("276.0", Presenter.fmtAxis(276.0, 4.0))
        assertEquals("276.4", Presenter.fmtAxis(276.4, 4.0))
        assertEquals("29,280", Presenter.fmtAxis(29280.0, 1200.0))
        assertEquals("1.50M", Presenter.fmtAxis(1_500_000.0, 1000.0))
        assertEquals("275.3", Presenter.fmtAxis(275.3, 10.0))

        val series = listOf(
            SeriesPoint("2026-12-20", mid = 270.0),
            SeriesPoint("2026-12-21", mid = 280.0),
            SeriesPoint("2026-12-22", mid = 260.0),
            SeriesPoint("2026-12-23", mid = 275.0)
        )
        val stats = Presenter.seriesStats(series, false)
        assertEquals("2026-12-21", stats.highDay)
        assertEquals("2026-12-22", stats.lowDay)
        val repeated = Presenter.seriesStats(
            listOf(
                SeriesPoint("2026-12-20", price = 29000.0),
                SeriesPoint("2026-12-21", price = 29000.0)
            ), true
        )
        assertEquals("2026-12-20", repeated.highDay)
        assertEquals("2026-12-20", repeated.lowDay)
    }

    @Test
    fun alertLevelEditingPreservesOtherConfig() {
        val tmp = Files.createTempDirectory("dzrate-levels").toFile()
        try {
            val path = File(tmp, "alerts.json").absolutePath
            assertEquals("EUR", Logic.levelKey(" eur "))
            assertEquals("gold_18", Logic.levelKey("Gold 18K"))
            assertNull(Logic.levelKey("gold_99"))
            assertNull(Logic.levelKey("XYZ"))

            val before = Logic.saveLevel(path, "above", "EUR", 300.0)
            assertEquals(1.5, Presenter.thresholds(before), 0.0)
            assertEquals(300.0, before["above"].asStringMap()!!["EUR"].asNumber()!!, 0.0)
            val after = Logic.saveLevel(path, "above", "gold_18", 25000.0)
            assertEquals(300.0, after["above"].asStringMap()!!["EUR"].asNumber()!!, 0.0)
            assertEquals(25000.0, after["above"].asStringMap()!!["gold_18"].asNumber()!!, 0.0)
            val below = Logic.saveLevel(path, "below", "USD", 230.0)
            assertEquals(230.0, below["below"].asStringMap()!!["USD"].asNumber()!!, 0.0)

            val removed = Logic.removeLevel(path, "above", "EUR")
            assertNull(removed["above"].asStringMap()!!["EUR"])
            assertNotNull(removed["above"].asStringMap()!!["gold_18"])
            assertEquals(230.0, removed["below"].asStringMap()!!["USD"].asNumber()!!, 0.0)
            assertEquals(removed["above"], Logic.removeLevel(path, "above", "EUR")["above"])

            assertThrows(IllegalArgumentException::class.java) {
                Logic.saveLevel(path, "sideways", "EUR", 1.0)
            }
            assertThrows(IllegalArgumentException::class.java) {
                Logic.saveLevel(path, "above", "EUR", -1.0)
            }
            assertThrows(IllegalArgumentException::class.java) {
                Logic.removeLevel(path, "sideways", "EUR")
            }
        } finally {
            tmp.deleteRecursively()
        }
    }

    @Test
    fun csvDatabaseExportMissingFile() {
        val tmp = Files.createTempDirectory("dzrate-csv").toFile()
        try {
            val missing = File(tmp, "missing.db").absolutePath
            assertEquals("", Logic.buildCsv(missing))
            assertFalse(File(missing).exists())
        } finally {
            tmp.deleteRecursively()
        }
    }

    @Test
    fun autoSyncPreferenceBounds() {
        assertTrue(AutoSync.enabledFrom(emptyMap()))
        assertFalse(AutoSync.enabledFrom(mapOf("auto_sync" to false)))
        assertEquals(12, AutoSync.hoursFrom(emptyMap()))
        assertEquals(6, AutoSync.hoursFrom(mapOf("auto_sync_hours" to 6)))
        assertEquals(24, AutoSync.hoursFrom(mapOf("auto_sync_hours" to "24")))
        assertEquals(12, AutoSync.hoursFrom(mapOf("auto_sync_hours" to 5)))
        assertEquals(12, AutoSync.hoursFrom(mapOf("auto_sync_hours" to "bad")))
        assertEquals(listOf(6, 12, 24), AutoSync.ALLOWED_HOURS)
    }

}
