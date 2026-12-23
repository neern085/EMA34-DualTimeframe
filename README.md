# EMA34 Dual-Timeframe

Android research starter for the EMA34 dual-timeframe options strategy.

## Strategy outline

- **5-minute underlying regime:** CE only when close is above EMA34 High, both EMA34 channel bands are rising, and price is above VWAP. PE is the inverse below EMA34 Low with both bands falling and price below VWAP.
- **3-minute underlying confirmation:** pullback and reclaim for CE; pullback and rejection for PE.
- **3-minute option confirmation:** premium closes above its own EMA34 High and previous premium high.
- **Contract preference:** ATM or one strike ITM; target delta range 0.45–0.65.
- **Risk framework:** structural premium stop capped at 10 points; move to cost at +1R; trail after +1.5R; one position at a time; no averaging; daily loss cap 2R; stop after two consecutive losses; square-off by 15:15 IST.

## Entry window

Entries from 09:45 IST. No new entries from 12:00–13:30. No new entries after 14:45.

## Build

Open this project in Android Studio (Hedgehog or newer), use JDK 17, install Android SDK 35, then run the app configuration or execute:

```bash
gradle :app:assembleDebug
```

GitHub Actions also attempts a debug build on pushes and pull requests to `main`.

## Current scope and limitations

This is a **starter research app**, not a production trading terminal. It currently contains a basic Compose dashboard and a deterministic strategy rule evaluator. It does not include Upstox OAuth, token refresh, instrument master mapping, live market data, expired-options historical data retrieval, a complete event-driven backtester, CSV import/export, order placement, or automated position management.

Do not use it to place trades. Validate the rules against timestamp-aligned historical data, realistic spreads, brokerage, taxes and slippage before considering paper trading or live deployment. The strategy rules are research hypotheses and have not been validated by this repository.
