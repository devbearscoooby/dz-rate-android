package org.dzrate.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * Executes the exact production [StoreSchema] SQL through the system sqlite3
 * CLI (no Android runtime, no JDBC dependency) plus tests the pure-Kotlin
 * backup rotation/extraction contract.
 */
class StoreContractTest {
    private fun sqlite(db: File, sql: String): String {
        val process = ProcessBuilder("sqlite3", db.absolutePath)
            .redirectErrorStream(true)
            .start()
        process.outputStream.use { it.write(sql.toByteArray(Charsets.UTF_8)) }
        val output = process.inputStream.bufferedReader().use { it.readText() }.trim()
        val code = process.waitFor()
        assertEquals("sqlite3 failed for SQL:\n$sql\noutput:\n$output", 0, code)
        return output
    }

    private fun q(value: String?): String = when {
        value == null -> "NULL"
        else -> "'" + value.replace("'", "''") + "'"
    }

    private fun bindInsert(vararg values: Any?): String = buildString {
        appendLine(".parameter init")
        values.forEachIndexed { i, v ->
            val literal = when (v) {
                null -> "NULL"
                is Number -> v.toString()
                else -> q(v.toString())
            }
            appendLine(".parameter set ?${i + 1} $literal")
        }
    }

    private fun observation(
        assetType: String, code: String, karat: Int?, source: String,
        observedAt: String, buy: Double? = 275.0, sell: Double? = 277.0,
        official: Double? = null
    ): Array<Any?> = arrayOf(
        assetType, code, karat, source, observedAt, observedAt.take(10),
        buy, sell, if (buy != null && sell != null) (buy + sell) / 2.0 else null,
        official, "DZD", "https://example.test/src", "${observedAt}Z", "hash", 0
    )

    @Test
    fun schemaCreatesTablesIndexesPartialIndexesAndWal() {
        val dir = Files.createTempDirectory("dzrate-schema").toFile()
        try {
            val db = File(dir, "rates.db")
            val wal = sqlite(
                db,
                StoreSchema.TUNING_PRAGMAS.joinToString(";\n") { it } + ";\n" +
                    StoreSchema.SCHEMA.joinToString(";\n") + ";\n" +
                    "PRAGMA user_version = ${StoreSchema.VERSION};\n"
            )
            assertEquals("wal", sqlite(db, "PRAGMA journal_mode;").lowercase())
            assertEquals("ok", sqlite(db, StoreSchema.QUICK_CHECK_SQL).lowercase())
            assertEquals(StoreSchema.VERSION.toString(), sqlite(db, StoreSchema.USER_VERSION_SQL))
            val tables = sqlite(db, StoreSchema.TABLES_SQL).lines().map { it.trim() }.filter { it.isNotEmpty() }.toSet()
            assertTrue("missing tables: $tables", tables.containsAll(StoreSchema.REQUIRED_TABLES))
            val indexes = sqlite(db, StoreSchema.INDEXES_SQL).lines().map { it.trim() }.filter { it.isNotEmpty() }.toSet()
            assertTrue("missing indexes: $indexes", indexes.containsAll(StoreSchema.REQUIRED_INDEXES))
            val partialSql = sqlite(
                db,
                "SELECT name || '=' || sql FROM sqlite_master " +
                    "WHERE type='index' AND name IN ('idx_obs_daily_fx','idx_obs_prev_fx');"
            )
            StoreSchema.PARTIAL_INDEXES.forEach { name ->
                assertTrue("$name missing or not partial: $partialSql",
                    partialSql.contains("$name=") && partialSql.contains("WHERE karat IS NULL"))
            }
            // Re-running schema DDL is idempotent and keeps the version.
            sqlite(db, StoreSchema.SCHEMA.joinToString(";\n") + ";\nPRAGMA user_version = ${StoreSchema.VERSION};")
            assertEquals(StoreSchema.VERSION.toString(), sqlite(db, StoreSchema.USER_VERSION_SQL))
            // TUNING_PRAGMAS are valid SQL and re-applying WAL keeps it wal.
            sqlite(db, StoreSchema.TUNING_PRAGMAS.joinToString(";\n") + ";")
            assertEquals("wal", sqlite(db, "PRAGMA journal_mode;").lowercase())
            assertTrue(wal.isNotEmpty())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun insertOrIgnoreIsIdempotentIncludingNullKarat() {
        val dir = Files.createTempDirectory("dzrate-insert").toFile()
        try {
            val db = File(dir, "rates.db")
            sqlite(
                db,
                StoreSchema.TUNING_PRAGMAS.joinToString(";\n") + ";\n" +
                    StoreSchema.SCHEMA.joinToString(";\n") + ";\n" +
                    "PRAGMA user_version = ${StoreSchema.VERSION};\n"
            )
            val fx1 = bindInsert(*observation("fx", "EUR", null, "exchangedz", "2026-12-24T12:00:00+00:00"))
            val insert = StoreSchema.INSERT_OBSERVATION_SQL + ";\n"
            sqlite(db, fx1 + insert + insert)
            assertEquals("1", sqlite(db, "SELECT count(*) FROM observations;"))

            // New observed_at inserts a second row for the same currency/source.
            val fx2 = bindInsert(*observation("fx", "EUR", null, "exchangedz", "2026-12-23T12:00:00+00:00"))
            sqlite(db, fx2 + insert)
            assertEquals("2", sqlite(db, "SELECT count(*) FROM observations;"))

            // Gold uses the COALESCE(karat,-1) unique index; duplicates are ignored per karat.
            val gold24 = bindInsert(*observation("gold", "XAU_GRAM", 24, "exchangedz", "2026-12-24T12:00:00+00:00", 29280.0, 29280.0))
            sqlite(db, gold24 + insert + insert)
            assertEquals("3", sqlite(db, "SELECT count(*) FROM observations;"))
            val gold21 = bindInsert(*observation("gold", "XAU_GRAM", 21, "exchangedz", "2026-12-24T12:00:00+00:00", 25620.0, 25620.0))
            sqlite(db, gold21 + insert)
            assertEquals("4", sqlite(db, "SELECT count(*) FROM observations;"))
            assertEquals("1", sqlite(db, "SELECT count(*) FROM observations WHERE asset_type='gold' AND karat=24;"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun partialIndexIsUsableForFxQueries() {
        val dir = Files.createTempDirectory("dzrate-plan").toFile()
        try {
            val db = File(dir, "rates.db")
            sqlite(
                db,
                StoreSchema.TUNING_PRAGMAS.joinToString(";\n") + ";\n" +
                    StoreSchema.SCHEMA.joinToString(";\n") + ";\n"
            )
            val plan = sqlite(
                db,
                "EXPLAIN QUERY PLAN SELECT observed_at, buy FROM observations " +
                    "INDEXED BY idx_obs_daily_fx " +
                    "WHERE asset_type='fx' AND code='EUR' AND karat IS NULL " +
                    "ORDER BY observed_at;"
            )
            assertTrue("partial index not used:\n$plan", plan.contains("idx_obs_daily_fx"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun schemaMigrationStatementsCoverCurrentVersion() {
        assertEquals(StoreSchema.SCHEMA, StoreSchema.statementsFor(0))
        assertEquals(emptyList<String>(), StoreSchema.statementsFor(StoreSchema.VERSION))
        assertTrue(StoreSchema.SCHEMA.any { it.contains("CREATE UNIQUE INDEX IF NOT EXISTS ux_obs_key") })
        assertTrue(StoreSchema.SCHEMA.any { it.contains("fetch_log") })
    }

    @Test
    fun backupRotationCompressesOlderAndKeepsSeven() {
        val dir = Files.createTempDirectory("dzrate-backups").toFile()
        try {
            val base = System.currentTimeMillis() - 60_000
            val originals = LinkedHashMap<String, ByteArray>()
            for (i in 0 until 10) {
                val file = BackupFiles.uniqueBackupFile(dir, "20260101-0000%02d-000".format(i))
                val bytes = "backup-payload-$i-".repeat(64).toByteArray()
                file.writeBytes(bytes)
                assertTrue(file.setLastModified(base + i * 1000L))
                originals[file.name] = bytes
            }
            assertEquals(10, BackupFiles.list(dir).size)
            // uniqueBackupFile avoids clobbering an existing timestamp.
            val stamp = "stamp"
            val first = BackupFiles.uniqueBackupFile(dir, stamp)
            first.writeBytes(byteArrayOf(1))
            val second = BackupFiles.uniqueBackupFile(dir, stamp)
            assertTrue(second.name.endsWith("-1.db"))
            first.delete()

            assertEquals(9, BackupFiles.compressOlder(dir))
            assertEquals(10, BackupFiles.list(dir).size)
            assertEquals(3, BackupFiles.rotate(dir, 7))
            val kept = BackupFiles.newestFirst(BackupFiles.list(dir))
            assertEquals(7, kept.size)
            // Newest stays plain; older six are compressed.
            assertTrue(kept.first().name.endsWith(".db") && !kept.first().name.endsWith(".gz"))
            assertEquals(6, kept.drop(1).count { it.name.endsWith(".db.gz") })
            // Newest content matches original; oldest three were rotated out.
            val newestName = BackupFiles.PREFIX + "20260101-000009-000.db"
            assertEquals(newestName, kept.first().name)
            assertTrue(kept.first().readBytes().contentEquals(originals.getValue(newestName)))
            val keptNames = kept.map { it.name.removeSuffix(".gz") }.toSet()
            assertFalse(keptNames.contains(BackupFiles.PREFIX + "20260101-000000-000.db"))
            assertFalse(keptNames.contains(BackupFiles.PREFIX + "20260101-000002-000.db"))
            assertTrue(keptNames.contains(BackupFiles.PREFIX + "20260101-000003-000.db"))

            // Gzip backups round-trip through extractTo byte-for-byte.
            val sample = kept.first { it.name.endsWith(".db.gz") }
            val out = File(dir, "restored.db")
            assertTrue(BackupFiles.extractTo(sample, out))
            val originalName = sample.name.removeSuffix(".gz")
            assertTrue(out.readBytes().contentEquals(originals.getValue(originalName)))

            // A corrupt gzip fails cleanly without leaving a destination file.
            val corrupt = File(dir, "corrupt.db.gz").apply { writeText("not gzip") }
            val badOut = File(dir, "bad.db")
            assertFalse(BackupFiles.extractTo(corrupt, badOut))
            assertFalse(badOut.exists())
            assertNotNull(kept.first().name)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun backupRotationKeepAlreadySatisfiedAndAtomicCopy() {
        val dir = Files.createTempDirectory("dzrate-backups2").toFile()
        try {
            val src = File(dir, "src.db").apply { writeBytes(ByteArray(128 * 1024) { (it % 251).toByte() }) }
            val dst = File(dir, "copy.db")
            assertTrue(BackupFiles.atomicCopy(src, dst))
            assertTrue(src.readBytes().contentEquals(dst.readBytes()))
            assertEquals(0, BackupFiles.rotate(dir, 7))
            assertFalse(BackupFiles.atomicCopy(File(dir, "missing.db"), File(dir, "nope.db")))
        } finally {
            dir.deleteRecursively()
        }
    }
}
