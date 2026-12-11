package com.miraj.paylink.net

import com.miraj.paylink.data.Credentials
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.security.SecureRandom
import java.util.concurrent.TimeUnit
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/** An error from Binance, with the numeric code when there is one. */
class BinanceException(val code: Int?, message: String) : Exception(message)

// ---------- Models ----------

data class ParsedQr(
    val checkoutId: String,
    val bizType: String,
    val payee: String,
    val currency: String,
    val currencyFixed: Boolean,
    val presetAmount: Double?,
    val description: String,
    val singleLimitUsd: Double?,
    val dailyLimitUsd: Double?,
)

data class ConfirmResult(
    val payOrderId: String,
    val status: String,
    val usdAmount: Double?,
)

data class ReceiveCode(
    val shareLink: String,
    val qrImageUrl: String?,
    val currency: String,
    val amount: Double?,
)

data class FundingAsset(
    val asset: String,
    val free: Double,
    val locked: Double,
    val freeze: Double,
)

data class PayHistoryItem(
    val transactionId: String,
    val orderType: String,
    val time: Long,
    val amount: Double,
    val currency: String,
    val counterparty: String?,
)

/**
 * Talks to two Binance APIs with the same personal API key:
 *  - Binance Pay user OpenAPI (bpay.binanceapi.com), the same endpoints the official
 *    Binance payment skill uses: parse QR, confirm payment, query status, create receive code.
 *    Signed with HMAC-SHA512 over "timestamp\nnonce\nbody\n".
 *  - Binance SAPI (api.binance.com) for the Funding Wallet balance and Pay history.
 *    Signed with HMAC-SHA256 over the query string.
 */
class BinanceClient(private val credentials: () -> Credentials) {

    private val http = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    private val random = SecureRandom()
    private val json = "application/json; charset=utf-8".toMediaType()
    @Volatile private var serverTimeOffset: Long? = null

    // ================= Binance Pay (send / receive) =================

    suspend fun parseQr(rawQr: String): ParsedQr {
        val d = payPost("/binancepay/openapi/user/c2c/parseQr", JSONObject().put("rawQr", rawQr))
            ?: throw BinanceException(null, "Empty response from Binance")
        return ParsedQr(
            checkoutId = d.optString("checkoutId"),
            bizType = d.optString("bizType").ifBlank { "C2C_QR_CODE" },
            payee = d.optString("nickname"),
            currency = d.optString("currency").ifBlank { "USDT" },
            currencyFixed = d.optBoolean("currencyFixed", false),
            presetAmount = if (d.optBoolean("hasPresetAmount", false)) d.optDoubleOrNull("amount") else null,
            description = d.optString("description"),
            singleLimitUsd = d.optDoubleOrNull("singleTransactionLimit"),
            dailyLimitUsd = d.optDoubleOrNull("dailyLimit"),
        )
    }

    suspend fun confirmPayment(qr: ParsedQr, amount: Double, currency: String): ConfirmResult {
        val body = JSONObject()
            .put("checkoutId", qr.checkoutId)
            .put("bizType", qr.bizType)
            .put("currency", currency)
            .put("amount", amount)
        val d = payPost("/binancepay/openapi/user/c2c/confirmPayment", body)
            ?: throw BinanceException(null, "Empty response from Binance")
        return ConfirmResult(
            payOrderId = d.optString("payOrderId"),
            status = d.optString("status"),
            usdAmount = d.optDoubleOrNull("usdAmount"),
        )
    }

    /** Returns SUCCESS, FAILED or a processing status. */
    suspend fun queryPaymentStatus(payOrderId: String, bizType: String): String {
        val body = JSONObject().put("payOrderId", payOrderId).put("bizType", bizType)
        val d = payPost("/binancepay/openapi/user/c2c/queryPaymentStatus", body)
        return d?.optString("status").orEmpty()
    }

    suspend fun createReceive(currency: String, amount: Double, note: String?): ReceiveCode {
        val body = JSONObject().put("currency", currency).put("amount", amount.toPlainString())
        if (!note.isNullOrBlank()) body.put("description", note)
        val d = payPost("/binancepay/openapi/user/c2c/createReceive", body)
            ?: throw BinanceException(null, "Empty response from Binance")
        return ReceiveCode(
            shareLink = d.optString("shareLink"),
            qrImageUrl = d.optString("qrImageUrl").ifBlank { null },
            currency = d.optString("currency").ifBlank { currency },
            amount = d.optDoubleOrNull("amount") ?: amount,
        )
    }

    private suspend fun payPost(path: String, body: JSONObject): JSONObject? = withContext(Dispatchers.IO) {
        val creds = requireCreds()
        val bodyJson = body.toString()
        val timestamp = System.currentTimeMillis()
        val nonce = ByteArray(16).also { random.nextBytes(it) }.toHex()
        val payload = "$timestamp\n$nonce\n$bodyJson\n"
        val signature = hmac("HmacSHA512", creds.apiSecret, payload).uppercase()

        val request = Request.Builder()
            .url(PAY_BASE + path)
            .post(bodyJson.toRequestBody(json))
            .header("Accept", "application/json")
            .header("BinancePay-Timestamp", timestamp.toString())
            .header("BinancePay-Nonce", nonce)
            .header("BinancePay-Certificate-SN", creds.apiKey)
            .header("BinancePay-Signature", signature)
            .build()

        http.newCall(request).execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            val obj = try { JSONObject(text) } catch (e: Exception) {
                throw BinanceException(resp.code, "HTTP ${resp.code}: ${text.take(200)}")
            }
            val code = obj.optString("code")
            if (obj.optString("status") == "SUCCESS" && code == "000000") {
                obj.optJSONObject("data")
            } else {
                throw BinanceException(
                    code.toIntOrNull(),
                    obj.optString("errorMessage").ifBlank { "Request failed ($code)" }
                )
            }
        }
    }

    // ================= SAPI (balance / history) =================

    suspend fun fundingAssets(): List<FundingAsset> {
        val text = sapi("POST", "/sapi/v1/asset/get-funding-asset", linkedMapOf())
        val arr = JSONArray(text)
        return (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            FundingAsset(
                asset = o.optString("asset"),
                free = o.optString("free").toDoubleOrNull() ?: 0.0,
                locked = o.optString("locked").toDoubleOrNull() ?: 0.0,
                freeze = o.optString("freeze").toDoubleOrNull() ?: 0.0,
            )
        }.filter { it.free + it.locked + it.freeze > 0.0 }
    }

    /** Free Funding Wallet balance of one asset (0 when the asset is not held). */
    suspend fun freeBalance(asset: String): Double {
        val text = sapi("POST", "/sapi/v1/asset/get-funding-asset", linkedMapOf("asset" to asset))
        val arr = JSONArray(text)
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            if (o.optString("asset").equals(asset, ignoreCase = true)) {
                return o.optString("free").toDoubleOrNull() ?: 0.0
            }
        }
        return 0.0
    }

    suspend fun payHistory(startTime: Long? = null, limit: Int = 100): List<PayHistoryItem> {
        val params = linkedMapOf("limit" to limit.toString())
        if (startTime != null) params["startTime"] = startTime.toString()
        val text = sapi("GET", "/sapi/v1/pay/transactions", params)
        val obj = JSONObject(text)
        val arr = obj.optJSONArray("data") ?: return emptyList()
        return (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            val amount = o.optString("amount").toDoubleOrNull() ?: 0.0
            val other = if (amount < 0) o.optJSONObject("receiverInfo") else o.optJSONObject("payerInfo")
            PayHistoryItem(
                transactionId = o.optString("transactionId"),
                orderType = o.optString("orderType"),
                time = o.optLong("transactionTime"),
                amount = amount,
                currency = o.optString("currency"),
                counterparty = other?.optString("name")?.ifBlank { null },
            )
        }
    }

    /** Last price in USDT for every symbol, from the public ticker. */
    suspend fun usdtPrices(): Map<String, Double> = withContext(Dispatchers.IO) {
        val req = Request.Builder().url("$SAPI_BASE/api/v3/ticker/price").get().build()
        http.newCall(req).execute().use { resp ->
            val arr = JSONArray(resp.body?.string().orEmpty())
            val map = HashMap<String, Double>()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val symbol = o.optString("symbol")
                if (symbol.endsWith("USDT")) {
                    o.optString("price").toDoubleOrNull()?.let { map[symbol.removeSuffix("USDT")] = it }
                }
            }
            map
        }
    }

    suspend fun usdtPrice(asset: String): Double? = withContext(Dispatchers.IO) {
        val req = Request.Builder().url("$SAPI_BASE/api/v3/ticker/price?symbol=${asset.uppercase()}USDT").get().build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return@withContext null
            JSONObject(resp.body?.string().orEmpty()).optString("price").toDoubleOrNull()
        }
    }

    private suspend fun sapi(method: String, path: String, params: LinkedHashMap<String, String>): String =
        withContext(Dispatchers.IO) {
            val creds = requireCreds()
            params["recvWindow"] = "10000"
            params["timestamp"] = (System.currentTimeMillis() + timeOffset()).toString()
            val query = params.entries.joinToString("&") { "${it.key}=${it.value}" }
            val signature = hmac("HmacSHA256", creds.apiSecret, query)
            val url = "$SAPI_BASE$path?$query&signature=$signature"
            val builder = Request.Builder().url(url).header("X-MBX-APIKEY", creds.apiKey)
            if (method == "POST") builder.post(ByteArray(0).toRequestBody(null)) else builder.get()

            http.newCall(builder.build()).execute().use { resp ->
                val text = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    val err = try { JSONObject(text) } catch (e: Exception) { null }
                    val code = err?.optInt("code")
                    if (code == -1021) serverTimeOffset = null // clock drift; resync next call
                    throw BinanceException(code, err?.optString("msg")?.ifBlank { null } ?: "HTTP ${resp.code}")
                }
                text
            }
        }

    private fun timeOffset(): Long {
        serverTimeOffset?.let { return it }
        return try {
            val req = Request.Builder().url("$SAPI_BASE/api/v3/time").get().build()
            http.newCall(req).execute().use { resp ->
                val server = JSONObject(resp.body?.string().orEmpty()).optLong("serverTime")
                (server - System.currentTimeMillis()).also { serverTimeOffset = it }
            }
        } catch (e: Exception) {
            0L
        }
    }

    private fun requireCreds(): Credentials {
        val c = credentials()
        if (!c.isComplete) throw BinanceException(null, "Add your API key and secret in Settings first.")
        return c
    }

    private fun hmac(algorithm: String, secret: String, data: String): String {
        val mac = Mac.getInstance(algorithm)
        mac.init(SecretKeySpec(secret.toByteArray(Charsets.UTF_8), algorithm))
        return mac.doFinal(data.toByteArray(Charsets.UTF_8)).toHex()
    }

    companion object {
        const val PAY_BASE = "https://bpay.binanceapi.com"
        const val SAPI_BASE = "https://api.binance.com"
    }
}

private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }

private fun JSONObject.optDoubleOrNull(key: String): Double? {
    if (!has(key) || isNull(key)) return null
    return optString(key).toDoubleOrNull()
}

fun Double.toPlainString(): String = java.math.BigDecimal.valueOf(this).stripTrailingZeros().toPlainString()
