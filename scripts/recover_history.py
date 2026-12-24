#!/usr/bin/env python3
"""Recover missing DZ Rate history from verifiable public/archived sources.

Imports only real, validated rows and never overwrites existing observations:
  - eurodz.com data.json history (EUR parallel + official since 2016,
    USD/GBP parallel from 2026-05-31 when present)
  - EUR/DZD official & black-market exchange-rate dataset by Kadouci Abdelhak
    on Kaggle (MIT license; daily 2016-01-01 → 2026-03-20, source EuroDZD),
    only when explicitly passed with --eurdzd-mit. This is the only
    full-history parallel dataset bundled into the public seed.
  - local dzforex archive CSV (all tracked FX 2020-05 → 2024-02, plus
    official USD/EUR), only when explicitly passed with --dzforex. Its
    archive license is unknown, so treat it as local informational use only.
  - AllRatesToday Bank of Algeria (BDA) official history CSV files
    (official reference rates 2016 → 2026-11 for all currencies published in
    the BDA feed — 18 currencies; TRY is not published there), only when
    explicitly passed with --bda. Data is CC BY-NC 4.0; attribution
    required: "Official central bank rates via AllRatesToday,
    https://allratestoday.com".

The database is backed up before any write. Re-running is a no-op because
rows are inserted with INSERT OR IGNORE against the unique observation key
(asset_type, code, karat, source, observed_at). Invalid rows are rejected,
never repaired/fabricated, and official vs parallel market data stay separate.

Usage:
    python3 scripts/recover_history.py
    python3 scripts/recover_history.py --dry-run
    python3 scripts/recover_history.py --eurodz /path/to/eurodz.json
    python3 scripts/recover_history.py --eurdzd-mit /path/to/timeseries_dzd-euro.csv
    python3 scripts/recover_history.py --dzforex /path/to/dzforex_2020-2024.csv
    python3 scripts/recover_history.py --bda /path/to/bda_history_dir
    python3 scripts/recover_history.py --db /path/to/runtime.db
"""
from __future__ import annotations

import argparse
import csv
import datetime as dt
import gzip
import hashlib
import json
import os
import shutil
import sqlite3
import sys

from audit_history import TRACKED, GOLD_KARATS, FX_MIN, FX_MAX, OFFICIAL_MIN, OFFICIAL_MAX

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
DEFAULT_DB = os.path.join(ROOT, "app", "src", "main", "assets", "rates-seed.db")
DEFAULT_BACKUP_DIR = os.path.join(ROOT, "backups")

EURODZ_URL = "https://eurodz.com/data.json"
EURDZD_MIT_URL = "https://www.kaggle.com/datasets/kadouciabdelhak/eurdzd-black-market-rate-time-series"
DZFOREX_URL = "https://dzforex.com/"
BDA_URL = "https://allratestoday.com/central-bank-rates-api/bda/"
OFFICIAL_CODES = ("USD", "EUR")

COLUMNS = (
    "asset_type", "code", "karat", "source", "observed_at", "fetch_date",
    "buy", "sell", "mid", "official", "currency", "source_url", "fetched_at",
    "raw_hash", "backfilled",
)


def _num(value) -> float | None:
    if value is None or value == "":
        return None
    try:
        out = float(value)
    except (TypeError, ValueError):
        return None
    return out if out == out and out not in (float("inf"), float("-inf")) else None


def _file_hash_prefix(path: str) -> str:
    digest = hashlib.sha256()
    with open(path, "rb") as fh:
        for chunk in iter(lambda: fh.read(64 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()[:16]


def _valid(row: dict) -> bool:
    if row["asset_type"] == "fx":
        b, s = row["buy"], row["sell"]
        return (b is not None and s is not None
                and FX_MIN <= b <= FX_MAX and FX_MIN <= s <= FX_MAX
                and b <= s * 1.02)
    if row["asset_type"] == "official_fx":
        v = row["official"] if row["official"] is not None else row["mid"]
        return v is not None and OFFICIAL_MIN <= v <= OFFICIAL_MAX
    if row["asset_type"] == "gold":
        v = row["buy"] if row["buy"] is not None else row["mid"]
        return row["karat"] in GOLD_KARATS and v is not None and 500.0 <= v <= 200000.0
    return False


def _obs(asset_type: str, code: str, karat, source: str, day: str,
         buy, sell, official, url: str, fetched_at: str, raw_hash: str,
         fetch_date: str) -> dict:
    buy = _num(buy)
    sell = _num(sell)
    official = _num(official)
    if asset_type == "official_fx" and official is None:
        official = ((buy + sell) / 2.0) if buy is not None and sell is not None else None
    if asset_type == "fx" and buy is not None and sell is not None:
        mid = (buy + sell) / 2.0
    elif asset_type == "official_fx" and official is not None:
        mid = official
    elif asset_type == "gold" and buy is not None:
        mid = buy
    else:
        mid = None
    return {
        "asset_type": asset_type, "code": code, "karat": karat,
        "source": source, "observed_at": day, "fetch_date": fetch_date,
        "buy": buy, "sell": sell, "mid": mid, "official": official,
        "currency": "DZD", "source_url": url, "fetched_at": fetched_at,
        "raw_hash": raw_hash, "backfilled": 1,
    }


def load_eurodz(path: str, fetched_at: str, fetch_date: str) -> tuple[list[dict], list[str]]:
    """Parse eurodz.com data.json (plain or .gz). No interpolation."""
    opener = gzip.open if path.endswith(".gz") else open
    with opener(path, "rt", encoding="utf-8") as fh:
        data = json.load(fh)
    if not isinstance(data, dict) or not isinstance(data.get("histo"), list):
        raise ValueError("eurodz: unexpected shape (missing histo list)")
    rh = hashlib.sha256(json.dumps(data, sort_keys=True).encode("utf-8")).hexdigest()[:16]
    rows: list[dict] = []
    errors: list[str] = []
    for item in data["histo"]:
        if not isinstance(item, dict):
            continue
        day = item.get("date")
        if not isinstance(day, str) or len(day) < 10:
            continue
        day = day[:10]
        for code in ("EUR", "USD", "GBP"):
            if code == "EUR":
                b, s = item.get("buyRate"), item.get("sellRate")
            else:
                prefix = code.lower()
                b, s = item.get(prefix + "BuyRate"), item.get(prefix + "SellRate")
            if b is None or s is None:
                continue
            row = _obs("fx", code, None, "eurodz", day, b, s, None,
                       EURODZ_URL, fetched_at, rh, fetch_date)
            if row["buy"] is None or row["sell"] is None or not _valid(row):
                errors.append(f"{day} {code}: invalid eurodz parallel quote")
                continue
            rows.append(row)
        ob, osell = item.get("officialBuyRate"), item.get("officialSellRate")
        if ob is not None and osell is not None:
            row = _obs("official_fx", "EUR", None, "eurodz", day, ob, osell, None,
                       EURODZ_URL, fetched_at, rh, fetch_date)
            if row["buy"] is None or row["sell"] is None or not _valid(row):
                errors.append(f"{day} EUR: invalid eurodz official quote")
            else:
                rows.append(row)
    return rows, errors


def load_eurdzd_mit(path: str, fetched_at: str, fetch_date: str) -> tuple[list[dict], list[str]]:
    """Parse the MIT-licensed Kaggle EUR/DZD daily history CSV (no interpolation)."""
    rows: list[dict] = []
    errors: list[str] = []
    raw_hash = _file_hash_prefix(path)
    with open(path, "r", encoding="utf-8", newline="") as fh:
        reader = csv.DictReader(fh)
        for raw in reader:
            day = (raw.get("date") or "").strip()
            try:
                dt.date.fromisoformat(day)
            except ValueError:
                errors.append(f"{day or '?'} EUR: invalid eurdzd_mit date")
                continue
            b_raw = (raw.get("buyRate") or "").strip()
            s_raw = (raw.get("sellRate") or "").strip()
            if b_raw and s_raw:
                row = _obs("fx", "EUR", None, "eurdzd_mit", day,
                           b_raw, s_raw, None, EURDZD_MIT_URL, fetched_at,
                           raw_hash, fetch_date)
                if not _valid(row):
                    errors.append(f"{day} EUR: invalid eurdzd_mit parallel quote")
                else:
                    rows.append(row)
            ob_raw = (raw.get("officialBuyRate") or "").strip()
            os_raw = (raw.get("officialSellRate") or "").strip()
            if ob_raw and os_raw:
                row = _obs("official_fx", "EUR", None, "eurdzd_mit", day,
                           ob_raw, os_raw, None, EURDZD_MIT_URL, fetched_at,
                           raw_hash, fetch_date)
                if not _valid(row):
                    errors.append(f"{day} EUR: invalid eurdzd_mit official quote")
                else:
                    rows.append(row)
    return rows, errors


def load_dzforex(path: str, fetched_at: str, fetch_date: str) -> tuple[list[dict], list[str]]:
    """Parse the local dzforex 2020-2024 archive CSV exactly as documented."""
    rows: list[dict] = []
    errors: list[str] = []
    raw_hash = _file_hash_prefix(path)
    with open(path, "r", encoding="utf-8", newline="") as fh:
        reader = csv.DictReader(fh)
        for raw in reader:
            day = (raw.get("date") or "").strip()[:10]
            if not day:
                continue
            for code in TRACKED:
                b_raw = (raw.get(f"{code}_buy") or "").strip()
                s_raw = (raw.get(f"{code}_sell") or "").strip()
                if not b_raw or not s_raw:
                    continue
                row = _obs("fx", code, None, "dzforex", day, b_raw, s_raw, None,
                           DZFOREX_URL, fetched_at, raw_hash, fetch_date)
                if not _valid(row):
                    errors.append(f"{day} {code}: invalid dzforex parallel quote")
                    continue
                rows.append(row)
            for code in OFFICIAL_CODES:
                raw_v = (raw.get(f"{code}_official") or "").strip()
                if not raw_v:
                    continue
                row = _obs("official_fx", code, None, "dzforex", day,
                           raw_v, raw_v, raw_v, DZFOREX_URL, fetched_at, raw_hash, fetch_date)
                if not _valid(row):
                    errors.append(f"{day} {code}: invalid dzforex official quote")
                    continue
                rows.append(row)
    return rows, errors


def _bda_files(path: str) -> list[str]:
    if os.path.isdir(path):
        files = [os.path.join(path, name) for name in sorted(os.listdir(path))
                 if name.lower().endswith(".csv")]
        if not files:
            raise ValueError(f"bda: no CSV files in {path}")
        return files
    return [path]


def load_bda(path: str, fetched_at: str, fetch_date: str) -> tuple[list[dict], list[str]]:
    """Parse AllRatesToday BDA history CSVs (official reference rates vs DZD)."""
    rows: list[dict] = []
    errors: list[str] = []
    for file_path in _bda_files(path):
        raw_hash = _file_hash_prefix(file_path)
        with open(file_path, "r", encoding="utf-8", newline="") as fh:
            reader = csv.DictReader(fh)
            for raw in reader:
                base = (raw.get("base") or "").strip().upper()
                quote = (raw.get("quote") or "").strip().upper()
                if len(base) != 3 or not base.isalpha() or quote != "DZD":
                    continue
                day = (raw.get("date") or "").strip()
                try:
                    dt.date.fromisoformat(day)
                except ValueError:
                    errors.append(f"{day or '?'} {base}: invalid bda date")
                    continue
                rate_type = (raw.get("type") or "").strip().lower()
                if rate_type != "reference":
                    errors.append(f"{day} {base}: unsupported bda type {rate_type or '?'}")
                    continue
                value = _num((raw.get("value") or "").strip())
                row = _obs("official_fx", base, None, "bda", day,
                           value, value, value, BDA_URL, fetched_at, raw_hash, fetch_date)
                if value is None or not _valid(row):
                    errors.append(f"{day} {base}: invalid bda official quote")
                    continue
                rows.append(row)
    return rows, errors


def backup_db(db_path: str, backup_dir: str) -> str:
    os.makedirs(backup_dir, exist_ok=True)
    stamp = dt.datetime.now().strftime("%Y%m%d-%H%M%S")
    dest = os.path.join(backup_dir, f"rates-seed.before-{stamp}.db")
    n = 1
    while os.path.exists(dest):
        dest = os.path.join(backup_dir, f"rates-seed.before-{stamp}-{n}.db")
        n += 1
    src = sqlite3.connect(db_path)
    try:
        dst = sqlite3.connect(dest)
        try:
            src.backup(dst)
        finally:
            dst.close()
    finally:
        src.close()
    return dest


def insert_rows(conn: sqlite3.Connection, rows: list[dict]) -> tuple[int, int]:
    """Insert append-only rows; existing keys are skipped untouched."""
    sql = f"""INSERT OR IGNORE INTO observations
              ({','.join(COLUMNS)}) VALUES ({','.join(['?'] * len(COLUMNS))})"""
    inserted = skipped = 0
    conn.execute("BEGIN IMMEDIATE")
    try:
        for row in rows:
            cur = conn.execute(sql, tuple(row[c] for c in COLUMNS))
            if cur.rowcount == 1:
                inserted += 1
            else:
                skipped += 1
        conn.commit()
    except Exception:
        conn.rollback()
        raise
    return inserted, skipped


def main(argv: list[str] | None = None) -> int:
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument("--db", default=DEFAULT_DB)
    ap.add_argument("--backups", default=DEFAULT_BACKUP_DIR)
    ap.add_argument("--eurodz", default=None,
                    help="eurodz data.json (.json or .gz); optional")
    ap.add_argument("--eurdzd-mit", default=None,
                    help="optional Kaggle EUR/DZD MIT dataset CSV (timeseries_dzd-euro.csv)")
    ap.add_argument("--dzforex", default=None,
                    help="optional local dzforex archive CSV (unknown license; not auto-detected)")
    ap.add_argument("--bda", default=None,
                    help="optional AllRatesToday BDA history CSV or directory (CC BY-NC 4.0; not auto-detected)")
    ap.add_argument("--no-eurodz", action="store_true")
    ap.add_argument("--no-dzforex", action="store_true")
    ap.add_argument("--dry-run", action="store_true")
    ap.add_argument("--skip-backup", action="store_true")
    args = ap.parse_args(argv)

    if not os.path.exists(args.db):
        print(f"database not found: {args.db}", file=sys.stderr)
        return 1

    now = dt.datetime.now(dt.timezone.utc).replace(microsecond=0).isoformat()
    fetch_date = dt.datetime.now(dt.timezone(dt.timedelta(hours=1))).strftime("%Y-%m-%d")

    all_rows: list[dict] = []
    errors: list[str] = []
    sources_used: list[str] = []

    eurodz_path = None if args.no_eurodz else args.eurodz
    if eurodz_path:
        if not os.path.exists(eurodz_path):
            print(f"eurodz file not found: {eurodz_path}", file=sys.stderr)
            return 1
        rows, errs = load_eurodz(eurodz_path, now, fetch_date)
        all_rows.extend(rows)
        errors.extend(errs)
        sources_used.append(f"eurodz ({os.path.basename(eurodz_path)}): {len(rows)} valid rows")
    else:
        print("eurodz source not requested (pass --eurodz <file>) — leaving those gaps untouched")

    mit_path = args.eurdzd_mit
    if mit_path:
        if not os.path.exists(mit_path):
            print(f"eurdzd MIT CSV not found: {mit_path}", file=sys.stderr)
            return 1
        rows, errs = load_eurdzd_mit(mit_path, now, fetch_date)
        all_rows.extend(rows)
        errors.extend(errs)
        sources_used.append(f"eurdzd_mit ({os.path.basename(mit_path)}): {len(rows)} valid rows")
    else:
        print("eurdzd MIT dataset not requested (pass --eurdzd-mit <csv>) — leaving those gaps untouched")

    dzforex_path = None if args.no_dzforex else args.dzforex
    if dzforex_path:
        if not os.path.exists(dzforex_path):
            print(f"dzforex CSV not found: {dzforex_path}", file=sys.stderr)
            return 1
        rows, errs = load_dzforex(dzforex_path, now, fetch_date)
        all_rows.extend(rows)
        errors.extend(errs)
        sources_used.append(f"dzforex ({os.path.basename(dzforex_path)}): {len(rows)} valid rows")
    else:
        print("dzforex archive not requested (unknown license; pass --dzforex for local-only use) — leaving those gaps untouched")

    bda_path = args.bda
    if bda_path:
        if not os.path.exists(bda_path):
            print(f"bda history path not found: {bda_path}", file=sys.stderr)
            return 1
        try:
            rows, errs = load_bda(bda_path, now, fetch_date)
        except (OSError, ValueError) as exc:
            print(f"bda history error: {exc}", file=sys.stderr)
            return 1
        all_rows.extend(rows)
        errors.extend(errs)
        sources_used.append(f"bda ({os.path.basename(os.path.normpath(bda_path))}): {len(rows)} valid rows")
    else:
        print("bda official history not requested (pass --bda <dir-or-csv>) — leaving those gaps untouched")

    print("\n".join(sources_used) if sources_used else "no sources selected")
    if errors:
        print(f"rejected/validation warnings: {len(errors)}")
        for e in errors[:10]:
            print(f"  - {e}")

    # Deduplicate the batch itself before touching the database.
    seen = set()
    unique_rows = []
    for row in all_rows:
        key = (row["asset_type"], row["code"], row["karat"] if row["karat"] is not None else -1,
               row["source"], row["observed_at"])
        if key in seen:
            continue
        seen.add(key)
        unique_rows.append(row)

    if args.dry_run:
        conn = sqlite3.connect(f"file:{args.db}?mode=ro", uri=True)
        try:
            existing = set(conn.execute(
                "SELECT asset_type, code, COALESCE(karat,-1), source, observed_at FROM observations"
            ).fetchall())
        finally:
            conn.close()
        new = sum(1 for r in unique_rows
                  if (r["asset_type"], r["code"], r["karat"] if r["karat"] is not None else -1,
                      r["source"], r["observed_at"]) not in existing)
        print(f"dry run: {len(unique_rows)} unique source rows, {new} would be inserted")
        return 0

    backup = None
    if not args.skip_backup:
        backup = backup_db(args.db, args.backups)
        print(f"backup: {backup}")

    conn = sqlite3.connect(args.db)
    try:
        inserted, skipped = insert_rows(conn, unique_rows)
        conn.execute(
            "INSERT INTO fetch_log (started_at, finished_at, status, source, notes, error) "
            "VALUES (?,?,?,?,?,?)",
            (now, now, "ok", "history-recovery",
             f"parsed={len(unique_rows)} inserted={inserted} skipped={skipped}; "
             + "; ".join(sources_used),
             "; ".join(errors[:6])),
        )
        conn.commit()
    finally:
        conn.close()
    print(f"written: {inserted} new, {skipped} already present (existing rows untouched)")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
