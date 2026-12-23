package com.neern.ema34

import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.ByteArrayInputStream
import java.text.DecimalFormat
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val Bg = Color(0xFF080F1C)
private val Panel = Color(0xFF111D2E)
private val Muted = Color(0xFF8FA2BB)
private val Accent = Color(0xFF5BA8FF)
private val Green = Color(0xFF39C995)
private val Red = Color(0xFFFF7185)
private val Amber = Color(0xFFFFC46B)
private val MainText = Color(0xFFF1F5FB)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val file = java.io.File(filesDir, "ema34_market_data.csv")
        val initial = if (file.exists()) runCatching {
            file.inputStream().use { CsvMarketData.read(it) }
        }.getOrNull() ?: CsvImportResult(emptyList(), emptyList(), 0)
        else CsvImportResult(emptyList(), emptyList(), 0)
        val prefs = getSharedPreferences("ema34_upstox_config", MODE_PRIVATE)
        val config = UpstoxSyncConfig(
            spotInstrumentKey = prefs.getString("spot_key", "").orEmpty(),
            optionInstrumentKey = prefs.getString("option_key", "").orEmpty(),
            symbol = prefs.getString("symbol", "NIFTY").orEmpty(),
            optionType = prefs.getString("option_type", "CE").orEmpty(),
            strike = prefs.getString("strike", "").orEmpty(),
            expiry = prefs.getString("expiry", "").orEmpty(),
            fromDate = prefs.getString("from_date", LocalDate.now().minusDays(5).toString()).orEmpty(),
            toDate = prefs.getString("to_date", LocalDate.now().toString()).orEmpty()
        )
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(primary = Accent, secondary = Green, background = Bg, surface = Panel)) {
                Ema34App(
                    initial = initial,
                    initialToken = SecureTokenStore.read(this).orEmpty(),
                    initialConfig = config,
                    importCsv = { uri ->
                        val bytes = contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: error("Unable to open CSV")
                        file.writeBytes(bytes)
                        CsvMarketData.read(ByteArrayInputStream(bytes))
                    },
                    saveToken = { SecureTokenStore.save(this, it) },
                    clearToken = { SecureTokenStore.clear(this) },
                    saveConfig = { cfg ->
                        prefs.edit().putString("spot_key", cfg.spotInstrumentKey)
                            .putString("option_key", cfg.optionInstrumentKey).putString("symbol", cfg.symbol)
                            .putString("option_type", cfg.optionType).putString("strike", cfg.strike)
                            .putString("expiry", cfg.expiry).putString("from_date", cfg.fromDate)
                            .putString("to_date", cfg.toDate).apply()
                    },
                    persistFetched = { data -> file.writeText(CsvMarketData.encode(data)) }
                )
            }
        }
    }
}

private enum class Tab(val label: String) { OVERVIEW("Overview"), BACKTEST("Backtest"), DATA("Data"), SETTINGS("Settings") }

@Composable
private fun Ema34App(
    initial: CsvImportResult,
    initialToken: String,
    initialConfig: UpstoxSyncConfig,
    importCsv: (Uri) -> CsvImportResult,
    saveToken: (String) -> Unit,
    clearToken: () -> Unit,
    saveConfig: (UpstoxSyncConfig) -> Unit,
    persistFetched: (List<MarketCandle>) -> Unit
) {
    var tab by remember { mutableStateOf(Tab.OVERVIEW) }
    var market by remember { mutableStateOf("NIFTY") }
    var candles by remember { mutableStateOf(initial.candles) }
    var importStatus by remember { mutableStateOf(if (initial.candles.isEmpty()) "No saved dataset" else "Restored saved dataset") }
    var errors by remember { mutableStateOf(initial.errors) }
    var result by remember { mutableStateOf<BacktestResult?>(null) }
    var runError by remember { mutableStateOf("") }
    var capital by remember { mutableStateOf("150000") }
    var risk by remember { mutableStateOf("2000") }
    var daily by remember { mutableStateOf("4000") }
    var lotSize by remember { mutableStateOf("75") }
    var lots by remember { mutableStateOf("1") }
    var brokerage by remember { mutableStateOf("20") }
    var slippage by remember { mutableStateOf("0.5") }
    var token by remember { mutableStateOf(initialToken) }
    var syncConfig by remember { mutableStateOf(initialConfig) }
    var syncing by remember { mutableStateOf(false) }
    var syncStatus by remember { mutableStateOf("") }
    var expiries by remember { mutableStateOf(emptyList<String>()) }
    var selectedExpiry by remember { mutableStateOf("") }
    var contracts by remember { mutableStateOf(emptyList<ExpiredOptionContract>()) }
    var selectedContract by remember { mutableStateOf<ExpiredOptionContract?>(null) }
    val scope = rememberCoroutineScope()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val parsed = runCatching { importCsv(uri) }.getOrElse {
                CsvImportResult(emptyList(), listOf(it.message ?: "Import failed"), 0)
            }
            candles = parsed.candles
            errors = parsed.errors
            importStatus = if (parsed.isSuccessful) "Saved ${parsed.candles.size} rows locally" else "Import failed"
            result = null
            runError = ""
        }
    }

    Scaffold(
        containerColor = Bg,
        bottomBar = {
            NavigationBar(containerColor = Panel) {
                Tab.entries.forEach { item ->
                    NavigationBarItem(
                        selected = tab == item,
                        onClick = { tab = item },
                        icon = { Text(when (item) { Tab.OVERVIEW -> "⌂"; Tab.BACKTEST -> "↗"; Tab.DATA -> "▤"; Tab.SETTINGS -> "⚙" }, fontSize = 18.sp) },
                        label = { Text(item.label, fontSize = 10.sp) },
                        colors = NavigationBarItemDefaults.colors(selectedIconColor = Accent, selectedTextColor = Accent, indicatorColor = Accent.copy(alpha = .14f), unselectedIconColor = Muted, unselectedTextColor = Muted)
                    )
                }
            }
        }
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text("EMA34  /  DUAL TIMEFRAME", color = Accent, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
                    Text("Research Terminal", color = MainText, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    Text("INDEX OPTIONS  •  INTRADAY SYSTEM", color = Muted, fontSize = 10.sp)
                }
                Column(horizontalAlignment = androidx.compose.ui.Alignment.End) {
                    Text("v1.1.0", color = Muted, fontSize = 10.sp)
                    Text(tab.label.uppercase(), color = Accent, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("NIFTY", "SENSEX").forEach {
                    FilterChip(selected = market == it, onClick = {
                        if (market != it) {
                            market = it
                            expiries = emptyList()
                            selectedExpiry = ""
                            contracts = emptyList()
                            selectedContract = null
                            candles = emptyList()
                            result = null
                            importStatus = "Select an expiry and download $it history"
                        }
                    }, label = { Text(it) })
                }
                Spacer(Modifier.weight(1f))
                Pill("ONLINE BACKTEST", Green)
            }
            when (tab) {
                Tab.OVERVIEW -> Overview(market, candles, importStatus, result)
                Tab.BACKTEST -> BacktestScreen(
                    candles, result, runError,
                    capital, { capital = it }, risk, { risk = it }, daily, { daily = it },
                    lotSize, { lotSize = it }, lots, { lots = it }, brokerage, { brokerage = it },
                    slippage, { slippage = it },
                    {
                        val attempt = runCatching {
                            BacktestEngine.run(candles, BacktestConfig(
                                initialCapital = capital.toDouble(), riskPerTrade = risk.toDouble(),
                                maxDailyLoss = daily.toDouble(), lotSize = lotSize.toInt(), lots = lots.toInt(),
                                brokeragePerOrder = brokerage.toDouble(), slippagePointsPerSide = slippage.toDouble()
                            ))
                        }
                        result = attempt.getOrNull()
                        runError = attempt.exceptionOrNull()?.message ?: ""
                    }
                )
                Tab.DATA -> DataScreen(
                    candles = candles, status = importStatus, errors = errors, token = token,
                    market = market, config = syncConfig, syncing = syncing, syncStatus = syncStatus,
                    expiries = expiries, selectedExpiry = selectedExpiry, contracts = contracts,
                    selectedContract = selectedContract,
                    onDiscoverExpiries = {
                        scope.launch {
                            syncing = true
                            syncStatus = "Discovering Upstox Plus expiries..."
                            val attempt = runCatching {
                                withContext(Dispatchers.IO) {
                                    UpstoxPlusClient.getExpiries(token, UpstoxPlusClient.underlyingKey(market))
                                }
                            }
                            if (attempt.isSuccess) {
                                expiries = attempt.getOrThrow()
                                selectedExpiry = expiries.firstOrNull().orEmpty()
                                contracts = emptyList()
                                selectedContract = null
                                expiries.firstOrNull()?.let { expiry ->
                                    val expiryDate = LocalDate.parse(expiry)
                                    syncConfig = syncConfig.copy(fromDate = expiryDate.minusDays(5).toString(), toDate = expiryDate.toString(), expiry = expiry)
                                }
                                syncStatus = "Found ${expiries.size} available expired expiries"
                            } else syncStatus = attempt.exceptionOrNull()?.message ?: "Expiry discovery failed"
                            syncing = false
                        }
                    },
                    onLoadContracts = {
                        scope.launch {
                            syncing = true
                            syncStatus = "Loading expired option contracts..."
                            val attempt = runCatching {
                                withContext(Dispatchers.IO) {
                                    UpstoxPlusClient.getExpiredOptionContracts(
                                        token, UpstoxPlusClient.underlyingKey(market), selectedExpiry
                                    )
                                }
                            }
                            if (attempt.isSuccess) {
                                contracts = attempt.getOrThrow()
                                selectedContract = contracts.firstOrNull()
                                selectedContract?.let { contract ->
                                    lotSize = contract.lotSize.toString()
                                    syncConfig = syncConfig.copy(optionType = contract.optionType, strike = contract.strike.toString(), expiry = contract.expiry)
                                }
                                syncStatus = "Loaded ${contracts.size} option contracts for $selectedExpiry"
                            } else syncStatus = attempt.exceptionOrNull()?.message ?: "Contract discovery failed"
                            syncing = false
                        }
                    },
                    onSelectExpiry = {
                        selectedExpiry = it
                        contracts = emptyList()
                        selectedContract = null
                        val expiryDate = LocalDate.parse(it)
                        syncConfig = syncConfig.copy(fromDate = expiryDate.minusDays(5).toString(), toDate = expiryDate.toString(), expiry = it)
                    },
                    onSelectContract = {
                        selectedContract = it
                        lotSize = it.lotSize.toString()
                        syncConfig = syncConfig.copy(optionType = it.optionType, strike = it.strike.toString(), expiry = it.expiry)
                    },
                    onDateFrom = { syncConfig = syncConfig.copy(fromDate = it) },
                    onDateTo = { syncConfig = syncConfig.copy(toDate = it) },
                    onFetch = {
                        scope.launch {
                            syncing = true
                            syncStatus = "Fetching underlying + expired option candles..."
                            val attempt = runCatching {
                                withContext(Dispatchers.IO) {
                                    val contract = selectedContract ?: error("Load contracts and select an option first.")
                                    val from = LocalDate.parse(syncConfig.fromDate)
                                    val to = LocalDate.parse(syncConfig.toDate)
                                    require(!to.isBefore(from)) { "End date must be on or after start date." }
                                    val expiryDate = LocalDate.parse(contract.expiry)
                                    require(from <= expiryDate) {
                                        "Start date must not be after the selected contract expiry."
                                    }
                                    val effectiveTo = minOf(to, expiryDate)
                                    require(!effectiveTo.isBefore(from)) {
                                        "The selected date window does not overlap the option's life."
                                    }
                                    val spot = UpstoxDataClient.fetchHistorical(
                                        token, UpstoxPlusClient.underlyingKey(market), from, effectiveTo,
                                        InstrumentSide.UNDERLYING, market
                                    )
                                    val option = UpstoxPlusClient.fetchExpiredOptionCandles(
                                        token, contract, from, effectiveTo, market
                                    )
                                    spot.candles + option.candles
                                }
                            }
                            if (attempt.isSuccess) {
                                val data = attempt.getOrThrow()
                                candles = data
                                persistFetched(data)
                                importStatus = "Downloaded and saved ${data.size} online candles"
                                syncStatus = "Online historical data download complete"
                                errors = emptyList()
                                result = null
                            } else syncStatus = attempt.exceptionOrNull()?.message ?: "Upstox download failed"
                            syncing = false
                        }
                    }
                )
                Tab.SETTINGS -> SettingsScreen(
                    token, { token = it }, syncConfig, { syncConfig = it },
                    onSaveToken = { runCatching { saveToken(token); syncStatus = "Access token encrypted and saved" }.onFailure { syncStatus = it.message ?: "Token save failed" } },
                    onClearToken = { clearToken(); token = ""; syncStatus = "Saved access token cleared" },
                    onSaveConfig = { saveConfig(syncConfig); syncStatus = "Upstox settings saved" },
                    status = syncStatus
                )
            }
            Text("RESEARCH ONLY • No broker orders • Results depend on supplied data and assumptions", color = Muted, fontSize = 9.sp)
        }
    }
}

@Composable
private fun Overview(market: String, candles: List<MarketCandle>, status: String, result: BacktestResult?) {
    val chart = remember(candles) { MarketIndicators.enrich(MarketIndicators.aggregate(candles.filter { it.side == InstrumentSide.UNDERLYING }, CandleInterval.THREE_MINUTE)) }
    val last = chart.lastOrNull()
    val prev = chart.getOrNull(chart.lastIndex - 1)
    val regime = when {
        last == null || prev == null -> "WAITING FOR DATA"
        last.candle.close > last.emaHigh && last.emaHigh > prev.emaHigh && last.emaLow > prev.emaLow -> "BULLISH"
        last.candle.close < last.emaLow && last.emaHigh < prev.emaHigh && last.emaLow < prev.emaLow -> "BEARISH"
        else -> "NEUTRAL"
    }
    val regimeColor = when (regime) { "BULLISH" -> Green; "BEARISH" -> Red; else -> Amber }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Metric("MARKET", market, "Selected index", Modifier.weight(1f))
        Metric("3M REGIME", regime, "EMA34 channel", Modifier.weight(1.3f), regimeColor)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Metric("LAST PRICE", last?.let { fmt(it.candle.close) } ?: "—", "Imported spot", Modifier.weight(1f))
        Metric("VWAP", last?.let { fmt(it.vwap) } ?: "—", "Session value", Modifier.weight(1f))
        Metric("ROWS", candles.size.toString(), "Local data", Modifier.weight(1f))
    }
    Section("PRICE STRUCTURE", "Underlying • 3-minute candles")
    if (chart.isNotEmpty()) PriceChart(chart.takeLast(65))
    else Empty("Chart is waiting for data", "Import underlying and option candles in the Data tab.")
    Section("STRATEGY MONITOR", "Rule checklist")
    Panel {
        CheckRow("5m EMA34 trend + VWAP", if (last != null) "Spot history available" else "Waiting for spot history", last != null)
        CheckRow("3m pullback reclaim / rejection", "Evaluated on completed bars", last != null)
        CheckRow("Option premium breakout", "Requires one selected contract", candles.any { it.side == InstrumentSide.OPTION })
        CheckRow("Entry window", "09:45–14:45 • pause 12:00–13:30", true)
    }
    Section("LATEST BACKTEST", "Most recent completed run")
    if (result != null) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Metric("NET P&L", money(result.netPnl), "After model costs", Modifier.weight(1f), if (result.netPnl >= 0) Green else Red)
            Metric("WIN RATE", "${fmt(result.winRate)}%", "${result.trades.size} trades", Modifier.weight(1f))
        }
    } else Empty("No backtest run", status)
}

@Composable
private fun PriceChart(data: List<IndicatorCandle>) {
    val low = data.minOf { it.candle.low }
    val high = data.maxOf { it.candle.high }
    val range = (high - low).takeIf { it > 0.0 } ?: 1.0
    Panel {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("INDEX SPOT", color = MainText, fontWeight = FontWeight.Bold, fontSize = 11.sp)
            Text("EMA34 HIGH / LOW", color = Accent, fontSize = 9.sp)
        }
        Canvas(Modifier.fillMaxWidth().height(190.dp)) {
            val l = 5f; val r = size.width - 5f; val t = 8f; val b = size.height - 8f
            fun y(v: Double) = b - ((v - low) / range).toFloat() * (b - t)
            repeat(4) { i ->
                val yy = t + (b - t) * i / 3f
                drawLine(Color(0xFF26374C), Offset(l, yy), Offset(r, yy), 1f)
            }
            val step = (r - l) / data.size.coerceAtLeast(1)
            val width = (step * .55f).coerceAtLeast(2f)
            data.forEachIndexed { i, point ->
                val x = l + step * i + step / 2f
                val c = point.candle
                val color = if (c.close >= c.open) Green else Red
                drawLine(color, Offset(x, y(c.high)), Offset(x, y(c.low)), 1.3f)
                val top = y(maxOf(c.open, c.close))
                val bottom = y(minOf(c.open, c.close))
                drawRect(color, Offset(x - width / 2f, top), androidx.compose.ui.geometry.Size(width, (bottom - top).coerceAtLeast(1.5f)))
            }
            val upper = Path(); val lower = Path()
            data.forEachIndexed { i, p ->
                val x = l + step * i + step / 2f
                if (i == 0) { upper.moveTo(x, y(p.emaHigh)); lower.moveTo(x, y(p.emaLow)) }
                else { upper.lineTo(x, y(p.emaHigh)); lower.lineTo(x, y(p.emaLow)) }
            }
            drawPath(upper, Accent, style = androidx.compose.ui.graphics.drawscope.Stroke(1.6f))
            drawPath(lower, Color(0xFFB18CFF), style = androidx.compose.ui.graphics.drawscope.Stroke(1.6f))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(data.first().candle.time.toString().take(16), color = Muted, fontSize = 8.sp)
            Text(data.last().candle.time.toString().take(16), color = Muted, fontSize = 8.sp)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Legend("Up", Green); Legend("Down", Red); Legend("EMA34 H", Accent); Legend("EMA34 L", Color(0xFFB18CFF))
        }
    }
}

@Composable
private fun BacktestScreen(
    candles: List<MarketCandle>, result: BacktestResult?, error: String,
    capital: String, setCapital: (String) -> Unit, risk: String, setRisk: (String) -> Unit,
    daily: String, setDaily: (String) -> Unit, lotSize: String, setLotSize: (String) -> Unit,
    lots: String, setLots: (String) -> Unit, brokerage: String, setBrokerage: (String) -> Unit,
    slippage: String, setSlippage: (String) -> Unit, run: () -> Unit
) {
    Section("BACKTEST CONFIGURATION", "Set capital and execution assumptions")
    Panel {
        Field("Starting capital ₹", capital, setCapital)
        Field("Risk budget / trade ₹", risk, setRisk)
        Field("Daily loss limit ₹", daily, setDaily)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Field("Lot size", lotSize, setLotSize, Modifier.weight(1f))
            Field("Lots", lots, setLots, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Field("Brokerage / order ₹", brokerage, setBrokerage, Modifier.weight(1f))
            Field("Slippage / side pts", slippage, setSlippage, Modifier.weight(1f))
        }
        Text("Lot size is auto-filled from the selected Upstox option contract. Confirm contract details before interpreting results.", color = Muted, fontSize = 9.sp)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Metric("DATA ROWS", candles.size.toString(), "Spot + option", Modifier.weight(1f))
        Metric("CONTRACTS", candles.filter { it.side == InstrumentSide.OPTION }.map { listOf(it.symbol, it.optionType, it.strike, it.expiry) }.distinct().size.toString(), "Use exactly one", Modifier.weight(1f))
    }
    Button(onClick = run, enabled = candles.isNotEmpty(), modifier = Modifier.fillMaxWidth().height(50.dp), shape = RoundedCornerShape(12.dp)) {
        Text("RUN HISTORICAL BACKTEST", fontWeight = FontWeight.Bold)
    }
    if (error.isNotBlank()) Panel { Text("Backtest error", color = Red, fontWeight = FontWeight.Bold); Text(error, color = MainText, fontSize = 11.sp) }
    if (result != null) Results(result) else Empty("Awaiting backtest", "Import one option contract and matching index data, review assumptions, then run the simulation.")
}

@Composable
private fun Results(r: BacktestResult) {
    Section("PERFORMANCE SUMMARY", "Closed trades • modelled costs deducted")
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Metric("NET P&L", money(r.netPnl), "After costs", Modifier.weight(1f), if (r.netPnl >= 0) Green else Red)
        Metric("WIN RATE", "${fmt(r.winRate)}%", "${r.trades.size} trades", Modifier.weight(1f))
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Metric("PROFIT FACTOR", if (r.profitFactor.isInfinite()) "∞" else fmt(r.profitFactor), "Net profit / loss", Modifier.weight(1f))
        Metric("MAX DRAWDOWN", money(r.maxDrawdown), "Peak-to-trough", Modifier.weight(1f), Red)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Metric("ENDING CAPITAL", money(r.endingCapital), "Start ${money(r.startingCapital)}", Modifier.weight(1f))
        Metric("TOTAL COSTS", money(r.totalCosts), "Brokerage + slippage", Modifier.weight(1f), Amber)
    }
    Section("TRADE JOURNAL", "${r.trades.size} closed positions")
    if (r.trades.isEmpty()) Empty("No qualifying trades", "No entries passed the strategy and risk filters.")
    r.trades.takeLast(120).reversed().forEach { trade ->
        Panel {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Column {
                    Text("${trade.side} / ${trade.exitReason}", color = MainText, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                    Text("${trade.entryTime.take(16)} → ${trade.exitTime.take(16)}", color = Muted, fontSize = 9.sp)
                }
                Text(money(trade.netPnl), color = if (trade.netPnl >= 0) Green else Red, fontWeight = FontWeight.Bold)
            }
            Text("Entry ${fmt(trade.entryPremium)} • Exit ${fmt(trade.exitPremium)} • Qty ${trade.quantity}", color = Muted, fontSize = 10.sp)
            Text("Gross ${money(trade.grossPnl)} • Costs ${money(trade.costs)}", color = Muted, fontSize = 9.sp)
        }
    }
    Panel {
        Text("SIMULATION LIMITATIONS", color = Amber, fontWeight = FontWeight.Bold, fontSize = 10.sp)
        Text("Bar-based OHLC model. Stop is prioritised if stop and target both fall inside the same candle. Bid/ask spread, partial fills, latency, taxes and full exchange charges are not modelled. This is research output, not a live execution guarantee.", color = Muted, fontSize = 10.sp, lineHeight = 15.sp)
    }
}

@Composable
private fun DataScreen(
    candles: List<MarketCandle>, status: String, errors: List<String>, token: String,
    market: String, config: UpstoxSyncConfig, syncing: Boolean, syncStatus: String,
    expiries: List<String>, selectedExpiry: String, contracts: List<ExpiredOptionContract>,
    selectedContract: ExpiredOptionContract?,
    onDiscoverExpiries: () -> Unit, onLoadContracts: () -> Unit,
    onSelectExpiry: (String) -> Unit, onSelectContract: (ExpiredOptionContract) -> Unit,
    onDateFrom: (String) -> Unit, onDateTo: (String) -> Unit, onFetch: () -> Unit
) {
    var expiryMenu by remember { mutableStateOf(false) }
    var contractMenu by remember { mutableStateOf(false) }
    Section("UPSTOX PLUS • ONLINE DATA", "Automatic instrument discovery • expired options • historical backtesting")
    Panel {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("BROKER CONNECTION", color = MainText, fontWeight = FontWeight.Bold, fontSize = 11.sp)
            Pill(if (token.isNotBlank()) "TOKEN SAVED" else "TOKEN REQUIRED", if (token.isNotBlank()) Green else Amber)
        }
        Text("Market: $market  •  Underlying key is resolved automatically", color = Muted, fontSize = 10.sp)
        Button(onClick = onDiscoverExpiries, enabled = !syncing && token.isNotBlank(), modifier = Modifier.fillMaxWidth().height(46.dp)) {
            Text(if (syncing) "CONNECTING..." else "1  •  DISCOVER AVAILABLE EXPIRIES", fontWeight = FontWeight.Bold)
        }
        Text("Upstox Plus expired-instrument API returns the expiry dates currently available for this underlying.", color = Muted, fontSize = 9.sp)
        if (expiries.isNotEmpty()) {
            Text("SELECT EXPIRY", color = Muted, fontSize = 9.sp, fontWeight = FontWeight.Bold)
            Box {
                OutlinedButton(onClick = { expiryMenu = true }, modifier = Modifier.fillMaxWidth()) {
                    Text(if (selectedExpiry.isBlank()) "Choose expiry" else selectedExpiry)
                }
                DropdownMenu(expanded = expiryMenu, onDismissRequest = { expiryMenu = false }, modifier = Modifier.heightIn(max = 320.dp)) {
                    expiries.forEach { expiry ->
                        DropdownMenuItem(text = { Text(expiry) }, onClick = {
                            onSelectExpiry(expiry)
                            expiryMenu = false
                        })
                    }
                }
            }
            Button(onClick = onLoadContracts, enabled = !syncing && selectedExpiry.isNotBlank(), modifier = Modifier.fillMaxWidth()) {
                Text("2  •  LOAD CE / PE STRIKES")
            }
        }
        if (contracts.isNotEmpty()) {
            Text("SELECT OPTION CONTRACT", color = Muted, fontSize = 9.sp, fontWeight = FontWeight.Bold)
            Box {
                OutlinedButton(onClick = { contractMenu = true }, modifier = Modifier.fillMaxWidth()) {
                    Text(selectedContract?.displayLabel ?: "Choose strike and CE / PE", maxLines = 1)
                }
                DropdownMenu(expanded = contractMenu, onDismissRequest = { contractMenu = false }, modifier = Modifier.heightIn(max = 380.dp)) {
                    contracts.forEach { contract ->
                        DropdownMenuItem(text = {
                            Column {
                                Text(contract.tradingSymbol, fontWeight = FontWeight.SemiBold)
                                Text("Strike ${fmt(contract.strike)} • ${contract.optionType} • lot ${contract.lotSize}", color = Muted, fontSize = 10.sp)
                            }
                        }, onClick = {
                            onSelectContract(contract)
                            contractMenu = false
                        })
                    }
                }
            }
            Text("${contracts.size} contracts discovered for $selectedExpiry", color = Green, fontSize = 9.sp)
        }
    }
    Section("BACKTEST DATE WINDOW", "Enter a range supported by the selected expired contract")
    Panel {
        Field("From date (YYYY-MM-DD)", config.fromDate, onDateFrom)
        Field("To date (YYYY-MM-DD)", config.toDate, onDateTo)
        Text("Expired 1-minute candles include OHLC, volume and open interest. Underlying candles are fetched automatically for the same dates.", color = Muted, fontSize = 9.sp, lineHeight = 14.sp)
        Button(
            onClick = onFetch,
            enabled = !syncing && token.isNotBlank() && selectedContract != null && config.fromDate.isNotBlank() && config.toDate.isNotBlank(),
            modifier = Modifier.fillMaxWidth().height(48.dp),
            shape = RoundedCornerShape(12.dp)
        ) { Text(if (syncing) "DOWNLOADING..." else "3  •  DOWNLOAD DATA FOR BACKTEST", fontWeight = FontWeight.Bold) }
        if (syncStatus.isNotBlank()) Text(syncStatus, color = if (syncStatus.contains("complete", true) || syncStatus.contains("Loaded", true) || syncStatus.contains("Found", true)) Green else Amber, fontSize = 9.sp)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Metric("TOTAL CANDLES", candles.size.toString(), "Online dataset", Modifier.weight(1f))
        Metric("UNDERLYING", candles.count { it.side == InstrumentSide.UNDERLYING }.toString(), market, Modifier.weight(1f))
        Metric("OPTION", candles.count { it.side == InstrumentSide.OPTION }.toString(), "Selected contract", Modifier.weight(1f))
    }
    if (candles.isNotEmpty()) Panel {
        Text("DATASET READY", color = Green, fontWeight = FontWeight.Bold, fontSize = 11.sp)
        Text(status, color = MainText, fontSize = 10.sp)
        Text("${candles.minOf { it.time }} → ${candles.maxOf { it.time }}", color = Muted, fontSize = 9.sp)
        val oiRows = candles.count { it.side == InstrumentSide.OPTION && it.openInterest != null }
        Text("Option OI values: $oiRows", color = Muted, fontSize = 9.sp)
    } else Empty("No online dataset loaded", "Connect Upstox, discover expiry dates, load the option contracts, select a contract and download its historical candles.")
    if (errors.isNotEmpty()) Panel { Text("Data warnings", color = Amber); errors.take(8).forEach { Text(it, color = Red, fontSize = 9.sp) } }
}
 
@Composable
private fun SettingsScreen(
    token: String, onToken: (String) -> Unit,
    config: UpstoxSyncConfig, onConfig: (UpstoxSyncConfig) -> Unit,
    onSaveToken: () -> Unit, onClearToken: () -> Unit, onSaveConfig: () -> Unit, status: String
) {
    Section("UPSTOX PLUS CONNECTION", "Token encrypted locally with Android Keystore")
    Panel {
        Text("UPSTOX ACCESS TOKEN", color = MainText, fontWeight = FontWeight.Bold, fontSize = 11.sp)
        OutlinedTextField(
            value = token, onValueChange = onToken, modifier = Modifier.fillMaxWidth(),
            singleLine = true, label = { Text("Paste your Upstox access token") },
            visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation()
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onSaveToken, enabled = token.isNotBlank(), modifier = Modifier.weight(1f)) { Text("SAVE TOKEN") }
            OutlinedButton(onClick = onClearToken, modifier = Modifier.weight(1f)) { Text("CLEAR") }
        }
        Text("No instrument keys or option symbols need to be entered. The app discovers NIFTY / SENSEX underlyings, expired expiries, option strikes and CE/PE contracts directly from Upstox APIs.", color = Muted, fontSize = 9.sp, lineHeight = 14.sp)
    }
    Section("DEFAULT BACKTEST WINDOW", "You can change dates in the Data tab before downloading")
    Panel {
        Field("From date (YYYY-MM-DD)", config.fromDate, { onConfig(config.copy(fromDate = it)) })
        Field("To date (YYYY-MM-DD)", config.toDate, { onConfig(config.copy(toDate = it)) })
        Button(onClick = onSaveConfig, modifier = Modifier.fillMaxWidth()) { Text("SAVE DATE DEFAULTS") }
        if (status.isNotBlank()) Text(status, color = Green, fontSize = 9.sp)
    }
    Section("SYSTEM CAPABILITIES", "Historical research only • no trading")
    Panel {
        StateRow("Upstox Plus expiry discovery", "Automatic API lookup", Green)
        StateRow("Expired option contract discovery", "Automatic strike / CE / PE mapping", Green)
        StateRow("Expired option OHLC + volume + OI", "Historical candle API", Green)
        StateRow("Underlying index history", "Fetched automatically", Green)
        StateRow("Historical backtest", "Bar-based model", Amber)
        StateRow("Live streaming / broker orders", "Not part of this app", Red)
    }
    Panel {
        Text("IMPORTANT DATA LIMITS", color = Amber, fontWeight = FontWeight.Bold, fontSize = 11.sp)
        Text("Upstox documents the expired-expiry discovery endpoint as covering up to six months of historical expiries. Expired 1-minute candle history also has endpoint-specific retrieval limits. The app reports API errors rather than inventing missing history. No client secret is stored, and no orders can be placed.", color = Muted, fontSize = 10.sp, lineHeight = 15.sp)
    }
}
 
@Composable
private fun StateRow(title: String, state: String, color: Color) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Column(Modifier.weight(1f)) {
            Text(title, color = MainText, fontSize = 10.sp, fontWeight = FontWeight.Medium)
            Text(state, color = Muted, fontSize = 9.sp)
        }
        Pill(if (color == Green) "READY" else if (color == Red) "OFF" else "PENDING", color)
    }
}

@Composable
private fun Field(label: String, value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(label, color = Muted, fontSize = 9.sp)
        OutlinedTextField(
            value = value, onValueChange = onChange, modifier = Modifier.fillMaxWidth(),
            singleLine = true, shape = RoundedCornerShape(9.dp),
            textStyle = androidx.compose.ui.text.TextStyle(color = MainText, fontSize = 13.sp)
        )
    }
}

@Composable
private fun Section(title: String, subtitle: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, color = MainText, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = .6.sp)
        Text(subtitle, color = Muted, fontSize = 9.sp)
    }
}

@Composable
private fun Panel(content: @Composable ColumnScope.() -> Unit) {
    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(15.dp), colors = CardDefaults.cardColors(containerColor = Panel)) {
        Column(Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(9.dp), content = content)
    }
}

@Composable
private fun Metric(title: String, value: String, subtitle: String, modifier: Modifier = Modifier, valueColor: Color = MainText) {
    Card(modifier, shape = RoundedCornerShape(14.dp), colors = CardDefaults.cardColors(containerColor = Panel)) {
        Column(Modifier.padding(11.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, color = Muted, fontSize = 8.sp, fontWeight = FontWeight.Bold, letterSpacing = .5.sp)
            Text(value, color = valueColor, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 2)
            Text(subtitle, color = Muted, fontSize = 8.sp, lineHeight = 11.sp)
        }
    }
}

@Composable
private fun Pill(text: String, color: Color) {
    Surface(color = color.copy(alpha = .13f), shape = RoundedCornerShape(24.dp)) {
        Text(text, Modifier.padding(horizontal = 8.dp, vertical = 5.dp), color = color, fontSize = 8.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun CheckRow(title: String, detail: String, ready: Boolean) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Canvas(Modifier.size(7.dp)) { drawCircle(if (ready) Green else Amber) }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, color = MainText, fontSize = 10.sp, fontWeight = FontWeight.Medium)
            Text(detail, color = Muted, fontSize = 9.sp)
        }
        Text(if (ready) "READY" else "WAIT", color = if (ready) Green else Amber, fontSize = 8.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun Empty(title: String, description: String) {
    Panel { Text(title, color = MainText, fontWeight = FontWeight.Bold, fontSize = 11.sp); Text(description, color = Muted, fontSize = 10.sp, lineHeight = 15.sp) }
}

@Composable
private fun Legend(label: String, color: Color) {
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Canvas(Modifier.size(7.dp)) { drawCircle(color) }
        Text(label, color = Muted, fontSize = 8.sp)
    }
}

private fun fmt(value: Double) = DecimalFormat("#,##,##0.00").format(value)
private fun money(value: Double) = (if (value < 0) "-₹" else "₹") + fmt(kotlin.math.abs(value))
