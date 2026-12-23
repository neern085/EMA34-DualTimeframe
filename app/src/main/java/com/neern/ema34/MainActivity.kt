package com.neern.ema34

import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.DecimalFormat

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                Surface(Modifier.fillMaxSize(), color = Color(0xFF0B1220)) {
                    Ema34App(
                        readCsv = { uri -> contentResolver.openInputStream(uri)?.use { CsvMarketData.read(it) }
                            ?: CsvImportResult(emptyList(), listOf("Unable to open selected file"), 0) }
                    )
                }
            }
        }
    }
}

private enum class AppTab(val title: String) { DASHBOARD("Dashboard"), BACKTEST("Backtest"), DATA("Data") }

@Composable
private fun Ema34App(readCsv: (Uri) -> CsvImportResult) {
    var tab by remember { mutableStateOf(AppTab.DASHBOARD) }
    var market by remember { mutableStateOf("NIFTY") }
    var imported by remember { mutableStateOf<List<MarketCandle>>(emptyList()) }
    var importMessage by remember { mutableStateOf("No historical file loaded") }
    var importErrors by remember { mutableStateOf<List<String>>(emptyList()) }
    var backtest by remember { mutableStateOf<BacktestResult?>(null) }
    var backtestError by remember { mutableStateOf("") }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val result = runCatching { readCsv(uri) }.getOrElse {
                CsvImportResult(emptyList(), listOf(it.message ?: "CSV import failed"), 0)
            }
            imported = result.candles
            importErrors = result.errors
            importMessage = if (result.isSuccessful) {
                "${result.candles.size} candles loaded • ${result.candles.count { it.side == InstrumentSide.UNDERLYING }} underlying • ${result.candles.count { it.side == InstrumentSide.OPTION }} option"
            } else "Import failed"
            backtest = null
        }
    }

    Column(
        Modifier.fillMaxSize().background(Color(0xFF0B1220)).verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("EMA34  /  DUAL TIMEFRAME", color = Color(0xFF91A7C5), fontSize = 12.sp)
        Text("Research Terminal", color = Color.White, style = MaterialTheme.typography.headlineMedium)
        Text("NIFTY & SENSEX • Intraday options research", color = Color(0xFF9BAAC0))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("NIFTY", "SENSEX").forEach { item ->
                if (market == item) Button(onClick = { market = item }) { Text(item) }
                else OutlinedButton(onClick = { market = item }) { Text(item) }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            AppTab.entries.forEach { item ->
                if (tab == item) Button(onClick = { tab = item }, modifier = Modifier.weight(1f)) { Text(item.title) }
                else OutlinedButton(onClick = { tab = item }, modifier = Modifier.weight(1f)) { Text(item.title) }
            }
        }
        when (tab) {
            AppTab.DASHBOARD -> DashboardContent(market, imported.size, importMessage, backtest)
            AppTab.BACKTEST -> BacktestContent(
                imported = imported,
                result = backtest,
                error = backtestError,
                onRun = {
                    val outcome = runCatching { BacktestEngine.run(imported) }
                    backtest = outcome.getOrNull()
                    backtestError = outcome.exceptionOrNull()?.message ?: ""
                }
            )
            AppTab.DATA -> DataContent(
                message = importMessage,
                errors = importErrors,
                count = imported.size,
                onImport = { picker.launch(arrayOf("text/*", "text/csv", "application/csv")) }
            )
        }
        Text(
            "RESEARCH ONLY • No broker orders are sent. Signals/backtests are not validated trading advice.",
            color = Color(0xFF71839C), fontSize = 11.sp
        )
    }
}

@Composable
private fun DashboardContent(market: String, candleCount: Int, importMessage: String, result: BacktestResult?) {
    MetricCard("SELECTED MARKET", market, "Offline research mode")
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        MetricCard("DATA", if (candleCount == 0) "—" else candleCount.toString(), "Imported candles", Modifier.weight(1f))
        MetricCard("LAST BACKTEST", result?.let { money(it.netPnl) } ?: "—", "Net P&L", Modifier.weight(1f))
    }
    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF142238))) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Strategy framework", color = Color.White, style = MaterialTheme.typography.titleLarge)
            RuleLine("5m", "EMA34 High/Low trend regime + VWAP")
            RuleLine("3m", "Underlying pullback reclaim / rejection")
            RuleLine("Option 3m", "Premium EMA34 High + previous candle high breakout")
            RuleLine("Contract", "ATM / 1 ITM • delta preference 0.45–0.65")
        }
    }
    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF142238))) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Text("Risk framework", color = Color.White, style = MaterialTheme.typography.titleLarge)
            RuleLine("Stop", "Structural premium stop capped at 10 points")
            RuleLine("Profit protection", "+1R cost protection • trail after +1.5R")
            RuleLine("Discipline", "One position • no averaging • max 2 consecutive losses")
            RuleLine("Daily stop", "₹4,000 default research cap • square-off 15:15 IST")
        }
    }
    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF142238))) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Data status", color = Color.White, style = MaterialTheme.typography.titleMedium)
            Text(importMessage, color = Color(0xFFB8C7D9))
            Text("Import timestamp-aligned underlying and option candles from the Data tab to run a historical test.", color = Color(0xFF91A7C5))
        }
    }
}

@Composable
private fun BacktestContent(
    imported: List<MarketCandle>,
    result: BacktestResult?,
    error: String,
    onRun: () -> Unit
) {
    MetricCard("HISTORICAL DATA", imported.size.toString(), "Rows currently loaded")
    Button(onClick = onRun, enabled = imported.isNotEmpty(), modifier = Modifier.fillMaxWidth()) {
        Text("RUN EMA34 BACKTEST")
    }
    if (error.isNotBlank()) Text(error, color = Color(0xFFFF8A80))
    result?.let { r ->
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MetricCard("NET P&L", money(r.netPnl), "After estimated costs", Modifier.weight(1f))
            MetricCard("WIN RATE", "${DecimalFormat("0.0").format(r.winRate)}%", "${r.trades.size} closed trades", Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MetricCard("PROFIT FACTOR", if (r.profitFactor.isInfinite()) "∞" else DecimalFormat("0.00").format(r.profitFactor), "Net winners / losers", Modifier.weight(1f))
            MetricCard("MAX DRAWDOWN", money(r.maxDrawdown), "Peak-to-trough", Modifier.weight(1f))
        }
        MetricCard("ENDING CAPITAL", money(r.endingCapital), "Starting ${money(r.startingCapital)}")
        MetricCard("ESTIMATED COSTS", money(r.totalCosts), "Brokerage + slippage model")
        MetricCard("REJECTED SETUPS", r.rejectedSignals.toString(), "Failed rule / risk filters")
        Text("Trade log", color = Color.White, style = MaterialTheme.typography.titleLarge)
        r.trades.takeLast(100).reversed().forEach { trade ->
            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF142238))) {
                Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                        Text("${trade.side} • ${trade.exitReason}", color = Color.White)
                        Text(money(trade.netPnl), color = if (trade.netPnl >= 0) Color(0xFF66D9A5) else Color(0xFFFF8A80))
                    }
                    Text("Entry ${trade.entryPremium} → Exit ${trade.exitPremium} • Qty ${trade.quantity}", color = Color(0xFF9BAAC0))
                    Text("${trade.entryTime} → ${trade.exitTime}", color = Color(0xFF71839C), fontSize = 11.sp)
                }
            }
        }
        Text("Model note: backtest uses imported historical option candles and a simplified fixed-R target/structural stop. It is not a tick-level fill simulator.", color = Color(0xFFFFC46B), fontSize = 12.sp)
    } ?: Text(
        "Load a CSV containing both UNDERLYING and OPTION candles. The engine uses 1-minute rows, aggregates them to 3m/5m and applies the EMA34/VWAP rules.",
        color = Color(0xFF9BAAC0)
    )
}

@Composable
private fun DataContent(message: String, errors: List<String>, count: Int, onImport: () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF142238))) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Historical data import", color = Color.White, style = MaterialTheme.typography.titleLarge)
            Text("Choose a CSV file with timestamp-aligned underlying and option OHLCV rows.", color = Color(0xFFB8C7D9))
            Button(onClick = onImport, modifier = Modifier.fillMaxWidth()) { Text("SELECT CSV FILE") }
            Text(message, color = if (count > 0) Color(0xFF66D9A5) else Color(0xFF9BAAC0))
            Text("Required: timestamp, open, high, low, close, volume", color = Color(0xFFB8C7D9))
            Text("Optional: side, symbol, option_type, strike, expiry", color = Color(0xFF91A7C5))
            Text("side = UNDERLYING for spot/index rows; OPTION for option premium rows. Timestamp format: yyyy-MM-dd HH:mm:ss (IST).", color = Color(0xFF91A7C5))
        }
    }
    if (errors.isNotEmpty()) {
        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF2A1D25))) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Import warnings", color = Color(0xFFFFC46B))
                errors.take(10).forEach { Text(it, color = Color(0xFFFFD6D0), fontSize = 12.sp) }
            }
        }
    }
    Text("CSV example", color = Color.White, style = MaterialTheme.typography.titleMedium)
    Text(
        "timestamp,open,high,low,close,volume,side,symbol,option_type,strike,expiry\n2026-12-23 09:15:00,26000,26010,25990,26005,1200,UNDERLYING,NIFTY,,,,\n2026-12-23 09:15:00,120,124,118,122,350,OPTION,NIFTY,CE,26000,2026-12-24",
        color = Color(0xFFB8C7D9), fontSize = 11.sp, lineHeight = 16.sp,
        modifier = Modifier.background(Color(0xFF142238), RoundedCornerShape(8.dp)).padding(12.dp)
    )
}

@Composable
private fun MetricCard(title: String, value: String, subtitle: String, modifier: Modifier = Modifier) {
    Card(modifier = modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color(0xFF142238))) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, color = Color(0xFF91A7C5), fontSize = 10.sp)
            Text(value, color = Color.White, style = MaterialTheme.typography.titleLarge)
            Text(subtitle, color = Color(0xFF9BAAC0), fontSize = 11.sp)
        }
    }
}

@Composable
private fun RuleLine(label: String, detail: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(label, color = Color(0xFF72B7FF), modifier = Modifier.weight(0.28f), fontSize = 12.sp)
        Text(detail, color = Color(0xFFB8C7D9), modifier = Modifier.weight(0.72f), fontSize = 12.sp)
    }
}

private fun money(value: Double): String {
    if (value.isInfinite()) return "∞"
    return (if (value < 0) "-₹" else "₹") + DecimalFormat("#,##,##0.00").format(kotlin.math.abs(value))
}
