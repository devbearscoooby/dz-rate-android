<div align="center">

# 💱 DZ Rate

**Algeria's parallel-market exchange rates, official Bank of Algeria rates and gold prices — in one fast, private Android app.**

<a href="https://github.com/devbearscoooby/dz-rate-android/releases/latest"><img alt="GitHub release" src="https://img.shields.io/github/v/release/devbearscoooby/dz-rate-android?style=flat-square&label=release&color=0E5B46"></a>
<img alt="Android 7.0+" src="https://img.shields.io/badge/Android-7.0%2B-0E5B46?style=flat-square&logo=android&logoColor=white">
<img alt="Kotlin" src="https://img.shields.io/badge/Kotlin-native-7F52FF?style=flat-square&logo=kotlin&logoColor=white">
<img alt="No ads, no tracking" src="https://img.shields.io/badge/ads-none%20%C2%B7%20tracking-none-0E5B46?style=flat-square&logo=shield&logoColor=white">
<img alt="License MIT" src="https://img.shields.io/badge/license-MIT-0E5B46?style=flat-square">
<a href="https://github.com/devbearscoooby/dz-rate-android/actions/workflows/build-apk.yml"><img alt="Build Android APK" src="https://github.com/devbearscoooby/dz-rate-android/actions/workflows/build-apk.yml/badge.svg?branch=main"></a>

</div>

DZ Rate is a native Kotlin Android app for following the Algerian dinar:
Square Port-Saïd parallel buy/sell quotes, official Bank of Algeria reference
rates, and 24K / 21K / 18K gold per gram. It works offline from a bundled
history and syncs fresh public data when you want it — with **no account, no
ads, no tracking, no WebView and no third-party runtime SDKs**.

## 📲 Download & install

1. Open the [latest release](https://github.com/devbearscoooby/dz-rate-android/releases/latest) and download **`app-release.apk`**.
2. Tap the downloaded APK. If Android asks, allow **Install unknown apps** for your browser or file manager.
3. Open **DZ Rate** — the curated seed data is ready immediately; tap **Sync** to update and extend history.

**Requirements:** Android 7.0 or newer. The release APK is signed and ready to install.

## 📸 Screenshots

<table>
  <tr>
    <td align="center" width="33%">
      <a href="screenshots/market-light.png"><img src="screenshots/market-light.png" width="240" alt="Market screen with gold and currency rates"></a><br>
      <sub><b>Market</b> — parallel vs official rates, gold and daily moves.</sub>
    </td>
    <td align="center" width="33%">
      <a href="screenshots/history-light.png"><img src="screenshots/history-light.png" width="240" alt="History screen with chart and daily table"></a><br>
      <sub><b>History</b> — interactive charts and daily tables with range stats.</sub>
    </td>
    <td align="center" width="33%">
      <a href="screenshots/converter-dark.png"><img src="screenshots/converter-dark.png" width="240" alt="Converter screen with buy, sell and official conversions"></a><br>
      <sub><b>Converter</b> — convert at buy, sell, official or gold rates.</sub>
    </td>
  </tr>
  <tr>
    <td align="center" width="33%">
      <a href="screenshots/alerts-dark.png"><img src="screenshots/alerts-dark.png" width="240" alt="Alerts screen with threshold and absolute levels"></a><br>
      <sub><b>Alerts</b> — daily-move threshold and absolute price levels.</sub>
    </td>
    <td align="center" width="33%">
      <a href="screenshots/settings-light.png"><img src="screenshots/settings-light.png" width="240" alt="Settings screen with theme, notifications and data options"></a><br>
      <sub><b>Settings</b> — themes, languages, notifications and data tools.</sub>
    </td>
    <td align="center" width="33%">
      <a href="screenshots/market-dark.png"><img src="screenshots/market-dark.png" width="240" alt="Market screen in dark theme"></a><br>
      <sub><b>Dark theme</b> — light, dark or system appearance.</sub>
    </td>
  </tr>
</table>

## ✨ What you can do

- 💱 **Track the real market** — parallel buy/sell rates (Square Port-Saïd) next to official Bank of Algeria rates, with gap % and daily change for **EUR, USD, GBP, CAD, AED, SAR, TND and TRY**.
- 🌍 **More currencies** — official-only Bank of Algeria rates for **CHF, CNY, DKK, JPY, KWD, LYD, MAD, MRU, NOK, SEK and XDR**, plus clearly labelled derived official-equivalent rates for **140 more world currencies**.
- 🪙 **Follow gold** — **24K, 21K and 18K** prices per gram, with daily change.
- ⭐ **Pin favourites** — star the currencies you care about most.
- 📈 **Explore history** — **7, 30, 90, 180 days, 1 year or all-time** charts. Drag across a chart to inspect any day; compare parallel mid vs official rates; see high/low stats and a daily table. Real gaps stay visible instead of being interpolated.
- 🧮 **Convert anything** — amount in DZD at **buy, sell or official** rate, buy/sell spread and official difference. Or convert gold by weight and karat, with a DZD-budget → grams calculator.
- 🔔 **Set alerts** — daily-move threshold plus absolute above/below levels for currencies and gold. Optional **local Android notifications** when a level triggers.
- 📤 **Export & share** — save the observation table as **CSV**, copy its path, share CSV, or share a market/history summary.
- 📲 **Widget & background sync** — home-screen widget for gold and EUR/USD buy/sell rates; optional periodic sync every **6, 12 or 24 hours**.
- 🌐 **Three languages** — **English, Français and العربية** with right-to-left layout.
- 📴 **Offline first** — a curated seed database is copied on first launch, so the app is useful immediately. Updates keep the last good data intact if a sync fails.
- 🔒 **Private by design** — everything stays in app-private storage. No accounts, ads, analytics or push servers.

## 📊 Data & sources

The bundled seed contains **52,470 curated rows**:

- **EUR/DZD parallel and official history** (`2016-01-01` → `2026-03-20`) from the MIT-licensed Kadouci Abdelhak open dataset.
- **Bank of Algeria official reference history** (`2016-01-04` → `2026-11-20`) for the 18 currencies published in the BDA feed via AllRatesToday (CC BY-NC 4.0). TRY is not published in that feed.

When you sync, DZ Rate updates from public sources:

| Source | Used for |
|---|---|
| [exchangedz.com](https://www.exchangedz.com/fr/taux) | Live parallel buy/sell, official rates and gold |
| [eurodz.com](https://eurodz.com/data.json) | EUR history and USD/GBP history |
| [coursdevise.com](https://coursdevise.com/en/) | Fallback and cross-check |
| [Binance P2P](https://p2p.binance.com/) | Median USDT/DZD buy/sell quotes; RedotPay USD is a derived estimate (1 USD ≈ 1 USDT, card fees excluded) |
| [fawazahmed0/currency-api](https://github.com/fawazahmed0/exchange-api) | CC0 USD cross-rates used to derive clearly labelled official-equivalent rates for world currencies |

> ℹ️ Derived world cross-rates and the RedotPay figure are estimates, **not Bank of Algeria publications**. The app is not affiliated with RedotPay or any exchange office.

See [`ATTRIBUTION.md`](ATTRIBUTION.md) and [`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md) for full source terms and notices.

## 🛠️ Built with

DZ Rate is written in **Kotlin** directly on the **Android SDK** — plain Android Views, a custom Canvas chart, `SQLiteDatabase` and `HttpURLConnection`. No AndroidX, no Jetpack Compose, no WebView, no third-party runtime SDKs.

- **minSdk:** 24 (Android 7.0)
- **targetSdk / compileSdk:** 35
- **Toolchain:** Kotlin 2.1.20, AGP 8.11.0, Gradle 8.14.3 (pinned wrapper)
- **Release builds:** R8 minification and resource shrinking; signed APKs are published automatically on `v*` tags

### Build from source

```sh
git clone https://github.com/devbearscoooby/dz-rate-android.git
cd dz-rate-android

export JAVA_HOME=/path/to/jdk-17
export ANDROID_HOME=/path/to/android-sdk
./gradlew --no-daemon testDebugUnitTest lintDebug assembleDebug
```

The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`. Python data-tool tests can be run with:

```sh
python3 -m unittest discover -s scripts/tests -q
```

Live upstream endpoints can be checked manually (never as part of offline tests):

```sh
python3 scripts/smoke_sources.py --json
```

### Release signing

Pushing a `v*` tag runs the **Release APK** workflow, builds a signed minified APK and attaches it to the GitHub Release. Maintainers provide these repository secrets:

- `DZRATE_KEYSTORE_BASE64` — base64-encoded release keystore
- `DZRATE_KEYSTORE_PASSWORD`
- `DZRATE_KEY_ALIAS`
- `DZRATE_KEY_PASSWORD`

For local release builds, set `DZRATE_KEYSTORE_PATH`, `DZRATE_KEYSTORE_PASSWORD`, `DZRATE_KEY_ALIAS` and `DZRATE_KEY_PASSWORD`, or create a git-ignored `keystore.properties` with `storeFile`, `storePassword`, `keyAlias` and `keyPassword`.

## 🔐 Privacy & important notice

- **No account, no ads, no tracking.** Your settings, alerts and rate history live in app-private storage; Android backup and device transfer are disabled. The app only uses the network to fetch public rates. Read [`PRIVACY.md`](PRIVACY.md).
- **Informational only — not financial advice.** Parallel rates are indicative quotes from Square Port-Saïd; the informal exchange market operates outside the legal framework. Always verify with a real changer before any transaction.

## 📄 License

The **app source code** is released under the [MIT License](LICENSE). Bundled data, fonts and third-party assets remain under their own terms — including the BDA seed rows under **CC BY-NC 4.0** (non-commercial use only). See [`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md) for details.

<div align="center">
  <sub>Built with ❤️ for Algeria · If DZ Rate helps you, consider leaving a ⭐ on GitHub.</sub>
</div>
