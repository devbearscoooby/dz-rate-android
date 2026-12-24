import contextlib
import io
import json
import os
import sqlite3
import sys
import tempfile
import unittest

SCRIPTS = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
if SCRIPTS not in sys.path:
    sys.path.insert(0, SCRIPTS)

import audit_history  # noqa: E402
import recover_history  # noqa: E402


SCHEMA = """
CREATE TABLE observations (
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
);
CREATE INDEX idx_obs_lookup ON observations (asset_type, code, source, observed_at);
CREATE UNIQUE INDEX ux_obs_key
    ON observations (asset_type, code, COALESCE(karat, -1), source, observed_at);
CREATE TABLE fetch_log (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    started_at TEXT NOT NULL,
    finished_at TEXT,
    status TEXT NOT NULL,
    source TEXT,
    notes TEXT,
    http_status INTEGER,
    error TEXT
);
CREATE TABLE meta (key TEXT PRIMARY KEY, value TEXT);
"""


def make_db(path):
    conn = sqlite3.connect(path)
    conn.executescript(SCHEMA)
    conn.commit()
    return conn


def sample_eurodz_payload():
    return {
        "rates": {"EUR": {"buyRate": 276, "sellRate": 278}},
        "histo": [
            {
                "date": "2016-01-01",
                "buyRate": 174.5,
                "sellRate": 174.5,
                "officialBuyRate": 117.4207,
                "officialSellRate": 119.7691,
            },
            {
                "date": "2026-05-31",
                "buyRate": 275.5,
                "sellRate": 278,
                "officialBuyRate": 154.4005,
                "officialSellRate": 154.4005,
                "usdBuyRate": 235,
                "usdSellRate": 237,
                "gbpBuyRate": 311,
                "gbpSellRate": 315,
            },
            {
                "date": "2026-06-01",
                "buyRate": 9999,
                "sellRate": 278,
                "usdBuyRate": 234,
                "usdSellRate": 236,
            },
        ],
    }


class TestAuditHistory(unittest.TestCase):
    def test_reports_gaps_and_invalid_rows(self):
        with tempfile.TemporaryDirectory() as tmp:
            db = os.path.join(tmp, "rates.db")
            conn = make_db(db)
            rows = [
                ("fx", "EUR", None, "eurodz", "2026-12-20", "2026-12-24", 270, 272, 271, None),
                ("fx", "EUR", None, "eurodz", "2026-12-23", "2026-12-24", 274, 276, 275, None),
                ("fx", "EUR", None, "eurodz", "2026-12-24", "2026-12-24", 280, 270, 275, None),
            ]
            conn.executemany(
                "INSERT INTO observations (asset_type, code, karat, source, observed_at, "
                "fetch_date, buy, sell, mid, official, fetched_at) "
                "VALUES (?,?,?,?,?,?,?,?,?,?,'2026-12-24T12:00:00+00:00')",
                rows,
            )
            conn.commit()
            conn.close()

            report = audit_history.audit(db)
            self.assertEqual(report["total"], 3)
            self.assertEqual(report["integrity_check"], ["ok"])
            self.assertEqual(len(report["duplicate_keys"]), 0)
            self.assertEqual(len(report["invalid_rows"]), 1)
            eur = next(a for a in report["assets"]
                       if a["asset_type"] == "fx" and a["code"] == "EUR")
            self.assertEqual(eur["days"], 3)
            self.assertEqual(eur["missing_in_span"], 2)
            self.assertEqual(eur["gaps"], [
                {"start": "2026-12-21", "end": "2026-12-22", "days": 2}
            ])

    def test_empty_asset_reports_no_fake_gaps(self):
        with tempfile.TemporaryDirectory() as tmp:
            db = os.path.join(tmp, "rates.db")
            make_db(db).close()
            report = audit_history.audit(db)
            self.assertEqual(report["total"], 0)
            usd = next(a for a in report["assets"]
                       if a["asset_type"] == "fx" and a["code"] == "USD")
            self.assertEqual(usd["days"], 0)
            self.assertIsNone(usd["first_day"])
            self.assertEqual(usd["gaps"], [])


class TestRecoverHistory(unittest.TestCase):
    def test_load_eurodz_validates_and_keeps_sources_separate(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = os.path.join(tmp, "eurodz.json")
            with open(path, "w", encoding="utf-8") as fh:
                json.dump(sample_eurodz_payload(), fh)
            rows, errors = recover_history.load_eurodz(
                path, "2026-12-24T12:00:00+00:00", "2026-12-24"
            )
            # EUR/2016, USD/2026-05-31, GBP/2026-05-31, USD/2026-06-01
            # + official EUR on first two days; invalid EUR/2026-06-01 rejected.
            self.assertEqual(len(rows), 7)
            self.assertTrue(all(r["source"] == "eurodz" for r in rows))
            self.assertTrue(all(r["backfilled"] == 1 for r in rows))
            self.assertFalse(any(r["observed_at"] == "2026-06-01" and
                                 r["asset_type"] == "fx" and r["code"] == "EUR"
                                 for r in rows))
            self.assertTrue(errors)
            official = next(r for r in rows
                            if r["asset_type"] == "official_fx" and r["observed_at"] == "2016-01-01")
            self.assertAlmostEqual(official["official"], (117.4207 + 119.7691) / 2.0)
            self.assertAlmostEqual(official["mid"], official["official"])
            usd = next(r for r in rows if r["code"] == "USD" and r["observed_at"] == "2026-05-31")
            self.assertEqual((usd["asset_type"], usd["source"], usd["buy"], usd["sell"]),
                             ("fx", "eurodz", 235.0, 237.0))

    def test_load_bda_filters_tracked_reference_and_validates(self):
        with tempfile.TemporaryDirectory() as tmp:
            bda_dir = os.path.join(tmp, "bda_history")
            os.makedirs(bda_dir)
            for year, lines in {
                "2016.csv": [
                    "date,base,quote,type,value",
                    "2016-01-04,EUR,DZD,reference,117.1449",
                    "2016-01-04,USD,DZD,reference,95.12",
                    "2016-01-04,JPY,DZD,reference,0.900931",
                    "2016-01-04,GBP,USD,reference,1.43",
                    "2016-01-04,CAD,DZD,buy,76.8546",
                    "2016-01-04,SAR,DZD,reference,0.01",
                ],
                "2026.csv": [
                    "date,base,quote,type,value",
                    "2026-11-20,TND,DZD,reference,45.245",
                    "not-a-date,TRY,DZD,reference,2.72",
                ],
            }.items():
                with open(os.path.join(bda_dir, year), "w", encoding="utf-8") as fh:
                    fh.write("\n".join(lines) + "\n")
            rows, errors = recover_history.load_bda(
                bda_dir, "2026-12-24T12:00:00+00:00", "2026-12-24"
            )
            self.assertEqual(
                {(r["code"], r["observed_at"]) for r in rows},
                {
                    ("EUR", "2016-01-04"), ("USD", "2016-01-04"),
                    ("JPY", "2016-01-04"), ("TND", "2026-11-20"),
                },
            )
            self.assertTrue(all(r["source"] == "bda" for r in rows))
            self.assertTrue(all(r["asset_type"] == "official_fx" for r in rows))
            self.assertTrue(all(r["buy"] == r["sell"] == r["official"] == r["mid"] for r in rows))
            self.assertTrue(all(r["backfilled"] == 1 and len(r["raw_hash"]) == 16 for r in rows))
            eur = next(r for r in rows if r["code"] == "EUR")
            self.assertEqual(eur["official"], 117.1449)
            self.assertEqual(len(errors), 3)

    def test_load_eurdzd_mit_keeps_parallel_and_official_separate(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = os.path.join(tmp, "timeseries_dzd-euro.csv")
            with open(path, "w", encoding="utf-8") as fh:
                fh.write(
                    "date,buyRate,sellRate,officialBuyRate,officialSellRate\n"
                    "2016-01-01,174.5,174.5,117.4207,119.7691\n"
                    "2024-02-02,250,252.5,,\n"
                    "bad-date,250,252.5,120,121\n"
                )
            rows, errors = recover_history.load_eurdzd_mit(
                path, "2026-12-24T12:00:00+00:00", "2026-12-24"
            )
            self.assertEqual(len(rows), 3)
            self.assertEqual(len(errors), 1)
            self.assertTrue(all(r["source"] == "eurdzd_mit" for r in rows))
            self.assertTrue(all(r["code"] == "EUR" for r in rows))
            self.assertTrue(all(r["backfilled"] == 1 and len(r["raw_hash"]) == 16 for r in rows))
            fx = next(r for r in rows if r["asset_type"] == "fx" and r["observed_at"] == "2016-01-01")
            off = next(r for r in rows if r["asset_type"] == "official_fx" and r["observed_at"] == "2016-01-01")
            self.assertEqual((fx["buy"], fx["sell"], fx["mid"]), (174.5, 174.5, 174.5))
            self.assertAlmostEqual(off["official"], (117.4207 + 119.7691) / 2.0)
            self.assertEqual(off["buy"], 117.4207)
            self.assertEqual(off["sell"], 119.7691)
            # Missing official columns leave only the parallel observation.
            day2 = [r for r in rows if r["observed_at"] == "2024-02-02"]
            self.assertEqual([(r["asset_type"], r["official"]) for r in day2], [("fx", None)])

    def test_load_dzforex_all_tracked_and_official(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = os.path.join(tmp, "dzforex.csv")
            with open(path, "w", encoding="utf-8") as fh:
                fh.write(
                    "date,EUR_buy,EUR_sell,USD_buy,USD_sell,TRY_buy,TRY_sell,"
                    "USD_official,EUR_official\n"
                    "2020-05-10,185,187,168,170,5.5,7,128.33601,139.71\n"
                    "2020-05-11,185,187,168,170,9999,10000,128.68664,139.45\n"
                )
            rows, errors = recover_history.load_dzforex(
                path, "2026-12-24T12:00:00+00:00", "2026-12-24"
            )
            self.assertEqual(len(rows), 9)
            self.assertEqual(len(errors), 1)
            self.assertTrue(all(r["source"] == "dzforex" and r["raw_hash"] for r in rows))
            self.assertTrue(any(
                r["asset_type"] == "fx" and r["code"] == "TRY"
                and r["buy"] == 5.5 and r["sell"] == 7.0 for r in rows
            ))
            self.assertTrue(any(
                r["asset_type"] == "official_fx" and r["code"] == "USD"
                and r["official"] == 128.33601 for r in rows
            ))

    def test_insert_is_append_only_and_idempotent(self):
        with tempfile.TemporaryDirectory() as tmp:
            db = os.path.join(tmp, "rates.db")
            make_db(db).close()
            path = os.path.join(tmp, "eurodz.json")
            with open(path, "w", encoding="utf-8") as fh:
                json.dump(sample_eurodz_payload(), fh)
            rows, _ = recover_history.load_eurodz(
                path, "2026-12-24T12:00:00+00:00", "2026-12-24"
            )
            # Pre-seed one identical key with a different value to prove that
            # INSERT OR IGNORE never overwrites existing history.
            conn = sqlite3.connect(db)
            row = dict(rows[0])
            row["buy"] = 123.45
            row["sell"] = 124.45
            row["mid"] = 123.95
            recover_history.insert_rows(conn, [row])
            conn.commit()
            inserted, skipped = recover_history.insert_rows(conn, rows)
            self.assertEqual(inserted, len(rows) - 1)
            self.assertEqual(skipped, 1)
            inserted2, skipped2 = recover_history.insert_rows(conn, rows)
            self.assertEqual((inserted2, skipped2), (0, len(rows)))
            kept = conn.execute(
                "SELECT buy FROM observations WHERE asset_type=? AND code=? AND karat IS NULL "
                "AND source=? AND observed_at=?",
                (rows[0]["asset_type"], rows[0]["code"], rows[0]["source"], rows[0]["observed_at"]),
            ).fetchone()
            self.assertEqual(kept[0], 123.45)
            conn.close()

    def test_backup_and_cli_dry_run_do_not_modify(self):
        with tempfile.TemporaryDirectory() as tmp:
            db = os.path.join(tmp, "rates.db")
            backups = os.path.join(tmp, "backups")
            make_db(db).close()
            backup = recover_history.backup_db(db, backups)
            self.assertTrue(os.path.exists(backup))
            before = os.path.getsize(db)
            payload = os.path.join(tmp, "eurodz.json")
            with open(payload, "w", encoding="utf-8") as fh:
                json.dump(sample_eurodz_payload(), fh)
            out = io.StringIO()
            with contextlib.redirect_stdout(out):
                rc = recover_history.main([
                    "--db", db, "--backups", backups, "--eurodz", payload,
                    "--no-dzforex", "--dry-run",
                ])
            self.assertEqual(rc, 0)
            self.assertIn("would be inserted", out.getvalue())
            self.assertEqual(os.path.getsize(db), before)


if __name__ == "__main__":
    unittest.main()
