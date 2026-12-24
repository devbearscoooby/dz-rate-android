# Data sources, attribution & licensing — Android app

DZ Rate is an informational Algeria exchange-rate and gold tracker. It stores
locally fetched observations for personal, informational use. The public seed
bundles only the two curated sources documented below (MIT-licensed EUR/DZD
dataset + CC BY-NC 4.0 BDA official history); it is not a redistribution of the
runtime/scraped sources. Runtime databases, fetched pages, backups and exports
stay in app-private storage (or git-ignored local files).

## Source-by-source status

| Source | Used for | Access method | Terms / license status | Redistribution |
| --- | --- | --- | --- | --- |
| [exchangedz.com](https://www.exchangedz.com/fr/taux) | Primary current rates, embedded ~90-day history, gold history | Normal daily fetch of public hub/currency/gold pages by the app; no bulk archive crawl | `robots.txt` / site terms prohibit bulk scraping and AI crawling; full historical archive is offered through a **licensed API**: <https://www.exchangedz.com/developers/api> | Do **not** redistribute. Attribute exchangedz.com; obtain a license for bulk/full-history use. |
| [coursdevise.com](https://coursdevise.com/en/) | Fallback / cross-check, 14-day gold history | Public `assets/rates.js` | `robots.txt` allows crawling; no explicit data license published on the file; treat as all rights reserved | Local informational use only; do **not** redistribute. Attribute coursdevise.com. |
| [eurodz.com](https://eurodz.com/data.json) | Runtime EUR parallel + official history since 2016; USD/GBP parallel history from 2026-05-31 | Fetched from public `/data.json` as backfill during sync; optional local recovery can import a saved snapshot | No explicit data license published; treat as all rights reserved | Runtime/local informational use only; do **not** redistribute or commit imported rows. Attribute eurodz.com. |
| [EUR/DZD open dataset (Kaggle)](https://www.kaggle.com/datasets/kadouciabdelhak/eurdzd-black-market-rate-time-series) | **Bundled seed:** daily EUR/DZD parallel + official rates 2016-01-01 → 2026-03-20 (source noted by author: EuroDZD) | Local CSV imported once via `scripts/recover_history.py --eurdzd-mit`; stored as source `eurdzd_mit` | **MIT license** (Kadouci Abdelhak) — retain copyright + license notice (see `THIRD_PARTY_NOTICES.md`); attribute the dataset and EuroDZD | Allowed under MIT with notice/attribution. |
| [dzforex archive (Kaggle)](https://www.kaggle.com/datasets/berchichebelkacem/algeria-official-and-black-market-exchange-rates) | Optional local recovery only: archived 2020-05-10 → 2024-02-02 parallel rates for all tracked currencies + official USD/EUR | Local CSV imported via `scripts/recover_history.py --dzforex` into a git-ignored local DB; **not bundled** | Uploader states **License: Unknown**; treat as all rights reserved | **Do not redistribute/extract.** Never commit the CSV or an imported DB. |
| [AllRatesToday BDA history](https://allratestoday.com/central-bank-rates-api/bda/) | **Bundled seed:** Bank of Algeria official reference rates 2016-01-04 → 2026-11-20 for all 18 BDA-published currencies (EUR, USD, GBP, CAD, AED, SAR, TND, CHF, CNY, DKK, JPY, KWD, LYD, MAD, MRU, NOK, SEK, XDR; TRY is not in this feed); official only | CSV files `data/bda/history/<year>.csv` from GitHub commit `c80aa6b675` of `AllRates-Today/central-bank-exchange-rates`; imported via `scripts/recover_history.py --bda` | **CC BY-NC 4.0** — non-commercial use only, attribution required: “Official central bank rates via AllRatesToday, https://allratestoday.com”; commercial use needs a licence from AllRatesToday | Allowed only with attribution and non-commercial terms; do not relicense. |
| [fawazahmed0/currency-api](https://github.com/fawazahmed0/exchange-api) (CC0 1.0, via jsDelivr CDN) | Runtime derived cross-rates for 140 world currencies not published by the Bank of Algeria: `DZD per 1 unit = BoA official USD/DZD ÷ USD cross-rate`; stored separately as source `world_cross`, `asset_type="official_fx"` | Public JSON `@fawazahmed0/currency-api@latest/v1/currencies/usd.min.json`, fetched during sync only | **CC0 1.0 Universal** (public domain dedication) | Runtime/local informational use only; never bundled in the seed. Derived rows are labelled official-equivalent estimates, **not Bank of Algeria publications**, and never overwrite direct BDA values. `CLF`, `FOK`, `KID` are excluded because the feed cannot supply them. |
| [Binance P2P public API](https://p2p.binance.com/) | Runtime USDT/DZD median buy/sell advert quotes (crypto section and history); not bundled | Public `bapi/c2c/v2/friendly/c2c/adv/search` POST endpoint for BUY/SELL ads, fetched during sync | Binance public API terms apply; no explicit open data license published; treat as all rights reserved | Runtime/local informational use only; do **not** redistribute or commit fetched rows. Attribute Binance P2P. |
| RedotPay (derived estimate) | Display-only estimated DZD cost of a RedotPay USD balance | **No RedotPay endpoint or quote is fetched**; derived locally from the Binance P2P USDT buy price at 1 USD ≈ 1 USDT, card fees excluded | Unaffiliated estimate; RedotPay name/trademark belongs to its owner | Label clearly as an estimate; not a RedotPay quote and not investment advice. |
| Banque d'Algérie official rates | Official comparison column | Republished by the sources above | Public official publications; attribution to Banque d'Algérie | Attribute Banque d'Algérie. |

Source preference when several sources contain the same observation:
`exchangedz > eurodz > eurdzd_mit > bda > dzforex > coursdevise > world_cross > binance_p2p`.
`world_cross` ranks below direct official sources (`bda`, `eurdzd_mit`) so
derived values never override directly published official rates.

## Bundled offline seed

`app/src/main/assets/rates-seed.db` is a curated offline seed copied into
app-private storage on first launch so history is available offline. It has
52,470 rows from exactly two sources:

- **EUR/DZD open dataset (MIT)** — 3,732 EUR parallel rows and 3,728 EUR
  official rows, `2016-01-01` → `2026-03-20` (source `eurdzd_mit`). The dataset
  author credits EuroDZD; the MIT notice and attribution are in
  `THIRD_PARTY_NOTICES.md`.
- **BDA official history (CC BY-NC 4.0)** — 45,010 official reference rows for
  all 18 BDA-published currencies (EUR, USD, GBP, CAD, AED, SAR, TND, CHF, CNY,
  DKK, JPY, KWD, LYD, MAD, MRU, NOK, SEK, XDR), `2016-01-04` → `2026-11-20`
  (source `bda`; TRY is not published in this feed). Attribution: “Official
  central bank rates via AllRatesToday, https://allratestoday.com”.
  **Non-commercial use only**; if this app/repo becomes commercial,
  remove/replace these rows or obtain a licence from AllRatesToday.

The seed is append-only and leaves real gaps empty (no interpolation or
carry-forward). Other history — non-EUR parallel rates, gold history, derived
world cross-rates, later dates and optional local sources — is fetched at
runtime or kept local-only. No seed rows were added for world currencies.
Runtime/local databases (`data/`, `backups/`, `*.db-wal`) remain git-ignored.

## Rules followed in this repo

- Fetch only public endpoints at a polite interval; do **not** scrape EXDZ's full
  archive or bypass its API licensing.
- Keep visible attribution in `README.md`, `ATTRIBUTION.md`, `Settings` in the
  app and export/share summaries.
- Keep downloaded data local: `.gitignore` excludes runtime SQLite databases,
  backups, lock files, Gradle/SDK generated files and local archive CSVs. Only
  the curated, documented seed DB (`app/src/main/assets/rates-seed.db`) is
  tracked; never add other `.db` files or raw third-party archives.
- Source bounds, validation and append-only observation history follow the
  same rules across the Android app and the data-maintenance scripts.

## Third-party components

- **Plus Jakarta Sans** — SIL Open Font License 1.1
  (`app/src/main/assets/fonts/LICENSE-PlusJakartaSans-OFL.txt`).
- **Material Symbols Rounded** — Apache License 2.0.
- **EUR/DZD open dataset** by Kadouci Abdelhak — MIT license; see
  `THIRD_PARTY_NOTICES.md` (seed rows only; source credited to EuroDZD).
- **Bank of Algeria rates via AllRatesToday** — CC BY-NC 4.0; see
  `THIRD_PARTY_NOTICES.md` and required attribution above.
- Native Kotlin implementation built directly on the Android SDK (Views,
  custom Canvas charts and `SQLiteDatabase`).
