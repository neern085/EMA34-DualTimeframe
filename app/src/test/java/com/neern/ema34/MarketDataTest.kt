package com.neern.ema34

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.time.LocalDateTime

class MarketDataTest {
    @Test
    fun emaUsesStandardExponentialSmoothing() {
        val values = MarketIndicators.ema(listOf(10.0, 20.0, 30.0), 3)
        assertEquals(10.0, values[0], 0.0001)
        assertEquals(15.0, values[1], 0.0001)
        assertEquals(22.5, values[2], 0.0001)
    }

    @Test
    fun aggregatesOhlcvIntoThreeMinuteBars() {
        val base = LocalDateTime.parse("2026-12-23T09:15:00")
        val candles = (0..2).map { i ->
            MarketCandle(base.plusMinutes(i.toLong()), 100.0 + i, 105.0 + i,
                99.0 + i, 104.0 + i, 10.0)
        }
        val bars = MarketIndicators.aggregate(candles, CandleInterval.THREE_MINUTE)
        assertEquals(1, bars.size)
        assertEquals(100.0, bars[0].open, 0.0001)
        assertEquals(107.0, bars[0].high, 0.0001)
        assertEquals(99.0, bars[0].low, 0.0001)
        assertEquals(106.0, bars[0].close, 0.0001)
        assertEquals(30.0, bars[0].volume, 0.0001)
    }

    @Test
    fun csvImporterReadsSpotAndOptionRows() {
        val csv = """timestamp,open,high,low,close,volume,side,symbol,option_type,strike,expiry
2026-12-23 09:15:00,26000,26010,25990,26005,1200,UNDERLYING,NIFTY,,,,
2026-12-23 09:15:00,120,124,118,122,350,OPTION,NIFTY,CE,26000,2026-12-24
"""
        val result = CsvMarketData.read(ByteArrayInputStream(csv.toByteArray()))
        assertTrue(result.isSuccessful)
        assertEquals(2, result.candles.size)
        assertEquals(InstrumentSide.OPTION, result.candles[1].side)
        assertEquals("CE", result.candles[1].optionType)
        assertEquals(26000.0, result.candles[1].strike!!, 0.0001)
    }

    @Test
    fun rejectsInconsistentOhlc() {
        val result = runCatching {
            MarketCandle(LocalDateTime.now(), 100.0, 99.0, 95.0, 98.0, 10.0)
        }
        assertTrue(result.isFailure)
    }
}
