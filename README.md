# EMA34 Options Lab — Android Online Backtesting App

An Android research app for NIFTY and SENSEX options. It uses your Upstox Plus access token to discover expired option expiries and contracts automatically, download historical underlying and option candles, and run the existing EMA34 dual-timeframe backtest. It does not place broker orders.

## What changed in the Upstox Plus workflow

1. Save your Upstox access token in **Settings**. The token is encrypted locally using Android Keystore AES-GCM.
2. Choose NIFTY or SENSEX at the top of the app.
3. Open **Data** and tap **Discover Available Expiries**.
4. Select an expiry and tap **Load CE / PE Strikes**.
5. Select the desired option contract from the discovered contract list.
6. Set the backtest date range and tap **Download Data for Backtest**.
7. Open **Backtest** and run the simulation.

No spot instrument key, option instrument key, strike key or manual CSV is required in the normal online workflow. The app maps NIFTY to `NSE_INDEX|Nifty 50` and SENSEX to `BSE_INDEX|SENSEX`, then asks Upstox for the expired contract keys.

## Data retrieved

- Expired option contract metadata: trading symbol, expiry, strike, CE/PE, lot size and Upstox instrument key.
- Expired option historical candles: OHLC, volume and open interest.
- Underlying index historical candles for the same date range.
- Downloaded candles are stored privately on the device and restored on next launch. Open interest is preserved in the local dataset and carried forward as the final value when candles are aggregated.

The expiry and contract discovery calls use Upstox Plus expired-instruments APIs. The option history call uses the expired historical-candle endpoint. Underlying candles use Upstox Historical Candle V3 in one-month request chunks.

## Important Upstox data availability notes

- Upstox documents the expired-expiry endpoint as returning available weekly and monthly expiries covering **up to six months of historical expiries**. The app can only display what Upstox returns for your account and underlying.
- Expired option candle availability and date limits are controlled by Upstox. If the provider rejects a date range or contract, the app displays the API error; it does not synthesize or fill missing option history.
- Upstox Plus is required for expired-instrument endpoints. A valid, unexpired access token is also required.
- Upstox's standard Historical Candle V3 documentation specifies a one-month maximum retrieval window for minute intervals; the app splits underlying history into monthly chunks.

## Strategy currently encoded

- 5m CE regime: close above EMA34 High, both EMA34 channel bands rising, and close above VWAP.
- 5m PE regime: close below EMA34 Low, both bands falling, and close below VWAP.
- 3m CE confirmation: pullback touches EMA34 High and closes back above it.
- 3m PE confirmation: pullback touches EMA34 Low and closes back below it.
- 3m option confirmation: premium closes above its EMA34 High, prior option candle high and prior close.
- Entry window: from 09:45; no new entries 12:00–13:30; last entry 14:45.
- Default assumptions: NIFTY lot size 75, one lot, ₹20 brokerage per order, 0.5 premium points slippage per side, ₹2,000 risk budget and ₹4,000 daily loss cap.

## Limitations

This is an **online historical research/backtesting app**, not a live trading terminal. It does not stream live prices, place orders, or manage paper/live positions. The backtest is OHLC bar-based and does not model bid/ask spread, partial fills, latency, exchange price bands, or every statutory charge. If both stop and target are touched in one candle, the engine uses the conservative stop-first assumption. Validate results before making trading decisions.

OAuth authorization-code exchange and refresh are not embedded in the Android app because the client secret must remain on a trusted server. Paste the short-lived access token generated through your Upstox app; renew it when it expires. Never paste your client secret into the app.

## App icon

The app now includes a custom adaptive launcher icon: navy background with blue/green candlesticks and a rising trend line.

## Build

- Android Studio with JDK 17
- Android SDK 35
- Run tests: `gradle :app:testDebugUnitTest`
- Build debug APK: `gradle :app:assembleDebug`

GitHub Actions runs unit tests and builds a debug APK on pushes and pull requests to `main`.
