# Privacy policy — DZ Rate for Android

DZ Rate is an offline-first, informational exchange-rate and gold tracker. It
has no user accounts, no advertising, no analytics, no crash-reporting SDK and
no third-party runtime libraries.

## Data stored on your device

The app stores its observation history (`rates.db`), settings
(`settings.json`), alert rules (`alerts.json`), local backups (`backups/`) and
optional CSV exports in app-private storage (or the app-specific external
exports folder when you export). Android cloud backup is disabled
(`android:allowBackup="false"`). No database or file is uploaded by the app.

## Network access

Network access is used only when you tap **Sync**, when the automatic
background sync you enable in Settings runs, or when you ask for a widget
refresh. The app makes HTTPS requests to these public endpoints:

- `https://www.exchangedz.com/fr/...` — parallel and gold quotes, embedded
  recent history
- `https://eurodz.com/data.json` — EUR/USD/GBP and official history
- `https://coursdevise.com/assets/rates.js` — fallback / cross-check rates
- `https://cdn.jsdelivr.net/npm/@fawazahmed0/currency-api/...` — CC0 world
  cross-rates used to derive official-equivalent estimates
- `https://p2p.binance.com/bapi/c2c/v2/friendly/c2c/adv/search` — public
  Binance P2P USDT/DZD advert prices

The app does not contact RedotPay; its displayed USD figure is a derived local
estimate. Standard HTTP request metadata (such as IP address and the app's
User-Agent header) is necessarily visible to those public providers and is
governed by their own policies. No personal information, identifiers or
usage data are sent to the developer.

## Permissions

- `INTERNET` — fetch public rates during sync.
- `POST_NOTIFICATIONS` — optional local rate-alert notifications; requested
  only when you enable alerts or send a test notification.
- `RECEIVE_BOOT_COMPLETED` — re-schedule the periodic background sync you
  enabled after the device reboots.

Cleartext HTTP traffic is disabled; all requests use HTTPS.

## Information only

DZ Rate is informational only and is not financial advice. The informal
exchange market operates outside the legal framework; verify rates with a real
changer before any transaction.
