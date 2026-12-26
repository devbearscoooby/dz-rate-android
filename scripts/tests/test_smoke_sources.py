import contextlib
import io
import json
import os
import sys
import unittest
from unittest import mock

SCRIPTS = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
if SCRIPTS not in sys.path:
    sys.path.insert(0, SCRIPTS)

import smoke_sources  # noqa: E402


class SmokeSourcesOfflineTest(unittest.TestCase):
    """Validates the live smoke script offline; never performs network I/O."""

    def test_endpoint_catalog_and_share_contract(self):
        endpoints = smoke_sources.endpoints()
        sources = {ep.source for ep in endpoints}
        self.assertEqual(
            sources,
            {"exchangedz", "coursdevise", "eurodz", "world_cross", "binance_p2p"},
        )
        for ep in endpoints:
            self.assertTrue(ep.url.startswith("https://"), ep.url)
            self.assertIsNotNone(ep.validator)
        binance = [ep for ep in endpoints if ep.source == "binance_p2p"]
        self.assertEqual({ep.name for ep in binance}, {"buy", "sell"})
        for ep in binance:
            self.assertEqual(ep.method, "POST")
            body = json.loads(ep.body.decode("utf-8"))
            self.assertEqual(body["fiat"], "DZD")
            self.assertEqual(body["asset"], "USDT")
            self.assertEqual(body["rows"], 20)
        self.assertEqual(
            json.loads(binance[0].body)["tradeType"],
            "BUY" if binance[0].name == "buy" else "SELL",
        )

    def test_validators_reject_broken_payloads(self):
        self.assertIsNotNone(smoke_sources._validate_exchangedz(""))
        self.assertIsNotNone(smoke_sources._validate_exchangedz("<html>maintenance</html>"))
        self.assertIsNone(smoke_sources._validate_exchangedz("<html>taux DZD</html>"))

        self.assertIsNotNone(smoke_sources._validate_coursdevise("empty"))
        self.assertIsNotNone(smoke_sources._validate_coursdevise('{"EUR": 275} DZD'))
        self.assertIsNotNone(
            smoke_sources._validate_coursdevise('window.CD_DATA = {"devises":{}};')
        )
        self.assertIsNotNone(
            smoke_sources._validate_coursdevise("window.CD_DATA = {broken};")
        )
        self.assertIsNone(
            smoke_sources._validate_coursdevise(
                '/* day */\nwindow.CD_DATA = {"devises":[{"code":"EUR"}]};\n'
            )
        )

        self.assertIsNotNone(smoke_sources._validate_eurodz("not json"))
        self.assertIsNone(smoke_sources._validate_eurodz("[]"))

        self.assertIsNotNone(smoke_sources._validate_world('{"usd":{"gbp":1}}'))
        self.assertIsNotNone(smoke_sources._validate_world("nope"))
        self.assertIsNone(smoke_sources._validate_world('{"usd":{"eur":0.9}}'))

        self.assertIsNotNone(smoke_sources._validate_binance('{"data":{}}'))
        self.assertIsNotNone(smoke_sources._validate_binance("{bad"))
        self.assertIsNone(smoke_sources._validate_binance('{"data":[]}'))

    def test_main_filters_sources_and_returns_status_without_network(self):
        calls = []

        def fake_probe(ep, timeout):
            calls.append((ep.source, ep.name, timeout))
            return {
                "source": ep.source,
                "name": ep.name,
                "url": ep.url,
                "method": ep.method,
                "ok": ep.source != "eurodz",
                "status": 200,
                "bytes": 10,
                "elapsed_ms": 1,
                "error": "" if ep.source != "eurodz" else "boom",
            }

        with mock.patch.object(smoke_sources, "probe", side_effect=fake_probe):
            out = io.StringIO()
            with contextlib.redirect_stdout(out):
                code = smoke_sources.main(["--source", "exchangedz", "--timeout", "3"])
            self.assertEqual(code, 0)
            self.assertTrue(calls)
            self.assertTrue(all(c[0] == "exchangedz" for c in calls))
            self.assertTrue(all(c[2] == 3.0 for c in calls))
            self.assertIn("endpoints healthy", out.getvalue())

            calls.clear()
            out = io.StringIO()
            with contextlib.redirect_stdout(out):
                code = smoke_sources.main(["--json"])
            self.assertEqual(code, 1)
            data = json.loads(out.getvalue())
            self.assertFalse(data["ok"])
            failed = [r for r in data["results"] if not r["ok"]]
            self.assertEqual({r["source"] for r in failed}, {"eurodz"})


if __name__ == "__main__":
    unittest.main()
