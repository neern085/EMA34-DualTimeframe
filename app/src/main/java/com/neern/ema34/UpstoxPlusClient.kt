package com.neern.ema34

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URLEncoder
import java.net.URL
import java.time.LocalDate
import java.time.OffsetDateTime

data class ExpiredOptionContract(
    val instrumentKey: String,
    val tradingSymbol: String,
    val expiry: String,
    val strike: Double,
    val optionType: String,
    val lotSize: Int
) {
    val displayLabel: String
        get() = "$tradingSymbol  •  lot $lotSize"
}

/**
 * Upstox Plus expired-derivative discovery and historical data.
 * Contract keys are discovered from the API; users never type instrument keys.
 */
object UpstoxPlusClient {
    private const val BASE = "https://api.upstox.com/v2"

    fun underlyingKey(symbol: String): String = when (symbol.uppercase()) {
        "SENSEX" -> "BSE_INDEX|SENSEX"
        else -> "NSE_INDEX|Nifty 50"
    }

    fun getExpiries(token: String, underlyingKey: String): List<String> {
        val key = enc(underlyingKey)
        val json = get("$BASE/expired-instruments/expiries?instrument_key=$key", token)
        val data = json.getJSONArray("data")
        return (0 until data.length()).map { data.getString(it) }.sortedDescending()
    }

    fun getExpiredOptionContracts(token: String, underlyingKey: String, expiry: String): List<ExpiredOptionContract> {
        val url = "$BASE/expired-instruments/option/contract?instrument_key=${enc(underlyingKey)}&expiry_date=${enc(expiry)}"
        val data = get(url, token).getJSONArray("data")
        return (0 until data.length()).map { i ->
            val item = data.getJSONObject(i)
            ExpiredOptionContract(
                instrumentKey = item.getString("instrument_key"),
                tradingSymbol = item.optString("trading_symbol", item.optString("name")),
                expiry = item.optString("expiry", expiry),
                strike = item.optDouble("strike_price"),
                optionType = item.optString("instrument_type").uppercase(),
                lotSize = item.optInt("lot_size", 0)
            )
        }.filter { it.instrumentKey.isNotBlank() && it.optionType in setOf("CE", "PE") && it.lotSize > 0 && it.strike > 0 }
            .sortedWith(compareBy<ExpiredOptionContract> { it.strike }.thenBy { it.optionType })
    }

    fun fetchExpiredOptionCandles(
        token: String,
        contract: ExpiredOptionContract,
        fromDate: LocalDate,
        toDate: LocalDate,
        symbol: String
    ): UpstoxFetchResult {
        require(!toDate.isBefore(fromDate)) { "End date must be on or after start date" }
        val url = "$BASE/expired-instruments/historical-candle/${enc(contract.instrumentKey)}/1minute/$toDate/$fromDate"
        val rows = get(url, token).getJSONObject("data").getJSONArray("candles")
        val candles = parseCandles(rows, InstrumentSide.OPTION, symbol, contract.optionType, contract.strike, contract.expiry)
        return UpstoxFetchResult(candles, 1)
    }

    private fun parseCandles(
        rows: JSONArray,
        side: InstrumentSide,
        symbol: String,
        optionType: String,
        strike: Double?,
        expiry: String
    ): List<MarketCandle> = (0 until rows.length()).map { i ->
        val row = rows.getJSONArray(i)
        MarketCandle(
            time = OffsetDateTime.parse(row.getString(0)).toLocalDateTime(),
            open = row.getDouble(1),
            high = row.getDouble(2),
            low = row.getDouble(3),
            close = row.getDouble(4),
            volume = row.optDouble(5, 0.0),
            side = side,
            symbol = symbol,
            optionType = optionType,
            strike = strike,
            expiry = expiry,
            openInterest = if (row.length() > 6) row.optDouble(6) else null
        )
    }.sortedBy { it.time }

    private fun enc(value: String): String = URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    private fun get(url: String, token: String): JSONObject {
        require(token.isNotBlank()) { "Save your Upstox access token in Settings first." }
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 15_000
            readTimeout = 45_000
            setRequestProperty("Accept", "application/json")
            setRequestProperty("Authorization", "Bearer $token")
        }
        try {
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                val detail = runCatching { JSONObject(body).optString("message") }.getOrNull().orEmpty()
                val hint = if (body.contains("UDAPI1149") || body.contains("1149")) " This endpoint requires Upstox Plus." else ""
                throw IllegalStateException("Upstox HTTP $code: ${detail.ifBlank { body.take(220) }}.$hint")
            }
            val json = JSONObject(body)
            if (json.optString("status") != "success") throw IllegalStateException("Upstox response was not successful: ${body.take(220)}")
            return json
        } finally {
            connection.disconnect()
        }
    }
}
