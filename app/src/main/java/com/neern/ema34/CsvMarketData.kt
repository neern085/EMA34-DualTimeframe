package com.neern.ema34

import java.io.BufferedReader
import java.io.InputStream
import java.io.InputStreamReader

data class CsvImportResult(
    val candles: List<MarketCandle>,
    val errors: List<String>,
    val skippedRows: Int
) {
    val isSuccessful: Boolean get() = candles.isNotEmpty()
}

object CsvMarketData {
    /**
     * Expected header:
     * timestamp,open,high,low,close,volume,side,symbol,option_type,strike,expiry
     * side is UNDERLYING or OPTION. Timestamp is interpreted as IST local time.
     */
    fun read(input: InputStream): CsvImportResult {
        val candles = mutableListOf<MarketCandle>()
        val errors = mutableListOf<String>()
        var skipped = 0
        BufferedReader(InputStreamReader(input, Charsets.UTF_8)).use { reader ->
            val headerLine = reader.readLine() ?: return CsvImportResult(emptyList(), listOf("CSV is empty"), 0)
            val headers = splitCsv(headerLine).map { it.trim().lowercase() }
            val required = listOf("timestamp", "open", "high", "low", "close", "volume")
            val missing = required.filter { it !in headers }
            if (missing.isNotEmpty()) return CsvImportResult(emptyList(), listOf("Missing columns: ${missing.joinToString()}"), 0)
            val index = headers.withIndex().associate { it.value to it.index }
            reader.lineSequence().forEachIndexed { rowIndex, line ->
                if (line.isBlank()) { skipped++; return@forEachIndexed }
                try {
                    val cells = splitCsv(line)
                    fun cell(name: String): String = cells.getOrNull(index[name] ?: -1)?.trim().orEmpty()
                    fun number(name: String): Double = cell(name).toDouble()
                    val side = when (cell("side").uppercase()) {
                        "", "UNDERLYING", "SPOT" -> InstrumentSide.UNDERLYING
                        "OPTION", "CE", "PE" -> InstrumentSide.OPTION
                        else -> error("side must be UNDERLYING or OPTION")
                    }
                    candles += MarketCandle(
                        time = MarketTime.parse(cell("timestamp")),
                        open = number("open"), high = number("high"), low = number("low"),
                        close = number("close"), volume = number("volume"), side = side,
                        symbol = cell("symbol"), optionType = cell("option_type").uppercase(),
                        strike = cell("strike").takeIf { it.isNotBlank() }?.toDouble(),
                        expiry = cell("expiry"),
                        openInterest = cell("open_interest").takeIf { it.isNotBlank() }?.toDouble()
                    )
                } catch (e: Exception) {
                    skipped++
                    if (errors.size < 20) errors += "Row ${rowIndex + 2}: ${e.message ?: "invalid data"}"
                }
            }
        }
        return CsvImportResult(candles.sortedBy { it.time }, errors, skipped)
    }

    fun encode(candles: List<MarketCandle>): String {
        val formatter = java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
        val out = StringBuilder("timestamp,open,high,low,close,volume,side,symbol,option_type,strike,expiry,open_interest\n")
        candles.sortedBy { it.time }.forEach { c ->
            out.append(c.time.format(formatter)).append(',')
                .append(c.open).append(',').append(c.high).append(',').append(c.low).append(',')
                .append(c.close).append(',').append(c.volume).append(',')
                .append(c.side.name).append(',').append(c.symbol).append(',')
                .append(c.optionType).append(',').append(c.strike ?: "").append(',')
                .append(c.expiry).append(',').append(c.openInterest ?: "").append('\n')
        }
        return out.toString()
    }

    private fun splitCsv(line: String): List<String> {
        val cells = mutableListOf<String>()
        val value = StringBuilder()
        var quoted = false
        var i = 0
        while (i < line.length) {
            val ch = line[i]
            when {
                ch == '"' && quoted && i + 1 < line.length && line[i + 1] == '"' -> { value.append('"'); i++ }
                ch == '"' -> quoted = !quoted
                ch == ',' && !quoted -> { cells += value.toString(); value.setLength(0) }
                else -> value.append(ch)
            }
            i++
        }
        cells += value.toString()
        return cells
    }
}
