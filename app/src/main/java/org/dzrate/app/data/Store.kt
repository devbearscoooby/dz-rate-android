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
import java.io.RandomAccessFile
import java.nio.channels.FileLock
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.locks.ReentrantLock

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

/** Per-source health derived from the recent `fetch_log` rows. */
data class SourceHealth(
    val source: String,
    val consecutiveFailures: Int,
    val lastSuccess: String?,
    val lastFailure: String?,
    val lastError: String?
) {
    val degraded: Boolean get() = consecutiveFailures > 0
}

/** Append-only SQLite store for observations and fetch logs. */
object Store {
    private const val FETCH_LOG_SCAN_LIMIT = 500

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
            db.rawQuery("PRAGMA busy_timeout = 5000", null).use { it.moveToFirst() }
        } catch (_: Exception) {
            // Best effort tuning; the database is still usable.
        }
        return db
    }

    private fun schemaVersion(db: SQLiteDatabase): Int {
        var version = 0
        db.rawQuery(StoreSchema.USER_VERSION_SQL, null).use { c ->
            if (c.moveToFirst()) version = c.getInt(0)
        }
        return version
    }

    fun initDb(db: SQLiteDatabase) {
        val from = schemaVersion(db)
        val statements = StoreSchema.statementsFor(from)
        if (statements.isEmpty() && from >= StoreSchema.VERSION) return
        val ownTransaction = !db.inTransaction()
        if (ownTransaction) db.beginTransaction()
        try {
            for (sql in statements) db.execSQL(sql)
            if (from != StoreSchema.VERSION) {
                db.execSQL("PRAGMA user_version = ${StoreSchema.VERSION}")
            }
            if (ownTransaction) db.setTransactionSuccessful()
        } finally {
            if (ownTransaction) db.endTransaction()
        }
    }

    /** Create missing tables/indexes once; keeps upgraded seed DBs fast. */
    fun ensureSchema(path: String) {
        if (!File(path).exists()) return
        var db: SQLiteDatabase? = null
        try {
            db = open(path)
            try {
                if (schemaVersion(db) < StoreSchema.VERSION) initDb(db)
            } finally {
                db.close()
            }
        } catch (_: Exception) {
            try {
                db?.close()
            } catch (_: Exception) {
            }
        }
    }

    /**
     * Integrity check used before backing up or swapping a database: SQLite's
     * quick_check must report `ok`, the schema version must match, and every
     * required table/index must exist.
     */
    fun validateDbFile(path: String): Boolean {
        if (!File(path).isFile) return false
        var db: SQLiteDatabase? = null
        return try {
            db = SQLiteDatabase.openDatabase(path, null, SQLiteDatabase.OPEN_READONLY)
            var quickOk = false
            db.rawQuery(StoreSchema.QUICK_CHECK_SQL, null).use { c ->
                quickOk = c.moveToFirst() && c.getString(0).equals("ok", ignoreCase = true)
            }
            if (!quickOk) return false
            if (schemaVersion(db) != StoreSchema.VERSION) return false
            val tables = HashSet<String>()
            db.rawQuery(StoreSchema.TABLES_SQL, null).use { c ->
                while (c.moveToNext()) c.getString(0)?.let { tables.add(it) }
            }
            if (!StoreSchema.REQUIRED_TABLES.all { it in tables }) return false
            val indexes = HashSet<String>()
            db.rawQuery(StoreSchema.INDEXES_SQL, null).use { c ->
                while (c.moveToNext()) c.getString(0)?.let { indexes.add(it) }
            }
            StoreSchema.REQUIRED_INDEXES.all { it in indexes }
        } catch (_: Exception) {
            false
        } finally {
            try {
                db?.close()
            } catch (_: Exception) {
            }
        }
    }

    private fun bindObservation(
        stmt: android.database.sqlite.SQLiteStatement,
        obs: Obs,
        fetchDate: String,
        fetchedAt: String,
        rawHashOverride: String?
    ) {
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
        val hash = rawHashOverride ?: obs.rawHash
        if (hash.isEmpty()) stmt.bindNull(14) else stmt.bindString(14, hash)
        stmt.bindLong(15, if (obs.backfilled) 1L else 0L)
    }

    fun insertObservation(
        db: SQLiteDatabase,
        obs: Obs,
        fetchDate: String,
        fetchedAt: String,
        rawHash: String?
    ): Boolean {
        val stmt = db.compileStatement(StoreSchema.INSERT_OBSERVATION_SQL)
        try {
            bindObservation(stmt, obs, fetchDate, fetchedAt, rawHash)
            return stmt.executeInsert() != -1L
        } finally {
            stmt.close()
        }
    }

    fun insertMany(
        db: SQLiteDatabase,
        obsList: List<Obs>,
        fetchDate: String,
        fetchedAt: String
    ): Pair<Int, Int> {
        var inserted = 0
        var skipped = 0
        db.beginTransaction()
        try {
            val stmt = db.compileStatement(StoreSchema.INSERT_OBSERVATION_SQL)
            try {
                for (obs in obsList) {
                    bindObservation(stmt, obs, fetchDate, fetchedAt, obs.rawHash)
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
        db: SQLiteDatabase,
        startedAt: String,
        finishedAt: String,
        status: String,
        source: String,
        notes: String = "",
        error: String = ""
    ) {
        db.execSQL(
            "INSERT INTO fetch_log (started_at, finished_at, status, source, notes, error) VALUES (?,?,?,?,?,?)",
            arrayOf<Any?>(startedAt, finishedAt, status, source, notes, error)
        )
    }

    private data class LogRow(
        val source: String,
        val status: String,
        val finishedAt: String?,
        val error: String?,
        val notes: String?
    )

    /**
     * Read the newest [FETCH_LOG_SCAN_LIMIT] fetch_log rows and compute, per
     * source, the current run of consecutive failures plus the most recent
     * success/failure timestamps. Healthy sources with no failure streak have
     * `consecutiveFailures == 0`.
     */
    fun sourceHealth(db: SQLiteDatabase): Map<String, SourceHealth> {
        val bySource = LinkedHashMap<String, MutableList<LogRow>>()
        db.rawQuery(
            "SELECT source, status, finished_at, error, notes FROM fetch_log " +
                "WHERE source IS NOT NULL ORDER BY id DESC LIMIT $FETCH_LOG_SCAN_LIMIT",
            null
        ).use { c ->
            while (c.moveToNext()) {
                val source = c.getString(0) ?: continue
                val rows = bySource.getOrPut(source) { ArrayList() }
                if (rows.size < 50) {
                    rows.add(
                        LogRow(
                            source = source,
                            status = c.getString(1) ?: "",
                            finishedAt = if (c.isNull(2)) null else c.getString(2),
                            error = if (c.isNull(3)) null else c.getString(3),
                            notes = if (c.isNull(4)) null else c.getString(4)
                        )
                    )
                }
            }
        }
        val out = LinkedHashMap<String, SourceHealth>()
        for ((source, rows) in bySource) {
            var failures = 0
            var lastSuccess: String? = null
            var lastFailure: String? = null
            var lastError: String? = null
            for (row in rows) {
                if (row.status == "ok") {
                    lastSuccess = row.finishedAt
                    break
                }
                if (lastFailure == null) {
                    lastFailure = row.finishedAt
                    lastError = row.error?.takeIf { it.isNotBlank() } ?: row.notes?.takeIf { it.isNotBlank() }
                }
                failures++
            }
            out[source] = SourceHealth(source, failures, lastSuccess, lastFailure, lastError)
        }
        return out
    }

    // -------------------------------------------------------------- backups
    /**
     * Copy the live database into [backupDir] after a WAL checkpoint, verify it
     * with [validateDbFile], compress older plain backups atomically and keep
     * only the newest [keep] backup files. Returns the new backup path or null
     * if the source database is missing/invalid (callers must hold [UpdateLock]).
     */
    fun backupDb(dbPath: String, backupDir: String, keep: Int = 7): String? {
        val sourceFile = File(dbPath)
        if (!sourceFile.exists()) return null
        val dir = File(backupDir)
        if (!dir.exists() && !dir.mkdirs()) return null

        // Flush WAL so the copied main database file is self-contained while the lock is held.
        var db: SQLiteDatabase? = null
        try {
            db = SQLiteDatabase.openDatabase(dbPath, null, SQLiteDatabase.OPEN_READWRITE)
            db.rawQuery("PRAGMA wal_checkpoint(TRUNCATE)", null).use { it.moveToFirst() }
            var quickOk = false
            db.rawQuery(StoreSchema.QUICK_CHECK_SQL, null).use { c ->
                quickOk = c.moveToFirst() && c.getString(0).equals("ok", ignoreCase = true)
            }
            if (!quickOk) return null
        } catch (_: Exception) {
            return null
        } finally {
            try {
                db?.close()
            } catch (_: Exception) {
            }
        }
        if (!validateDbFile(dbPath)) return null
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss-SSS", Locale.US).apply {
            timeZone = Const.ALGIERS
        }.format(Date())
        val dest = BackupFiles.uniqueBackupFile(dir, stamp)
        if (!BackupFiles.atomicCopy(sourceFile, dest)) return null
        BackupFiles.compressOlder(dir)
        BackupFiles.rotate(dir, keep)
        return dest.absolutePath
    }

    /**
     * Validate and swap a backup into [dbPath]. The current database is first
     * backed up into [backupDir]; if that backup fails the restore is aborted.
     * The candidate is extracted to a temp file in the target directory and
     * validated (quick_check + schema version + required tables/indexes) before
     * an atomic rename. Callers must hold [UpdateLock] and close open handles.
     */
    fun restoreBackup(
        dbPath: String,
        backupFile: File,
        backupDir: String,
        keep: Int = 7
    ): Boolean {
        if (!backupFile.isFile) return false
        val target = File(dbPath).absoluteFile
        if (target.exists() && runCatching { target.canonicalPath == backupFile.canonicalPath }.getOrDefault(false)) {
            return false
        }
        target.parentFile?.mkdirs()
        val candidate = File(target.parentFile, target.name + ".restore-candidate")
        try { candidate.delete() } catch (_: Exception) {}
        if (!BackupFiles.extractTo(backupFile, candidate)) return false
        if (!validateDbFile(candidate.absolutePath)) {
            try { candidate.delete() } catch (_: Exception) {}
            return false
        }
        if (target.exists()) {
            val previous = backupDb(dbPath, backupDir, keep)
            if (previous == null) {
                try { candidate.delete() } catch (_: Exception) {}
                return false
            }
        }
        // Remove stale WAL/SHM sidecars from the old database before swapping.
        try { File("${target.path}-wal").delete() } catch (_: Exception) {}
        try { File("${target.path}-shm").delete() } catch (_: Exception) {}
        val swapped = if (candidate.renameTo(target)) {
            true
        } else {
            try {
                candidate.copyTo(target, overwrite = true)
                candidate.delete()
                true
            } catch (_: Exception) {
                try { candidate.delete() } catch (_: Exception) {}
                false
            }
        }
        return swapped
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

    /**
     * Source precedence: rows are resolved by [Const.SOURCE_PRIORITY] first
     * (exchangedz > eurodz > ... > world_cross > binance_p2p); any remaining
     * source is used as a last-resort fallback so a degraded primary never
     * hides an available quote.
     */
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
        db: SQLiteDatabase,
        assetType: String,
        code: String,
        karat: Int?,
        source: String,
        beforeDay: String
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

/**
 * Inter-process / in-app sync lock for the database updater.
 *
 * Lock ordering: first acquire the in-process [ReentrantLock] keyed by the
 * canonical lock-file path, then acquire the OS [FileLock] on the lock file.
 * [close] releases in reverse order (OS lock/channel, then the in-process
 * lock). The canonical key ensures relative paths and symlinks contend on the
 * same in-process mutex.
 */
class UpdateLock(path: String) : AutoCloseable {
    private val local: ReentrantLock
    private var raf: RandomAccessFile? = null
    private var lock: FileLock? = null
    private var closed = false

    init {
        val file = File(path).absoluteFile
        file.parentFile?.mkdirs()
        val key = try {
            file.canonicalPath
        } catch (_: Exception) {
            file.absolutePath
        }
        local = localLocks.computeIfAbsent(key) { ReentrantLock() }
        if (!local.tryLock()) throw BusyException("another dz-rate run holds the lock")
        try {
            val opened = RandomAccessFile(file, "rw")
            raf = opened
            val candidate = try {
                opened.channel.tryLock()
            } catch (_: Exception) {
                null
            }
            if (candidate == null) throw BusyException("another dz-rate run holds the lock")
            lock = candidate
            try {
                opened.setLength(0)
                val pid = try {
                    android.os.Process.myPid()
                } catch (_: Throwable) {
                    0
                }
                opened.write("$pid ${org.dzrate.app.core.nowAlgiersIso()}\n".toByteArray(Charsets.UTF_8))
            } catch (_: Exception) {
            }
        } catch (e: Exception) {
            try {
                lock?.release()
            } catch (_: Exception) {
            }
            try {
                raf?.close()
            } catch (_: Exception) {
            }
            raf = null
            lock = null
            try {
                local.unlock()
            } catch (_: Exception) {
            }
            throw if (e is BusyException) e else BusyException("could not acquire the update lock: ${e.message}")
        }
    }

    override fun close() {
        if (closed) return
        closed = true
        try {
            lock?.release()
        } catch (_: Exception) {
        }
        lock = null
        try {
            raf?.close()
        } catch (_: Exception) {
        }
        raf = null
        try {
            local.unlock()
        } catch (_: Exception) {
        }
    }

    private companion object {
        // One lock per canonical path for the process lifetime; paths are few
        // (one per app database) so keeping entries avoids reuse races.
        private val localLocks = ConcurrentHashMap<String, ReentrantLock>()
    }
}
