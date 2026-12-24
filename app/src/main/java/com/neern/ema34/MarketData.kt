package com.neern.ema34

import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

enum class InstrumentSide { UNDERLYING, OPTION }
enum class CandleInterval(val minutes: Int) { ONE_MINUTE(1), THREE_MINUTE(3), FIVE_MINUTE(5) }

data class MarketCandle(
    val time: LocalDateTime,
    val open: Double,
    val high: Double,
    val low: Double,
    val close: Double,
    val volume: Double,
    val side: InstrumentSide = InstrumentSide.UNDERLYING,
    val symbol: String = "",
    val optionType: String = "",
    val strike: Double? = null,
    val expiry: String = "",
    val openInterest: Double? = null
) {
    init {
        require(high >= low) { "Candle high must be >= low" }
        require(high >= maxOf(open, close) && low <= minOf(open, close)) { "OHLC values are inconsistent" }
        require(volume >= 0.0) { "Volume cannot be negative" }
        require(open.isFinite() && high.isFinite() && low.isFinite() && close.isFinite() && volume.isFinite()) {
            "Candle values must be finite"
        }
    }
}

data class IndicatorCandle(
    val candle: MarketCandle,
    val emaHigh: Double,
    val emaLow: Double,
    val vwap: Double? // null when the session has no traded volume (index candles)
)

object MarketIndicators {
    fun ema(values: List<Double>, period: Int): List<Double> {
        require(period > 0)
        if (values.isEmpty()) return emptyList()
        val alpha = 2.0 / (period + 1.0)
        val result = ArrayList<Double>(values.size)
        var current = values.first()
        result += current
        for (i in 1 until values.size) {
            current = values[i] * alpha + current * (1.0 - alpha)
            result += current
        }
        return result
    }

    fun enrich(candles: List<MarketCandle>, period: Int = 34): List<IndicatorCandle> {
        if (candles.isEmpty()) return emptyList()
        val sorted = candles.sortedBy { it.time }
        val highs = ema(sorted.map { it.high }, period)
        val lows = ema(sorted.map { it.low }, period)
        var cumulativePv = 0.0
        var cumulativeVolume = 0.0
        var currentDate = sorted.first().time.toLocalDate()
        return sorted.mapIndexed { index, candle ->
            if (candle.time.toLocalDate() != currentDate) {
                currentDate = candle.time.toLocalDate()
                cumulativePv = 0.0
                cumulativeVolume = 0.0
            }
            val typical = (candle.high + candle.low + candle.close) / 3.0
            cumulativePv += typical * candle.volume
            cumulativeVolume += candle.volume
            IndicatorCandle(candle, highs[index], lows[index],
                if (cumulativeVolume > 0.0) cumulativePv / cumulativeVolume else null)
        }
    }

    fun aggregate(candles: List<MarketCandle>, interval: CandleInterval): List<MarketCandle> {
        if (candles.isEmpty()) return emptyList()
        val sorted = candles.sortedBy { it.time }
        return sorted.groupBy { candle ->
            val minute = candle.time.hour * 60 + candle.time.minute
            val bucket = minute / interval.minutes * interval.minutes
            candle.time.toLocalDate().atStartOfDay().plusMinutes(bucket.toLong())
        }.toSortedMap().map { (time, group) ->
            val ordered = group.sortedBy { it.time }
            MarketCandle(
                time = time,
                open = ordered.first().open,
                high = ordered.maxOf { it.high },
                low = ordered.minOf { it.low },
                close = ordered.last().close,
                volume = ordered.sumOf { it.volume },
                side = ordered.first().side,
                symbol = ordered.first().symbol,
                optionType = ordered.first().optionType,
                strike = ordered.first().strike,
                expiry = ordered.first().expiry,
                openInterest = ordered.last().openInterest
            )
        }
    }
}

object MarketTime {
    val formatter: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
    fun parse(value: String): LocalDateTime {
        val cleaned = value.trim().replace('T', ' ').removeSuffix("+05:30").removeSuffix("+0530")
        return try { LocalDateTime.parse(cleaned, formatter) }
        catch (_: Exception) { LocalDateTime.parse(cleaned, DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")) }
    }
}
