# Third-party and app license notices

The Android app source code in this repository is released under the MIT
License (see `LICENSE`). That code license does not relicense bundled data or
third-party assets, which remain under the terms listed below.

`app/src/main/assets/rates-seed.db` is a curated offline seed built only from
the two sources below. Runtime-sync sources (including the CC0 world cross-rate
feed) and optional local imports are not part of the public seed.

## EUR/DZD open dataset (MIT)

- **Dataset:** [EUR/DZD official & black-market exchange rates](https://www.kaggle.com/datasets/kadouciabdelhak/eurdzd-black-market-rate-time-series)
- **Author / uploader:** Kadouci Abdelhak
- **License declared on Kaggle:** MIT
- **Source noted by the dataset author:** [EuroDZD](https://eurodz.com/)
- **Used for:** daily EUR/DZD parallel buy/sell and official buy/sell rates,
  `2016-01-01` → `2026-03-20`, stored in the seed as source `eurdzd_mit`.
- **Bundled rows:** 3,732 parallel observations and 3,728 official observations.

Please retain the attribution above and the MIT notice below when copying or
redistributing substantial portions of this dataset.

```text
MIT License

Copyright (c) Kadouci Abdelhak

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
```

## Bank of Algeria official rates via AllRatesToday (CC BY-NC 4.0)

- **Dataset:** [AllRates-Today/central-bank-exchange-rates](https://github.com/AllRates-Today/central-bank-exchange-rates)
  at commit `c80aa6b675`, Bank of Algeria (`bda`) yearly history CSV files.
- **Used for:** official Bank of Algeria reference rates vs DZD for all 18
  currencies published in the BDA feed: `EUR, USD, GBP, CAD, AED, SAR, TND,
  CHF, CNY, DKK, JPY, KWD, LYD, MAD, MRU, NOK, SEK, XDR` (`2016-01-04` →
  `2026-11-20`; TRY is not published in this BDA feed), stored in the seed as
  source `bda`.
- **Bundled rows:** 45,010 official reference observations.
- **License:** [Creative Commons Attribution-NonCommercial 4.0 International](https://creativecommons.org/licenses/by-nc/4.0/)
  (CC BY-NC 4.0). **Non-commercial use only.** Commercial use requires a
  separate licence from AllRatesToday.
- **Required attribution:**

  > Official central bank rates via AllRatesToday, https://allratestoday.com

Do not relicense these rows under a different license. The underlying figures
are official Bank of Algeria publications; attribution to Banque d'Algérie is
also appropriate.


## fawazahmed0 currency-api (CC0 1.0) — runtime only

- **Source:** [fawazahmed0/exchange-api](https://github.com/fawazahmed0/exchange-api),
  fetched via jsDelivr from
  `https://cdn.jsdelivr.net/npm/@fawazahmed0/currency-api@latest/v1/currencies/usd.min.json`.
- **License:** CC0 1.0 Universal (public domain dedication) — no attribution
  required; credited here as a courtesy.
- **Used for:** runtime-only derived official-equivalent cross-rates for 140
  world currencies not published by the Bank of Algeria. Formula:
  `DZD per 1 unit = BoA official USD/DZD ÷ currency units per USD`, stored as
  `official_fx` / source `world_cross`. **Not bundled** in the seed database and
  never treated as a Bank of Algeria publication. `CLF`, `FOK` and `KID` are
  excluded because the feed cannot supply them.

## Fonts and icons

- **Plus Jakarta Sans** — Copyright 2020 The Plus Jakarta Sans Project Authors
  (https://github.com/tokotype/PlusJakartaSans), licensed under the SIL Open
  Font License 1.1. Full license text:
  `app/src/main/assets/fonts/LICENSE-PlusJakartaSans-OFL.txt`.
- **Material Symbols Rounded** — Copyright Google LLC
  (https://github.com/google/material-design-icons), licensed under the Apache
  License 2.0. Full license text:
  `app/src/main/assets/fonts/LICENSE-MaterialSymbols-Apache-2.0.txt`.

