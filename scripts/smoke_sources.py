#!/usr/bin/env python3
"""Standalone live-endpoint smoke test for the runtime rate sources.

This script performs real HTTPS requests and is intentionally NOT invoked by
the offline unit test suite (`scripts/tests` or Gradle tests). Run it manually
(or from a scheduled CI job) when you want to check that the upstream sites are
reachable and returning plausibly shaped payloads:

    python3 scripts/smoke_sources.py
    python3 scripts/smoke_sources.py --source exchangedz --timeout 20 --json

Exit status is 0 only when every selected endpoint responds with HTTP 200 and
passes its lightweight payload sanity check.
"""

from __future__ import annotations

import argparse
import json
import sys
import time
import urllib.error
import urllib.request
from dataclasses import asdict, dataclass
from typing import Callable, List, Optional

USER_AGENT = "dz-rate/0.0.2 (+local informational rate tracker; polite)"
BINANCE_URL = "https://p2p.binance.com/bapi/c2c/v2/friendly/c2c/adv/search"
EXDZ_BASE = "https://www.exchangedz.com/fr"


def _binance_body(trade_type: str) -> bytes:
    payload = {
        "fiat": "DZD",
        "page": 1,
        "rows": 20,
        "tradeType": trade_type,
        "asset": "USDT",
        "countries": [],
        "proMerchantAds": False,
        "shieldMerchantAds": False,
        "publisherType": None,
        "payTypes": [],
    }
    return json.dumps(payload, separators=(",", ":")).encode("utf-8")


@dataclass(frozen=True)
class Endpoint:
    source: str
    name: str
    url: str
    method: str = "GET"
    body: bytes = b""
    validator: Optional[Callable[[str], Optional[str]]] = None


def _validate_nonempty(text: str) -> Optional[str]:
    if not text.strip():
        return "empty response body"
    return None


def _validate_exchangedz(text: str) -> Optional[str]:
    if not text.strip():
        return "empty response body"
    low = text.lower()
    if "dzd" not in low and "taux" not in low:
        return "expected DZD/taux content in exchangedz page"
    return None


def _validate_coursdevise(text: str) -> Optional[str]:
    if not text.strip():
        return "empty response body"
    idx = text.find("window.CD_DATA")
    if idx < 0:
        return "expected window.CD_DATA payload"
    brace = text.find("{", idx)
    if brace < 0:
        return "CD_DATA payload missing JSON object"
    try:
        data, _ = json.JSONDecoder().raw_decode(text[brace:])
    except json.JSONDecodeError as exc:
        return f"invalid CD_DATA JSON: {exc}"
    if not isinstance(data, dict) or not isinstance(data.get("devises"), list):
        return "expected devises list in CD_DATA payload"
    return None


def _validate_eurodz(text: str) -> Optional[str]:
    if not text.strip():
        return "empty response body"
    try:
        json.loads(text)
    except json.JSONDecodeError as exc:
        return f"invalid JSON: {exc}"
    return None


def _validate_world(text: str) -> Optional[str]:
    if not text.strip():
        return "empty response body"
    try:
        data = json.loads(text)
    except json.JSONDecodeError as exc:
        return f"invalid JSON: {exc}"
    usd = data.get("usd") if isinstance(data, dict) else None
    if not isinstance(usd, dict) or "eur" not in usd:
        return "expected usd.eur cross-rate in currency-api payload"
    return None


def _validate_binance(text: str) -> Optional[str]:
    if not text.strip():
        return "empty response body"
    try:
        data = json.loads(text)
    except json.JSONDecodeError as exc:
        return f"invalid JSON: {exc}"
    if not isinstance(data, dict) or not isinstance(data.get("data"), list):
        return "expected Binance P2P data list"
    return None


def endpoints() -> List[Endpoint]:
    return [
        Endpoint("exchangedz", "hub", f"{EXDZ_BASE}/taux", validator=_validate_exchangedz),
        Endpoint("exchangedz", "eur", f"{EXDZ_BASE}/taux/eur-vers-dzd", validator=_validate_exchangedz),
        Endpoint("exchangedz", "gold", f"{EXDZ_BASE}/or", validator=_validate_exchangedz),
        Endpoint("coursdevise", "rates", "https://coursdevise.com/assets/rates.js", validator=_validate_coursdevise),
        Endpoint("eurodz", "data", "https://eurodz.com/data.json", validator=_validate_eurodz),
        Endpoint(
            "world_cross",
            "currency-api",
            "https://cdn.jsdelivr.net/npm/@fawazahmed0/currency-api@latest/v1/currencies/usd.min.json",
            validator=_validate_world,
        ),
        Endpoint(
            "binance_p2p",
            "buy",
            BINANCE_URL,
            method="POST",
            body=_binance_body("BUY"),
            validator=_validate_binance,
        ),
        Endpoint(
            "binance_p2p",
            "sell",
            BINANCE_URL,
            method="POST",
            body=_binance_body("SELL"),
            validator=_validate_binance,
        ),
    ]


def probe(endpoint: Endpoint, timeout: float) -> dict:
    headers = {
        "User-Agent": USER_AGENT,
        "Accept": "application/json, text/javascript, text/html;q=0.9, */*;q=0.8",
    }
    data = None
    if endpoint.method == "POST":
        headers["Content-Type"] = "application/json"
        data = endpoint.body
    request = urllib.request.Request(
        endpoint.url, data=data, headers=headers, method=endpoint.method
    )
    started = time.monotonic()
    result = {
        "source": endpoint.source,
        "name": endpoint.name,
        "url": endpoint.url,
        "method": endpoint.method,
        "ok": False,
        "status": None,
        "bytes": 0,
        "elapsed_ms": 0,
        "error": "",
    }
    try:
        with urllib.request.urlopen(request, timeout=timeout) as response:
            raw = response.read()
            result["status"] = response.status
            result["bytes"] = len(raw)
            text = raw.decode("utf-8", errors="replace")
            if response.status != 200:
                result["error"] = f"unexpected HTTP status {response.status}"
            elif endpoint.validator is not None:
                problem = endpoint.validator(text)
                if problem:
                    result["error"] = problem
                else:
                    result["ok"] = True
            else:
                result["ok"] = True
    except urllib.error.HTTPError as exc:
        result["status"] = exc.code
        result["error"] = f"HTTP {exc.code}: {exc.reason}"
    except urllib.error.URLError as exc:
        result["error"] = f"network error: {exc.reason}"
    except TimeoutError:
        result["error"] = f"timed out after {timeout:g}s"
    except Exception as exc:  # noqa: BLE001 - report anything instead of crashing
        result["error"] = f"{type(exc).__name__}: {exc}"
    finally:
        result["elapsed_ms"] = int((time.monotonic() - started) * 1000)
    return result


def main(argv: Optional[List[str]] = None) -> int:
    parser = argparse.ArgumentParser(
        description="Live HTTPS smoke test for DZ Rate upstream sources (not part of offline tests)."
    )
    parser.add_argument(
        "--source",
        action="append",
        choices=["all", "exchangedz", "coursdevise", "eurodz", "world_cross", "binance_p2p"],
        default=None,
        help="Limit to a source (repeatable). Default: all endpoints.",
    )
    parser.add_argument("--timeout", type=float, default=15.0, help="Per-request timeout in seconds (default 15).")
    parser.add_argument("--json", action="store_true", help="Emit machine-readable JSON.")
    args = parser.parse_args(argv)

    selected = {s for s in (args.source or ["all"]) if s != "all"}
    targets = [ep for ep in endpoints() if not selected or ep.source in selected]
    results = [probe(ep, args.timeout) for ep in targets]

    if args.json:
        print(json.dumps({"ok": all(r["ok"] for r in results), "results": results}, indent=2))
    else:
        width = max(len(f"{r['source']}/{r['name']}") for r in results)
        for r in results:
            label = f"{r['source']}/{r['name']}".ljust(width)
            status = "OK " if r["ok"] else "ERR"
            detail = (
                f"{r['status']} {r['bytes']}B {r['elapsed_ms']}ms"
                if r["status"] is not None
                else f"{r['elapsed_ms']}ms"
            )
            line = f"[{status}] {label}  {detail}"
            if r["error"]:
                line += f"  — {r['error']}"
            print(line)
        failed = sum(1 for r in results if not r["ok"])
        print(f"{len(results) - failed}/{len(results)} endpoints healthy")
    return 0 if all(r["ok"] for r in results) else 1


if __name__ == "__main__":
    sys.exit(main())
