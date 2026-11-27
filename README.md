# Portfolio Tracker

A personal Android app for tracking a Wealthsimple portfolio.

- **Portfolio:** S&P/TSX 60, S&P 500 and Nasdaq at the top (tracked through XIU, SPY and QQQ), total value, today's change, total return with or without dividends, a value chart, and every holding with its quantity, average cost, market value, return and dividends received.
- **Markets:** the indices, currencies, gold, oil, Bitcoin, bond yields, and the biggest movers among the stocks you own and watch.
- **Watchlist:** add or remove symbols, sort them, see each one's 52-week range, and set price alerts that send a notification.
- **Settings:** your SnapTrade keys, the quote source, and a diagnostics view.

## How it gets its data

| Data | Source |
|---|---|
| Quantities, average cost, dividends | Wealthsimple through **SnapTrade Personal** (free, read-only) |
| Live prices | **Twelve Data** (official, free key, U.S. only on the free plan) or **Yahoo Finance** (unofficial, no key, includes TSX) |

The app talks to SnapTrade and the quote source directly from the phone, with no server in between. Keys are saved only in the app's private storage, and backups are switched off.

## Installing on the Pixel

1. Each push to `main` makes GitHub build a new app file and publish it under **Releases**.
2. On the Pixel, open the newest release in Chrome while signed in to GitHub, then tap `Portfolio-N.apk`.
3. The first time, Android asks you to allow installs from Chrome. Allow it, then tap **Install**.
4. Every new build is signed with the same key, so it installs over the old one and keeps your settings.

## Notes

- Total return = (market value − cost basis) + dividends received. Amounts in U.S. dollars are converted to Canadian dollars at today's exchange rate.
- The chart prices today's share counts at past prices, so it shows how the market moved your current holdings. It is not the history of your account balance.
- Price alerts are checked about every 15 minutes, which is the shortest interval Android allows for background work.
- `app/app-signing.jks.b64` is the key that signs the app. Keep this repository private.
