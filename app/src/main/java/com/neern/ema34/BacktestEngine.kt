package com.neern.ema34

import java.time.LocalTime

data class BacktestConfig(
    val initialCapital: Double = 150_000.0,
    val riskPerTrade: Double = 2_000.0,
    val maxDailyLoss: Double = 4_000.0,
    val maxConsecutiveLosses: Int = 2,
    val maxStopPoints: Double = 10.0,
    val brokeragePerOrder: Double = 20.0,
    val slippagePointsPerSide: Double = 0.5,
    val lotSize: Int = 75,
    val lots: Int = 1
) {
    init {
        require(initialCapital > 0 && riskPerTrade > 0 && maxDailyLoss > 0)
        require(maxStopPoints > 0 && lotSize > 0 && lots > 0)
        require(brokeragePerOrder >= 0 && slippagePointsPerSide >= 0)
    }
}

data class BacktestTrade(
    val entryTime: String,
    val exitTime: String,
    val side: String,
    val entryPremium: Double,
    val exitPremium: Double,
    val quantity: Int,
    val grossPnl: Double,
    val costs: Double,
    val netPnl: Double,
    val exitReason: String
)

data class BacktestResult(
    val trades: List<BacktestTrade>,
    val startingCapital: Double,
    val endingCapital: Double,
    val netPnl: Double,
    val winRate: Double,
    val profitFactor: Double,
    val maxDrawdown: Double,
    val totalCosts: Double,
    val rejectedSignals: Int
)

object BacktestEngine {
    private const val WARMUP = 34
    private data class Candidate(val time: String, val side: String, val premium: Double, val stop: Double, val target: Double)

    fun run(candles: List<MarketCandle>, config: BacktestConfig = BacktestConfig()): BacktestResult {
        val underlying = candles.filter { it.side == InstrumentSide.UNDERLYING }
        val options = candles.filter { it.side == InstrumentSide.OPTION }
        require(underlying.isNotEmpty()) { "CSV must contain underlying candles" }
        require(options.isNotEmpty()) { "CSV must contain option premium candles" }
        val contracts = options.map { listOf(it.symbol, it.optionType, it.strike?.toString(), it.expiry) }.distinct()
        require(contracts.size == 1) { "Import one option contract per backtest (one symbol, strike, expiry and option type)." }
        val spot5 = MarketIndicators.enrich(MarketIndicators.aggregate(underlying, CandleInterval.FIVE_MINUTE))
        val spot3 = MarketIndicators.enrich(MarketIndicators.aggregate(underlying, CandleInterval.THREE_MINUTE))
        val option3 = MarketIndicators.enrich(MarketIndicators.aggregate(options, CandleInterval.THREE_MINUTE))
        val spot3ByTime = spot3.associateBy { it.candle.time }
        val trades = mutableListOf<BacktestTrade>()
        var capital = config.initialCapital
        var peak = capital
        var maxDd = 0.0
        var dailyPnl = 0.0
        var activeDate = ""
        var consecutiveLosses = 0
        var rejected = 0
        var position: Candidate? = null
        var positionDate = ""
        var pending: Candidate? = null // signal waiting for the next bar's open
        var pendingDistance = 0.0

        for (i in 1 until option3.size) {
            val opt = option3[i]
            val date = opt.candle.time.toLocalDate().toString()
            if (position != null && date != positionDate) {
                val priorBar = option3[i - 1].candle
                val overnight = position!!
                val qty = config.lotSize * config.lots
                val gross = (priorBar.close - overnight.premium) * qty
                val costs = config.brokeragePerOrder * 2 + config.slippagePointsPerSide * 2 * qty
                val net = gross - costs
                trades += BacktestTrade(overnight.time, priorBar.time.plusMinutes(3).toString(), overnight.side,
                    overnight.premium, priorBar.close, qty, gross, costs, net, "SESSION_END")
                capital += net
                dailyPnl += net
                consecutiveLosses = if (net < 0) consecutiveLosses + 1 else 0
                peak = maxOf(peak, capital)
                maxDd = maxOf(maxDd, peak - capital)
                position = null
            }
            if (date != activeDate) { activeDate = date; dailyPnl = 0.0; consecutiveLosses = 0 }
            pending?.let { signal ->
                // Fill only on the immediately following bar; a gap in data cancels the signal.
                if (position == null && opt.candle.time.toString() == signal.time) {
                    val fill = opt.candle.open
                    val qty = config.lotSize * config.lots
                    val risk = pendingDistance * qty + config.brokeragePerOrder * 2 + config.slippagePointsPerSide * 2 * qty
                    if (fill > pendingDistance && risk <= config.riskPerTrade) {
                        position = signal.copy(premium = fill, stop = fill - pendingDistance, target = fill + pendingDistance)
                        positionDate = date
                    } else rejected++
                }
                pending = null
            }
            val open = position
            if (open != null) {
                // Both CE and PE are bought options: premium risk is always below entry.
                val move = opt.candle.low <= open.stop
                val timeExit = opt.candle.time.plusMinutes(3).toLocalTime() >= LocalTime.of(15, 15)
                // Conservative OHLC rule: if stop and target touch in one bar, stop is assumed first.
                val target = opt.candle.high >= open.target
                if (move || target || timeExit) {
                    val exit = when {
                        move -> minOf(open.stop, opt.candle.open) // gap through stop fills at the open
                        target -> open.target
                        else -> opt.candle.close
                    }.coerceAtLeast(0.05)
                    val qty = config.lotSize * config.lots
                    val gross = (exit - open.premium) * qty
                    val costs = config.brokeragePerOrder * 2 + config.slippagePointsPerSide * 2 * qty
                    val net = gross - costs
                    trades += BacktestTrade(open.time, opt.candle.time.plusMinutes(3).toString(), open.side, open.premium, exit,
                        qty, gross, costs, net, when { move -> "STOP"; target -> "TARGET"; else -> "TIME" })
                    capital += net
                    dailyPnl += net
                    consecutiveLosses = if (net < 0) consecutiveLosses + 1 else 0
                    peak = maxOf(peak, capital)
                    maxDd = maxOf(maxDd, peak - capital)
                    position = null
                }
                continue
            }

            if (dailyPnl <= -config.maxDailyLoss || consecutiveLosses >= config.maxConsecutiveLosses) continue
            val time = opt.candle.time.plusMinutes(3).toLocalTime()
            if (time < LocalTime.of(9, 45) || (time >= LocalTime.NOON && time < LocalTime.of(13, 30)) ||
                time > LocalTime.of(14, 45)) continue
            val signalCloseTime = opt.candle.time.plusMinutes(3)
            val spot5Index = spot5.indexOfLast { it.candle.time.plusMinutes(5) <= signalCloseTime }
            if (i < WARMUP || spot5Index < WARMUP) continue // EMA34 not formed yet
            val spot3At = spot3ByTime[opt.candle.time] ?: continue
            val prev5 = spot5.getOrNull(spot5Index - 1) ?: continue
            val now5 = spot5.getOrNull(spot5Index) ?: continue
            val prevOpt = option3[i - 1]
            val bullish = now5.candle.close > now5.emaHigh && now5.emaHigh > prev5.emaHigh &&
                now5.emaLow > prev5.emaLow && (now5.vwap == null || now5.candle.close > now5.vwap)
            val bearish = now5.candle.close < now5.emaLow && now5.emaHigh < prev5.emaHigh &&
                now5.emaLow < prev5.emaLow && (now5.vwap == null || now5.candle.close < now5.vwap)
            val reclaim = spot3At.candle.close > spot3At.emaHigh && spot3At.candle.low <= spot3At.emaHigh
            val reject = spot3At.candle.close < spot3At.emaLow && spot3At.candle.high >= spot3At.emaLow
            val premiumBreak = opt.candle.close > opt.emaHigh &&
                opt.candle.close > prevOpt.candle.high && opt.candle.close > prevOpt.candle.close
            val side = when { bullish && reclaim && premiumBreak -> "CE"; bearish && reject && premiumBreak -> "PE"; else -> "" }
            if (side.isBlank()) { rejected++; continue }
            val optionType = opt.candle.optionType
            if (optionType.isNotBlank() && optionType != side) { rejected++; continue }
            val rawStopDistance = opt.candle.close - opt.emaLow
            val stopDistance = minOf(config.maxStopPoints, maxOf(1.0, rawStopDistance))
            pending = Candidate(signalCloseTime.toString(), side, 0.0, 0.0, 0.0)
            pendingDistance = stopDistance
        }

        if (position != null && option3.isNotEmpty()) {
            val last = option3.last().candle
            val open = position!!
            val qty = config.lotSize * config.lots
            val gross = (last.close - open.premium) * qty
            val costs = config.brokeragePerOrder * 2 + config.slippagePointsPerSide * 2 * qty
            val net = gross - costs
            trades += BacktestTrade(open.time, last.time.toString(), open.side, open.premium, last.close,
                qty, gross, costs, net, "END_OF_DATA")
            capital += net
            peak = maxOf(peak, capital)
            maxDd = maxOf(maxDd, peak - capital)
        }
        val grossWins = trades.filter { it.netPnl > 0 }.sumOf { it.netPnl }
        val grossLosses = -trades.filter { it.netPnl < 0 }.sumOf { it.netPnl }
        return BacktestResult(trades, config.initialCapital, capital, capital - config.initialCapital,
            if (trades.isEmpty()) 0.0 else trades.count { it.netPnl > 0 }.toDouble() / trades.size * 100.0,
            if (grossLosses == 0.0) if (grossWins > 0) Double.POSITIVE_INFINITY else 0.0 else grossWins / grossLosses,
            maxDd, trades.sumOf { it.costs }, rejected)
    }
}
