#!/usr/bin/env python3
"""Audit DZ Rate's SQLite history coverage and integrity.

Read-only utility. It reports, per currency / official rate / gold karat:
  - observation days, source attribution and first/last day
  - missing calendar days (gaps) inside the observed span
  - duplicate keys, invalid values and opposite-market mixing checks

Usage:
    python3 scripts/audit_history.py
    python3 scripts/audit_history.py --json
    python3 scripts/audit_history.py --db path/to/rates.db
"""
from __future__ import annotations

import argparse
import datetime as dt
import json
import os
import sqlite3
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
DEFAULT_DB = os.path.join(ROOT, "app", "src", "main", "assets", "rates-seed.db")

TRACKED = (
    "EUR", "USD", "GBP", "CAD", "AED", "SAR", "TND", "TRY",
    "CHF", "CNY", "DKK", "JPY", "KWD", "LYD", "MAD", "MRU",
    "NOK", "SEK", "XDR",
)
GOLD_KARATS = (24, 21, 18)
FX_MIN, FX_MAX = 0.1, 5000.0
OFFICIAL_MIN, OFFICIAL_MAX = 0.05, 3000.0
GOLD_MIN, GOLD_MAX = 500.0, 200000.0


def _date(s: str) -> dt.date:
    return dt.date.fromisoformat(s[:10])


def _ranges(days_present: list[str]) -> tuple[list[dict], int]:
    """Return missing-day ranges inside [first present day, last present day]."""
    if len(days_present) < 2:
        return [], 0
    present = {_date(d) for d in days_present}
    first, last = min(present), max(present)
    missing = [first + dt.timedelta(days=i)
               for i in range((last - first).days + 1)
               if first + dt.timedelta(days=i) not in present]
    gaps: list[dict] = []
    for day in missing:
        if gaps and (day - dt.date.fromisoformat(gaps[-1]["end"])).days == 1:
            gaps[-1]["end"] = day.isoformat()
            gaps[-1]["days"] += 1
        else:
            gaps.append({"start": day.isoformat(), "end": day.isoformat(), "days": 1})
    return gaps, len(missing)


def connection(db_path: str) -> sqlite3.Connection:
    conn = sqlite3.connect(f"file:{db_path}?mode=ro", uri=True)
    conn.row_factory = sqlite3.Row
    return conn


def audit(db_path: str) -> dict:
    if not os.path.exists(db_path):
        raise FileNotFoundError(db_path)
    conn = connection(db_path)
    try:
        integrity = [r[0] for r in conn.execute("PRAGMA integrity_check")]
        stats = conn.execute(
            "SELECT COUNT(*) total, MIN(substr(observed_at,1,10)) first_day, "
            "MAX(substr(observed_at,1,10)) last_day FROM observations"
        ).fetchone()

        def key_dupes(sql: str) -> list[dict]:
            return [dict(r) for r in conn.execute(sql)]

        exact_dupes = key_dupes(
            "SELECT asset_type, code, COALESCE(karat,-1) karat, source, observed_at, COUNT(*) n "
            "FROM observations GROUP BY 1,2,3,4,5 HAVING n > 1"
        )
        intraday = key_dupes(
            "SELECT asset_type, code, COALESCE(karat,-1) karat, source, "
            "substr(observed_at,1,10) day, COUNT(*) n "
            "FROM observations GROUP BY 1,2,3,4,5 HAVING n > 1"
        )

        invalid: list[dict] = []
        for r in conn.execute(
            "SELECT id, asset_type, code, karat, source, observed_at, buy, sell, mid, official "
            "FROM observations"
        ):
            row = dict(r)
            ok = True
            if row["asset_type"] == "fx":
                b, s = row["buy"], row["sell"]
                ok = (b is not None and s is not None
                      and FX_MIN <= b <= FX_MAX and FX_MIN <= s <= FX_MAX
                      and b <= s * 1.02)
            elif row["asset_type"] == "official_fx":
                v = row["official"] if row["official"] is not None else row["mid"]
                ok = v is not None and OFFICIAL_MIN <= v <= OFFICIAL_MAX
            elif row["asset_type"] == "gold":
                v = row["buy"] if row["buy"] is not None else row["mid"]
                ok = (row["karat"] in GOLD_KARATS and v is not None
                      and GOLD_MIN <= v <= GOLD_MAX)
            else:
                ok = False
            # Parallel and official rows must remain distinct market types and
            # never carry a parallel value in an official row (or vice versa).
            if ok and row["asset_type"] == "official_fx":
                ok = row["official"] is not None
            if not ok:
                invalid.append(row)

        by_source: dict[str, int] = {}
        for r in conn.execute("SELECT source, COUNT(*) n FROM observations GROUP BY source ORDER BY source"):
            by_source[r["source"]] = r["n"]
        by_type: dict[str, int] = {}
        for r in conn.execute("SELECT asset_type, COUNT(*) n FROM observations GROUP BY asset_type ORDER BY asset_type"):
            by_type[r["asset_type"]] = r["n"]

        assets: list[dict] = []
        targets = ([( "fx", c, None) for c in TRACKED]
                   + [("official_fx", c, None) for c in TRACKED]
                   + [("gold", "XAU_GRAM", k) for k in GOLD_KARATS])
        for asset_type, code, karat in targets:
            if karat is None:
                rows = conn.execute(
                    "SELECT DISTINCT substr(observed_at,1,10) day, buy, sell, mid, official, source "
                    "FROM observations WHERE asset_type=? AND code=? ORDER BY day",
                    (asset_type, code),
                ).fetchall()
            else:
                rows = conn.execute(
                    "SELECT DISTINCT substr(observed_at,1,10) day, buy, sell, mid, official, source "
                    "FROM observations WHERE asset_type=? AND code=? AND karat=? ORDER BY day",
                    (asset_type, code, karat),
                ).fetchall()
            days_present = sorted({r["day"] for r in rows})
            gaps, missing = _ranges(days_present)
            sources: dict[str, int] = {}
            if karat is None:
                src_rows = conn.execute(
                    "SELECT source, COUNT(DISTINCT substr(observed_at,1,10)) n "
                    "FROM observations WHERE asset_type=? AND code=? GROUP BY source",
                    (asset_type, code),
                ).fetchall()
            else:
                src_rows = conn.execute(
                    "SELECT source, COUNT(DISTINCT substr(observed_at,1,10)) n "
                    "FROM observations WHERE asset_type=? AND code=? AND karat=? GROUP BY source",
                    (asset_type, code, karat),
                ).fetchall()
            for s in src_rows:
                sources[s["source"]] = s["n"]
            assets.append({
                "asset_type": asset_type,
                "code": code,
                "karat": karat,
                "days": len(days_present),
                "first_day": days_present[0] if days_present else None,
                "last_day": days_present[-1] if days_present else None,
                "missing_in_span": missing,
                "gaps": gaps,
                "sources": sources,
            })

        fetch_log = None
        has_log = conn.execute(
            "SELECT name FROM sqlite_master WHERE type='table' AND name='fetch_log'"
        ).fetchone()
        if has_log:
            r = conn.execute("SELECT * FROM fetch_log ORDER BY id DESC LIMIT 1").fetchone()
            fetch_log = dict(r) if r else None

        return {
            "db": db_path,
            "generated_at": dt.datetime.now(dt.timezone.utc).replace(microsecond=0).isoformat(),
            "integrity_check": integrity,
            "total": stats["total"],
            "first_day": stats["first_day"],
            "last_day": stats["last_day"],
            "by_source": by_source,
            "by_type": by_type,
            "duplicate_keys": exact_dupes,
            "intraday_rows_same_source_day": intraday,
            "invalid_rows": invalid,
            "assets": assets,
            "last_fetch": fetch_log,
        }
    finally:
        conn.close()


def print_report(report: dict, include_gaps: bool = True) -> None:
    print(f"DB: {report['db']}")
    print(f"Rows: {report['total']:,} · {report['first_day']} → {report['last_day']}")
    print(f"Integrity: {', '.join(report['integrity_check'])}")
    print(f"By type: {report['by_type']}")
    print(f"By source: {report['by_source']}")
    print(f"Exact duplicate keys: {len(report['duplicate_keys'])}")
    print(f"Intraday observations (same source/day, distinct timestamps): "
          f"{len(report['intraday_rows_same_source_day'])}")
    print(f"Invalid rows: {len(report['invalid_rows'])}")
    if report["invalid_rows"]:
        for row in report["invalid_rows"][:10]:
            print(f"  invalid: id={row['id']} {row['asset_type']} {row['code']} "
                  f"karat={row['karat']} {row['source']} {row['observed_at']}")
    print()
    print(f"{'ASSET':14} {'KARAT':>5} {'DAYS':>6} {'FIRST':10} {'LAST':10} "
          f"{'MISSING':>8} {'GAPS':>5}  SOURCES")
    for a in report["assets"]:
        label = a["asset_type"] + ":" + a["code"]
        src = ", ".join(f"{k}={v}" for k, v in sorted(a["sources"].items()))
        print(f"{label:14} {str(a['karat'] or ''):>5} {a['days']:>6} "
              f"{a['first_day'] or '-':10} {a['last_day'] or '-':10} "
              f"{a['missing_in_span']:>8} {len(a['gaps']):>5}  {src}")
        if include_gaps and a["gaps"]:
            largest = sorted(a["gaps"], key=lambda g: -g["days"])[:5]
            for g in largest:
                print(f"    gap {g['start']} → {g['end']} ({g['days']} days)")


def main(argv: list[str] | None = None) -> int:
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument("--db", default=DEFAULT_DB)
    ap.add_argument("--json", action="store_true")
    args = ap.parse_args(argv)
    try:
        report = audit(args.db)
    except FileNotFoundError:
        print(f"database not found: {args.db}", file=sys.stderr)
        return 1
    if args.json:
        print(json.dumps(report, indent=2, ensure_ascii=False))
    else:
        print_report(report)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
