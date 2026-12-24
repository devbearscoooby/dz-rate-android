package org.dzrate.app.data

import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import org.dzrate.app.core.BusyException
import org.dzrate.app.core.Const
import org.dzrate.app.core.Obs
import org.dzrate.app.core.dayOrdinal
import org.dzrate.app.core.ordinalToDay
import org.dzrate.app.core.todayAlgiers
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.channels.FileLock
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.zip.GZIPOutputStream

data class DbRow(
    val id: Long,
    val assetType: String,
    val code: String,
    val karat: Int?,
    val source: String,
    val observedAt: String,
    val buy: Double?,
    val sell: Double?,
    val mid: Double?,
    val official: Double?,
    val sourceUrl: String?,
    val rawHash: String?,
    val backfilled: Boolean,
    val day: String
)

data class FxSnap(
    val buy: Double?,
    val sell: Double?,
    val mid: Double?,
    val day: String,
    val source: String,
    val observedAt: String,
    val official: Double?,
    val officialDay: String?,
    val gapPct: Double?,
    val officialSource: String? = null
)

data class GoldSnap(
    val price: Double?,
    val day: String,
    val source: String,
    val observedAt: String
)

data class Snapshot(
    val fx: Map<String, FxSnap>,
    val gold: Map<Int, GoldSnap>,
    val crypto: Map<String, FxSnap> = emptyMap()
)

data class DbStats(
    val total: Int,
    val firstDay: String?,
    val lastDay: String?,
    val byType: Map<String, Int>,
    val bySource: Map<String, Int>,
    val lastFetch: Map<String, Any?>?
)

/** Append-only SQLite store for observations and fetch logs. */
object Store {
    private const val SCHEMA_VERSION = 1

    private val SCHEMA = listOf(
        """CREATE TABLE IF NOT EXISTS observations (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            asset_type TEXT NOT NULL CHECK (asset_type IN ('fx','official_fx','gold')),
            code TEXT NOT NULL,
            karat INTEGER,
            source TEXT NOT NULL,
            observed_at TEXT NOT NULL,
            fetch_date TEXT NOT NULL,
            buy REAL,
            sell REAL,
            mid REAL,
            official REAL,
            currency TEXT NOT NULL DEFAULT 'DZD',
            source_url TEXT,
            fetched_at TEXT NOT NULL,
            raw_hash TEXT,
            backfilled INTEGER NOT NULL DEFAULT 0,
            UNIQUE (asset_type, code, karat, source, observed_at)
        )""",
        "CREATE INDEX IF NOT EXISTS idx_obs_lookup ON observations (asset_type, code, source, observed_at)",
        "CREATE INDEX IF NOT EXISTS idx_obs_series ON observations (asset_type, code, karat, observed_at)",
        "CREATE INDEX IF NOT EXISTS idx_obs_latest ON observations (asset_type, code, karat, source, observed_at)",
        "CREATE INDEX IF NOT EXISTS idx_obs_prev ON observations (asset_type, code, source, karat, observed_at)",
        "CREATE INDEX IF NOT EXISTS idx_obs_daily_fx ON observations (asset_type, code, observed_at) WHERE karat IS NULL",
        "CREATE INDEX IF NOT EXISTS idx_obs_prev_fx ON observations (asset_type, code, source, observed_at) WHERE karat IS NULL",
        "CREATE UNIQUE INDEX IF NOT EXISTS ux_obs_key ON observations (asset_type, code, COALESCE(karat, -1), source, observed_at)",
        """CREATE TABLE IF NOT EXISTS fetch_log (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            started_at TEXT NOT NULL,
            finished_at TEXT,
            status TEXT NOT NULL,
            source TEXT,
            notes TEXT,
            http_status INTEGER,
            error TEXT
        )""",
        """CREATE TABLE IF NOT EXISTS meta (
            key TEXT PRIMARY KEY,
            value TEXT
        )"""
    )

    fun exists(path: String): Boolean = File(path).exists()

    fun open(path: String, readonly: Boolean = false): SQLiteDatabase {
        if (readonly) {
            return SQLiteDatabase.openDatabase(path, null, SQLiteDatabase.OPEN_READONLY)
        }
        val file = File(path)
        file.parentFile?.mkdirs()
        val db = SQLiteDatabase.openOrCreateDatabase(file, null)
        try {
            db.enableWriteAheadLogging()
            db.execSQL("PRAGMA synchronous=NORMAL")
        } catch (_: Exception) {
            // Best effort tuning; the database is still usable.
        }
        return db
    }

    fun initDb(db: SQLiteDatabase) {
        for (sql in SCHEMA) db.execSQL(sql)
        db.execSQL("PRAGMA user_version = $SCHEMA_VERSION")
    }

    /** Create missing tables/indexes once; keeps upgraded seed DBs fast. */
    fun ensureSchema(path: String) {
        if (!File(path).exists()) return
        try {
            val db = open(path)
            try {
                var version = 0
                db.rawQuery("PRAGMA user_version", null).use { c ->
                    if (c.moveToFirst()) version = c.getInt(0)
                }
                if (version < SCHEMA_VERSION) initDb(db)
            } finally {
                db.close()
            }
        } catch (_: Exception) {
        }
    }

    fun insertObservation(db: SQLiteDatabase, obs: Obs, fetchDate: String, fetchedAt: String, rawHash: String?): Boolean {
        val stmt = db.compileStatement(
            """INSERT OR IGNORE INTO observations
               (asset_type, code, karat, source, observed_at, fetch_date, buy, sell,
                mid, official, currency, source_url, fetched_at, raw_hash, backfilled)
               VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)"""
        )
        try {
            stmt.clearBindings()
            stmt.bindString(1, obs.assetType)
            stmt.bindString(2, obs.code)
            if (obs.karat == null) stmt.bindNull(3) else stmt.bindLong(3, obs.karat.toLong())
            stmt.bindString(4, obs.source)
            stmt.bindString(5, obs.observedAt)
            stmt.bindString(6, fetchDate)
            if (obs.buy == null) stmt.bindNull(7) else stmt.bindDouble(7, obs.buy)
            if (obs.sell == null) stmt.bindNull(8) else stmt.bindDouble(8, obs.sell)
            val mid = obs.mid
            if (mid == null) stmt.bindNull(9) else stmt.bindDouble(9, mid)
            if (obs.official == null) stmt.bindNull(10) else stmt.bindDouble(10, obs.official)
            stmt.bindString(11, "DZD")
            stmt.bindString(12, obs.sourceUrl)
            stmt.bindString(13, fetchedAt)
            val hash = rawHash ?: obs.rawHash
            if (hash.isEmpty()) stmt.bindNull(14) else stmt.bindString(14, hash)
            stmt.bindLong(15, if (obs.backfilled) 1L else 0L)
            return stmt.executeInsert() != -1L
        } finally {
            stmt.close()
        }
    }

    fun insertMany(db: SQLiteDatabase, obsList: List<Obs>, fetchDate: String, fetchedAt: String): Pair<Int, Int> {
        var inserted = 0
        var skipped = 0
        db.beginTransaction()
        try {
            val stmt = db.compileStatement(
                """INSERT OR IGNORE INTO observations
                   (asset_type, code, karat, source, observed_at, fetch_date, buy, sell,
                    mid, official, currency, source_url, fetched_at, raw_hash, backfilled)
                   VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)"""
            )
            try {
                for (obs in obsList) {
                    stmt.clearBindings()
                    stmt.bindString(1, obs.assetType)
                    stmt.bindString(2, obs.code)
                    if (obs.karat == null) stmt.bindNull(3) else stmt.bindLong(3, obs.karat.toLong())
                    stmt.bindString(4, obs.source)
                    stmt.bindString(5, obs.observedAt)
                    stmt.bindString(6, fetchDate)
                    if (obs.buy == null) stmt.bindNull(7) else stmt.bindDouble(7, obs.buy)
                    if (obs.sell == null) stmt.bindNull(8) else stmt.bindDouble(8, obs.sell)
                    val mid = obs.mid
                    if (mid == null) stmt.bindNull(9) else stmt.bindDouble(9, mid)
                    if (obs.official == null) stmt.bindNull(10) else stmt.bindDouble(10, obs.official)
                    stmt.bindString(11, "DZD")
                    stmt.bindString(12, obs.sourceUrl)
                    stmt.bindString(13, fetchedAt)
                    val hash = obs.rawHash
                    if (hash.isEmpty()) stmt.bindNull(14) else stmt.bindString(14, hash)
                    stmt.bindLong(15, if (obs.backfilled) 1L else 0L)
                    val rowId = stmt.executeInsert()
                    if (rowId != -1L) inserted++ else skipped++
                }
            } finally {
                stmt.close()
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        return Pair(inserted, skipped)
    }

    fun recordFetch(
        db: SQLiteDatabase, startedAt: String, finishedAt: String,
        status: String, source: String, notes: String = "", error: String = ""
    ) {
        db.execSQL(
            "INSERT INTO fetch_log (started_at, finished_at, status, source, notes, error) VALUES (?,?,?,?,?,?)",
            arrayOf<Any?>(startedAt, finishedAt, status, source, notes, error)
        )
    }

    // -------------------------------------------------------------- backups
    fun backupDb(dbPath: String, backupDir: String, keep: Int = 7): String? {
        if (!File(dbPath).exists()) return null
        File(backupDir).mkdirs()
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss-SSS", Locale.US).apply {
            timeZone = Const.ALGIERS
        }.format(Date())
        var destFile = File(backupDir, "rates.before-$stamp.db")
        var n = 1
        while (destFile.exists()) {
            destFile = File(backupDir, "rates.before-$stamp-$n.db")
            n++
        }
        // Flush WAL so the copied main database file is consistent while the lock is held.
        try {
            val db = SQLiteDatabase.openDatabase(dbPath, null, SQLiteDatabase.OPEN_READWRITE)
            try {
                db.rawQuery("PRAGMA wal_checkpoint(TRUNCATE)", null).use { it.moveToFirst() }
            } finally {
                db.close()
            }
        } catch (_: Exception) {
        }
        FileInputStream(File(dbPath)).use { input ->
            FileOutputStream(destFile).use { output ->
                input.copyTo(output, 64 * 1024)
            }
        }
        val names = File(backupDir).listFiles()
            ?.filter { it.name.startsWith("rates.before-") }
            ?.sortedByDescending { it.lastModified() }
            ?.toMutableList() ?: return destFile.absolutePath
        // Compress every plain backup except the newest one.
        for (file in names.drop(1)) {
            if (!file.name.endsWith(".db")) continue
            val gz = File(file.parentFile, file.name + ".gz")
            val mtime = file.lastModified()
            FileInputStream(file).use { input ->
                GZIPOutputStream(FileOutputStream(gz)).use { output ->
                    input.copyTo(output, 64 * 1024)
                }
            }
            gz.setLastModified(mtime)
            file.delete()
        }
        val all = File(backupDir).listFiles()
            ?.filter { it.name.startsWith("rates.before-") }
            ?.sortedByDescending { it.lastModified() }
            ?: return destFile.absolutePath
        for (file in all.drop(keep)) file.delete()
        return destFile.absolutePath
    }

    // -------------------------------------------------------------- queries
    private fun rowFromCursor(c: Cursor): DbRow {
        val observedAt = c.getString(5)
        return DbRow(
            id = c.getLong(0),
            assetType = c.getString(1),
            code = c.getString(2),
            karat = if (c.isNull(3)) null else c.getInt(3),
            source = c.getString(4),
            observedAt = observedAt,
            buy = if (c.isNull(6)) null else c.getDouble(6),
            sell = if (c.isNull(7)) null else c.getDouble(7),
            mid = if (c.isNull(8)) null else c.getDouble(8),
            official = if (c.isNull(9)) null else c.getDouble(9),
            sourceUrl = if (c.isNull(10)) null else c.getString(10),
            rawHash = if (c.isNull(11)) null else c.getString(11),
            backfilled = c.getInt(12) != 0,
            day = if (observedAt.length >= 10) observedAt.substring(0, 10) else observedAt
        )
    }

    private fun cutoffDay(days: Int, today: String?): String {
        val refOrd = dayOrdinal(today ?: todayAlgiers()) ?: 0L
        return ordinalToDay(refOrd - (days - 1))
    }

    fun dailyRows(
        db: SQLiteDatabase,
        source: String? = null,
        assetType: String? = null,
        code: String? = null,
        karat: Int? = null,
        days: Int? = null,
        today: String? = null
    ): List<DbRow> {
        val clauses = ArrayList<String>()
        val args = ArrayList<String>()
        if (source != null) { clauses.add("source = ?"); args.add(source) }
        if (assetType != null) { clauses.add("asset_type = ?"); args.add(assetType) }
        if (code != null) { clauses.add("code = ?"); args.add(code.uppercase(Locale.US)) }
        if (karat != null) { clauses.add("karat = ?"); args.add(karat.toString()) }
        else if (assetType == "fx" || assetType == "official_fx") clauses.add("karat IS NULL")
        if (days != null) { clauses.add("observed_at >= ?"); args.add(cutoffDay(days, today)) }
        val where = if (clauses.isEmpty()) "" else " WHERE " + clauses.joinToString(" AND ")
        val sql = "SELECT id, asset_type, code, karat, source, observed_at, buy, sell, mid, official, " +
            "source_url, raw_hash, backfilled FROM observations$where " +
            "ORDER BY observed_at DESC, id DESC"
        // Keep the newest observation per (asset, code, karat, source, day).
        val byDay = LinkedHashMap<String, DbRow>()
        db.rawQuery(sql, args.toTypedArray()).use { c ->
            while (c.moveToNext()) {
                val row = rowFromCursor(c)
                val key = "${row.assetType}|${row.code}|${row.karat ?: -1}|${row.source}|${row.day}"
                if (!byDay.containsKey(key)) byDay[key] = row
            }
        }
        val out = byDay.values.toMutableList()
        out.sortWith(compareBy<DbRow>(
            { it.day }, { it.assetType }, { it.code }, { it.karat ?: -1 }, { it.source }
        ))
        return out
    }

    /** Single SQL pass for the latest observation per (asset, code, karat, source). */
    fun latestBySource(db: SQLiteDatabase, today: String? = null): List<DbRow> {
        val sql = """SELECT o.id, o.asset_type, o.code, o.karat, o.source, o.observed_at,
                            o.buy, o.sell, o.mid, o.official, o.source_url, o.raw_hash, o.backfilled
                     FROM observations o
                     JOIN (
                        SELECT asset_type, code, karat, source,
                               MAX(observed_at) AS max_obs
                        FROM observations
                        GROUP BY asset_type, code, karat, source
                     ) m ON o.asset_type = m.asset_type
                        AND o.code = m.code
                        AND o.karat IS m.karat
                        AND o.source = m.source
                        AND o.observed_at = m.max_obs
                     ORDER BY o.asset_type, o.code, COALESCE(o.karat, -1), o.source"""
        val out = ArrayList<DbRow>()
        db.rawQuery(sql, null).use { c ->
            while (c.moveToNext()) out.add(rowFromCursor(c))
        }
        return out
    }

    fun gapPct(parallelMid: Double?, official: Double?): Double? {
        if (parallelMid == null || official == null || official == 0.0) return null
        return (parallelMid - official) / official * 100.0
    }

    fun snapshot(db: SQLiteDatabase, today: String? = null, latestRows: List<DbRow>? = null): Snapshot {
        val rows = latestRows ?: latestBySource(db, today)
        fun pick(assetType: String, code: String, karat: Int? = null): DbRow? {
            for (src in Const.SOURCE_PRIORITY) {
                for (r in rows) {
                    if (r.assetType == assetType && r.code == code && r.karat == karat && r.source == src) return r
                }
            }
            for (r in rows) {
                if (r.assetType == assetType && r.code == code && r.karat == karat) return r
            }
            return null
        }
        val fx = LinkedHashMap<String, FxSnap>()
        for (code in Const.ALL_TRACKED) {
            val p = pick("fx", code, null)
            val off = pick("official_fx", code, null)
            if (p == null && off == null) continue
            val pm = p?.mid
            val om = off?.official ?: off?.mid
            fx[code] = FxSnap(
                buy = p?.buy, sell = p?.sell, mid = pm,
                day = p?.day ?: off!!.day,
                source = p?.source ?: off!!.source,
                observedAt = p?.observedAt ?: off!!.observedAt,
                official = om, officialDay = off?.day,
                gapPct = if (p != null) gapPct(pm, om) else null,
                officialSource = off?.source
            )
        }
        val gold = LinkedHashMap<Int, GoldSnap>()
        for (k in Const.GOLD_KARATS) {
            val r = pick("gold", "XAU_GRAM", k) ?: continue
            gold[k] = GoldSnap(r.buy ?: r.mid, r.day, r.source, r.observedAt)
        }
        val crypto = LinkedHashMap<String, FxSnap>()
        for (code in Const.CRYPTO) {
            val p = pick("fx", code, null) ?: continue
            crypto[code] = FxSnap(
                buy = p.buy, sell = p.sell, mid = p.mid, day = p.day, source = p.source,
                observedAt = p.observedAt, official = null, officialDay = null, gapPct = null
            )
        }
        return Snapshot(fx, gold, crypto)
    }

    fun previousDayValues(
        db: SQLiteDatabase, assetType: String, code: String,
        karat: Int?, source: String, beforeDay: String
    ): Double? {
        val karatClause = if (karat == null) "karat IS NULL" else "karat = ?"
        val sql = """SELECT CASE WHEN buy IS NOT NULL AND sell IS NOT NULL THEN (buy + sell) / 2.0
                              WHEN buy IS NOT NULL THEN buy ELSE sell END AS mid
                     FROM observations
                     WHERE asset_type = ? AND code = ? AND source = ? AND $karatClause
                       AND observed_at < ?
                     ORDER BY observed_at DESC, id DESC LIMIT 1"""
        val args = ArrayList<String>()
        args.add(assetType); args.add(code); args.add(source)
        if (karat != null) args.add(karat.toString())
        args.add(beforeDay)
        db.rawQuery(sql, args.toTypedArray()).use { c ->
            if (c.moveToFirst() && !c.isNull(0)) return c.getDouble(0)
        }
        return null
    }

    fun dbStats(db: SQLiteDatabase): DbStats {
        var total = 0
        var firstDay: String? = null
        var lastDay: String? = null
        val byType = LinkedHashMap<String, Int>()
        val bySource = LinkedHashMap<String, Int>()
        db.rawQuery(
            "SELECT asset_type, source, COUNT(*), MIN(observed_at), MAX(observed_at) " +
                "FROM observations GROUP BY asset_type, source",
            null
        ).use { c ->
            while (c.moveToNext()) {
                val count = c.getInt(2)
                total += count
                val type = c.getString(0)
                val source = c.getString(1)
                byType[type] = (byType[type] ?: 0) + count
                bySource[source] = (bySource[source] ?: 0) + count
                val lo = c.getString(3)
                val hi = c.getString(4)
                if (lo != null) {
                    val d = lo.take(10)
                    if (firstDay == null || d < firstDay!!) firstDay = d
                }
                if (hi != null) {
                    val d = hi.take(10)
                    if (lastDay == null || d > lastDay!!) lastDay = d
                }
            }
        }
        var lastFetch: Map<String, Any?>? = null
        db.rawQuery("SELECT * FROM fetch_log ORDER BY id DESC LIMIT 1", null).use { c ->
            if (c.moveToFirst()) {
                val map = LinkedHashMap<String, Any?>()
                for (i in 0 until c.columnCount) {
                    val name = c.getColumnName(i)
                    map[name] = when (c.getType(i)) {
                        Cursor.FIELD_TYPE_NULL -> null
                        Cursor.FIELD_TYPE_INTEGER -> c.getLong(i)
                        Cursor.FIELD_TYPE_FLOAT -> c.getDouble(i)
                        else -> c.getString(i)
                    }
                }
                lastFetch = map
            }
        }
        return DbStats(total, firstDay, lastDay, byType, bySource, lastFetch)
    }
}

/** Inter-process / in-app sync lock for the database updater. */
class UpdateLock(path: String) : AutoCloseable {
    private val raf: RandomAccessFile
    private val lock: FileLock?

    init {
        val file = File(path)
        file.parentFile?.mkdirs()
        raf = RandomAccessFile(file, "rw")
        val candidate = try {
            raf.channel.tryLock()
        } catch (_: Exception) {
            null
        }
        if (candidate == null) {
            raf.close()
            throw BusyException("another dz-rate run holds the lock")
        }
        lock = candidate
        try {
            raf.setLength(0)
            raf.write("${android.os.Process.myPid()} ${org.dzrate.app.core.nowAlgiersIso()}\n".toByteArray())
        } catch (_: Exception) {
        }
    }

    override fun close() {
        try {
            lock?.release()
        } catch (_: Exception) {
        }
        try {
            raf.close()
        } catch (_: Exception) {
        }
    }
}

@Suppress("unused")
private fun unusedKeepPackage(): Class<*> = BusyException::class.java
