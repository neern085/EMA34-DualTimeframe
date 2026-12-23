# EMA34 Dual-Timeframe Android Research App

This repository is an Android research application for studying the EMA34 dual-timeframe NIFTY/SENSEX options setup. It now includes an offline dashboard, CSV historical-data import, indicator calculations and an initial event-driven backtest workflow. It is **not yet a live broker-connected trading terminal**.

## Implemented

- Jetpack Compose dashboard with NIFTY/SENSEX market selection and Dashboard / Backtest / Data tabs.
- CSV import from Android document picker.
- OHLCV validation, 1m-to-3m/5m aggregation, EMA34 High/Low and session VWAP calculations.
- Backtest rule checks: 5m trend regime, 3m pullback reclaim/rejection, and option-premium breakout confirmation.
- One active position at a time, 10 premium-point maximum structural stop, 1R target, ₹4,000 default daily loss cap, two consecutive loss halt, entry time window, 15:15 square-off.
- Brokerage and configurable slippage estimates; trade log, net P&L, win rate, profit factor and peak-to-trough drawdown.
- JUnit tests for EMA, candle aggregation, CSV parsing and OHLC validation. CI runs tests before building the debug APK.

## CSV format

One CSV per backtest. It must contain the underlying index candles and **one option contract only** (do not combine strikes, expiries or CE/PE contracts in the same file).

Required columns:

```csv
timestamp,open,high,low,close,volume,side,symbol,option_type,strike,expiry
2026-12-23 09:15:00,26000,26010,25990,26005,1200,UNDERLYING,NIFTY,,,
2026-12-23 09:15:00,120,124,118,122,350,OPTION,NIFTY,CE,26000,2026-12-24
```

- Timestamps are interpreted as IST local time. Supported examples: `yyyy-MM-dd HH:mm:ss` and `yyyy-MM-dd HH:mm`.
- `side` is `UNDERLYING` for spot/index data and `OPTION` for the selected option contract.
- Import 1-minute candles with aligned timestamps for both underlying and option.
- Use completed candles only. Ensure the option candles correspond to the contract and expiry being tested.
- Upstox V3 historical candle download for one underlying instrument and one option contract per sync. Date ranges are split into monthly requests for 1-minute candles. Imported API data is stored locally as CSV and restored on launch.
- Upstox access token is encrypted at rest with Android Keystore. The user supplies a short-lived token; OAuth authorization-code exchange and token renewal are not embedded in the Android app because the client secret must remain on a trusted server.

## Strategy definition currently encoded

- 5m CE regime: close above EMA34 High, both EMA34 channel bands rising, and close above VWAP.
- 5m PE regime: close below EMA34 Low, both bands falling, and close below VWAP.
- 3m CE confirmation: pullback touches EMA34 High and closes back above it.
- 3m PE confirmation: pullback touches EMA34 Low and closes back below it.
- 3m option confirmation: premium closes above its EMA34 High, prior option candle high and prior close.
- Entry window: from 09:45; no new entries 12:00–13:30; last entry 14:45.
- Default backtest assumptions: NIFTY lot size 75, one lot, ₹20 brokerage per order, 0.5 premium points slippage per side, ₹2,000 risk budget and ₹4,000 daily loss cap.


## Upstox historical sync setup

1. Create/register your own application in the Upstox Developer Console and complete its OAuth login flow to obtain an access token. The OAuth code-to-token exchange must be performed by a trusted server; do not put your API secret in the Android app.
2. In the app's Settings tab, paste the short-lived access token and save it. It is encrypted using an Android Keystore AES-GCM key.
3. Enter the exact Upstox instrument key for the index/underlying and the exact instrument key for one option contract. Also enter symbol, CE/PE, strike, expiry and date range.
4. Save the settings, open Data, and select **Sync from Upstox**. The app fetches 1-minute historical candles for the underlying and option, then stores the result locally.
5. Re-authenticate and replace the token when it expires. A failed request will show the Upstox HTTP/API error in the Data tab.

Upstox V3 historical candle documentation: https://upstox.com/developer/api-documentation/v3/get-historical-candle-data/ . One-minute historical requests have a one-month retrieval window, so the app splits longer date ranges into sequential monthly chunks. Exact historical availability for a particular expired option depends on Upstox instrument support and the instrument key supplied.

## Important limitations — do not mistake this for live trading software

The current backtest is a **bar-based research approximation**, not a tick-by-tick execution simulator. It does not yet model bid/ask spread, partial fills, latency, exchange circuit/price bands, actual taxes/charges, dynamic option selection, delta filtering, expiry-specific contract discovery, or all intrabar order sequencing. The current app does not yet implement Upstox OAuth authorization-code exchange/token refresh, automatic instrument-master discovery, live market streaming, persistent relational database/cache, live signal streaming, paper-trading order lifecycle, or broker order placement. The +1R/+1.5R live trailing logic is not yet fully implemented as an order-management state machine.

Do not place trades from this build. Backtest results are only as reliable as the supplied timestamp-aligned data and assumptions. Validate the engine independently before using it for decisions.

## Build

- Android Studio with JDK 17
- Android SDK 35
- Run tests: `gradle :app:testDebugUnitTest`
- Build debug APK: `gradle :app:assembleDebug`

GitHub Actions runs tests and builds the debug APK on pushes and pull requests to `main`.
