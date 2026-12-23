package com.neern.ema34

/**
 * Deterministic EMA34 dual-timeframe rule evaluator.
 * Inputs must be completed candles. This is a research signal engine,
 * not a broker/order execution system.
 */
data class Candle(
    val open: Double,
    val high: Double,
    val low: Double,
    val close: Double,
    val vwap: Double? = null,
    val ema34High: Double,
    val ema34Low: Double,
    val previousHigh: Double? = null,
    val previousLow: Double? = null
)

enum class Direction { CE, PE, NONE }

data class Signal(
    val direction: Direction,
    val eligible: Boolean,
    val reasons: List<String>
)

object StrategyEngine {
    fun evaluate(
        fiveMinute: Candle,
        priorFiveMinute: Candle,
        threeMinute: Candle,
        premiumThreeMinute: Candle,
        premiumPrevious: Candle,
        currentTimeIst: String
    ): Signal {
        val reasons = mutableListOf<String>()

        val upperRising = fiveMinute.ema34High > priorFiveMinute.ema34High
        val lowerRising = fiveMinute.ema34Low > priorFiveMinute.ema34Low
        val upperFalling = fiveMinute.ema34High < priorFiveMinute.ema34High
        val lowerFalling = fiveMinute.ema34Low < priorFiveMinute.ema34Low

        val bullishRegime = fiveMinute.close > fiveMinute.ema34High &&
            upperRising && lowerRising &&
            (fiveMinute.vwap == null || fiveMinute.close > fiveMinute.vwap)

        val bearishRegime = fiveMinute.close < fiveMinute.ema34Low &&
            upperFalling && lowerFalling &&
            (fiveMinute.vwap == null || fiveMinute.close < fiveMinute.vwap)

        val pullbackReclaim = threeMinute.close > threeMinute.ema34High &&
            threeMinute.low <= threeMinute.ema34High
        val pullbackReject = threeMinute.close < threeMinute.ema34Low &&
            threeMinute.high >= threeMinute.ema34Low

        val premiumConfirmed = premiumThreeMinute.close > premiumThreeMinute.ema34High &&
            premiumThreeMinute.previousHigh?.let { premiumThreeMinute.close > it } == true &&
            premiumThreeMinute.close > premiumPrevious.close

        val inEntryWindow = currentTimeIst >= "09:45" &&
            !(currentTimeIst >= "12:00" && currentTimeIst < "13:30") &&
            currentTimeIst <= "14:45"

        val direction = when {
            bullishRegime && pullbackReclaim -> Direction.CE
            bearishRegime && pullbackReject -> Direction.PE
            else -> Direction.NONE
        }

        if (!bullishRegime && !bearishRegime) reasons += "5m trend regime not confirmed"
        if (direction == Direction.NONE) reasons += "3m pullback/reclaim or rejection not confirmed"
        if (!premiumConfirmed) reasons += "3m option premium confirmation missing"
        if (!inEntryWindow) reasons += "Outside permitted entry window"

        return Signal(
            direction = direction,
            eligible = direction != Direction.NONE && premiumConfirmed && inEntryWindow,
            reasons = reasons
        )
    }
}
