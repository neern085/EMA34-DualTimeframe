package com.neern.ema34

import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class BacktestFixesTest {
    private val start = LocalDateTime.parse("2026-12-23T09:15:00")

    /** Synthetic test fixture: steady uptrend with a dip every third minute. */
    private fun series(side: InstrumentSide, base: Double, volume: Double) = (0 until 360).map { i ->
        val c = base + i
        MarketCandle(start.plusMinutes(i.toLong()), c - 0.5, c + 0.5, c - if (i % 3 == 0) 80.0 else 1.0, c,
            volume, side, "NIFTY", if (side == InstrumentSide.OPTION) "CE" else "")
    }

    @Test
    fun zeroVolumeIndexHasNoVwap() {
        assertNull(MarketIndicators.enrich(series(InstrumentSide.UNDERLYING, 26000.0, 0.0)).last().vwap)
    }

    @Test
    fun zeroVolumeIndexCanStillTradeAfterWarmUp() {
        val data = series(InstrumentSide.UNDERLYING, 26000.0, 0.0) + series(InstrumentSide.OPTION, 100.0, 100.0)
        val result = BacktestEngine.run(data, BacktestConfig(riskPerTrade = 100_000.0))
        assertTrue(result.trades.isNotEmpty())
        // 34 five-minute bars must close before the first entry.
        assertTrue(LocalDateTime.parse(result.trades.first().entryTime) >= start.plusMinutes(35 * 5L))
    }
}
