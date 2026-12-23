package com.neern.ema34

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URLEncoder
import java.net.URL
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.spec.GCMParameterSpec
import java.security.KeyStore

/**
 * Personal-use Upstox V3 historical candle client.
 * OAuth code exchange belongs on a trusted backend; this client accepts a short-lived
 * access token supplied by the account owner and never embeds a client secret.
 */
object SecureTokenStore {
    private const val PREFS = "ema34_secure_tokens"
    private const val TOKEN_KEY = "upstox_access_token"
    private const val KEY_ALIAS = "ema34_upstox_token_key"

    fun save(context: Context, token: String) {
        require(token.isNotBlank()) { "Access token cannot be empty" }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val encrypted = cipher.doFinal(token.trim().toByteArray(Charsets.UTF_8))
        val payload = ByteArrayOutputStream().apply {
            write(cipher.iv)
            write(encrypted)
        }.toByteArray()
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(TOKEN_KEY, Base64.encodeToString(payload, Base64.NO_WRAP)).apply()
    }

    fun read(context: Context): String? {
        val encoded = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(TOKEN_KEY, null) ?: return null
        return runCatching {
            val payload = Base64.decode(encoded, Base64.NO_WRAP)
            require(payload.size > 12) { "Stored token payload is invalid" }
            val iv = payload.copyOfRange(0, 12)
            val encrypted = payload.copyOfRange(12, payload.size)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
            String(cipher.doFinal(encrypted), Charsets.UTF_8)
        }.getOrNull()
    }

    fun clear(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(TOKEN_KEY).apply()
    }

    private fun getOrCreateKey(): java.security.Key {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(KEY_ALIAS, null) as? java.security.Key)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            ).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey()
    }
}

data class UpstoxFetchResult(val candles: List<MarketCandle>, val requestCount: Int)

object UpstoxDataClient {
    private const val BASE_URL = "https://api.upstox.com/v3"

    /**
     * Downloads V3 one-minute candles in <= one-month date chunks.
     * For option history pass side=OPTION and its exact option instrument key/metadata.
     */
    fun fetchHistorical(
        accessToken: String,
        instrumentKey: String,
        fromDate: LocalDate,
        toDate: LocalDate,
        side: InstrumentSide,
        symbol: String,
        optionType: String = "",
        strike: Double? = null,
        expiry: String = ""
    ): UpstoxFetchResult {
        require(accessToken.isNotBlank()) { "Upstox access token is required" }
        require(instrumentKey.isNotBlank()) { "Instrument key is required" }
        require(!toDate.isBefore(fromDate)) { "End date must be on or after start date" }
        val all = mutableListOf<MarketCandle>()
        var requests = 0
        var cursor = fromDate
        while (!cursor.isAfter(toDate)) {
            val chunkEnd = minOf(cursor.plusMonths(1).minusDays(1), toDate)
            val encodedKey = URLEncoder.encode(instrumentKey, "UTF-8").replace("+", "%20")
            val url = "$BASE_URL/historical-candle/$encodedKey/minutes/1/$chunkEnd/$cursor"
            val json = get(url, accessToken)
            val rows = json.getJSONObject("data").getJSONArray("candles")
            for (i in 0 until rows.length()) {
                val row = rows.getJSONArray(i)
                val timestamp = OffsetDateTime.parse(row.getString(0)).toLocalDateTime()
                all += MarketCandle(
                    time = timestamp,
                    open = row.getDouble(1),
                    high = row.getDouble(2),
                    low = row.getDouble(3),
                    close = row.getDouble(4),
                    volume = row.optDouble(5, 0.0),
                    side = side,
                    symbol = symbol,
                    optionType = optionType,
                    strike = strike,
                    expiry = expiry
                )
            }
            requests++
            cursor = chunkEnd.plusDays(1)
        }
        return UpstoxFetchResult(all.distinctBy { it.time }.sortedBy { it.time }, requests)
    }

    fun fetchIntraday(
        accessToken: String,
        instrumentKey: String,
        side: InstrumentSide,
        symbol: String,
        optionType: String = "",
        strike: Double? = null,
        expiry: String = ""
    ): UpstoxFetchResult {
        require(accessToken.isNotBlank()) { "Upstox access token is required" }
        require(instrumentKey.isNotBlank()) { "Instrument key is required" }
        val encodedKey = URLEncoder.encode(instrumentKey, "UTF-8").replace("+", "%20")
        val json = get("$BASE_URL/historical-candle/intraday/$encodedKey/minutes/1", accessToken)
        val rows = json.getJSONObject("data").getJSONArray("candles")
        val candles = (0 until rows.length()).map { i ->
            val row = rows.getJSONArray(i)
            MarketCandle(
                time = OffsetDateTime.parse(row.getString(0)).toLocalDateTime(),
                open = row.getDouble(1), high = row.getDouble(2), low = row.getDouble(3),
                close = row.getDouble(4), volume = row.optDouble(5, 0.0),
                side = side, symbol = symbol, optionType = optionType, strike = strike, expiry = expiry
            )
        }
        return UpstoxFetchResult(candles.sortedBy { it.time }, 1)
    }

    private fun get(url: String, token: String): JSONObject {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 15_000
            readTimeout = 30_000
            setRequestProperty("Accept", "application/json")
            setRequestProperty("Authorization", "Bearer $token")
        }
        try {
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                val detail = runCatching { JSONObject(body).optString("message") }.getOrNull().orEmpty()
                throw IllegalStateException("Upstox HTTP $code: ${detail.ifBlank { body.take(240) }}")
            }
            val json = JSONObject(body)
            if (json.optString("status") != "success") throw IllegalStateException("Upstox response was not successful")
            return json
        } finally {
            connection.disconnect()
        }
    }
}

data class UpstoxSyncConfig(
    val spotInstrumentKey: String = "",
    val optionInstrumentKey: String = "",
    val symbol: String = "NIFTY",
    val optionType: String = "CE",
    val strike: String = "",
    val expiry: String = "",
    val fromDate: String = "",
    val toDate: String = ""
)
