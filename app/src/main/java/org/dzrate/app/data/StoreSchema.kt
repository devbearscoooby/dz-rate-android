package org.dzrate.app.data

/**
 * Canonical SQLite schema and query contract (pure Kotlin, no Android imports).
 *
 * Store uses these statements at runtime and JVM tests execute the exact same
 * SQL through the system sqlite3 CLI, so the tested contract cannot drift from
 * the production DDL.
 */
object StoreSchema {
    const val VERSION = 1

    const val TABLE_OBSERVATIONS = "observations"
    const val TABLE_FETCH_LOG = "fetch_log"
    const val TABLE_META = "meta"

    val REQUIRED_TABLES = listOf(TABLE_OBSERVATIONS, TABLE_FETCH_LOG, TABLE_META)

    /** Index names expected after schema creation and migration. */
    val REQUIRED_INDEXES = listOf(
        "idx_obs_lookup",
        "idx_obs_series",
        "idx_obs_latest",
        "idx_obs_prev",
        "idx_obs_daily_fx",
        "idx_obs_prev_fx",
        "ux_obs_key"
    )

    /** Partial indexes rely on the `WHERE karat IS NULL` predicate. */
    val PARTIAL_INDEXES = listOf("idx_obs_daily_fx", "idx_obs_prev_fx")

    val SCHEMA: List<String> = listOf(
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

    /**
     * First run creates every object from version 0; future schema versions add
     * their migration branch here and bump VERSION.
     */
    fun statementsFor(fromVersion: Int): List<String> = when {
        fromVersion < VERSION -> SCHEMA
        else -> emptyList()
    }

    /** Connection tuning applied for writable databases (WAL is enabled by Store). */
    val TUNING_PRAGMAS = listOf(
        "PRAGMA journal_mode = WAL",
        "PRAGMA synchronous = NORMAL",
        "PRAGMA busy_timeout = 5000"
    )

    /** One shared INSERT OR IGNORE statement for single and batch inserts. */
    const val INSERT_OBSERVATION_SQL =
        """INSERT OR IGNORE INTO observations
           (asset_type, code, karat, source, observed_at, fetch_date, buy, sell,
            mid, official, currency, source_url, fetched_at, raw_hash, backfilled)
           VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)"""

    const val QUICK_CHECK_SQL = "PRAGMA quick_check"
    const val USER_VERSION_SQL = "PRAGMA user_version"
    const val TABLES_SQL =
        "SELECT name FROM sqlite_master WHERE type='table' AND name NOT LIKE 'sqlite_%'"
    const val INDEXES_SQL =
        "SELECT name FROM sqlite_master WHERE type='index' AND sql LIKE 'CREATE%INDEX%'"
}
