package com.miraj.paylink.ui

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.miraj.paylink.data.AppDatabase
import com.miraj.paylink.data.CredentialStore
import com.miraj.paylink.data.Credentials
import com.miraj.paylink.data.Limits
import com.miraj.paylink.data.STABLECOINS
import com.miraj.paylink.data.TxEntity
import com.miraj.paylink.data.TxStatus
import com.miraj.paylink.data.TxType
import com.miraj.paylink.net.BinanceClient
import com.miraj.paylink.net.BinanceException
import com.miraj.paylink.net.FundingAsset
import com.miraj.paylink.net.ParsedQr
import com.miraj.paylink.net.ReceiveCode
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class AssetRow(val asset: FundingAsset, val usd: Double?)

data class BalanceState(
    val loading: Boolean = false,
    val assets: List<AssetRow> = emptyList(),
    val totalUsd: Double = 0.0,
    val error: String? = null,
    val updatedAt: Long? = null,
)

sealed interface PayStep {
    data object Idle : PayStep
    data object Parsing : PayStep
    /** QR parsed; waiting for amount and confirmation. */
    data class Ready(val qr: ParsedQr, val rawQr: String) : PayStep
    data class Sending(val qr: ParsedQr, val amount: Double, val currency: String) : PayStep
    data class Done(val success: Boolean, val title: String, val detail: String) : PayStep
}

sealed interface RequestStep {
    data object Idle : RequestStep
    data object Creating : RequestStep
    data class Created(val code: ReceiveCode) : RequestStep
}

/** Result of checking a payment before asking the user to confirm it. */
data class PayCheck(val usd: Double, val error: String? = null, val insufficient: Boolean = false)

@OptIn(ExperimentalCoroutinesApi::class)
class AppViewModel(app: Application) : AndroidViewModel(app) {

    private val store = CredentialStore(app)
    private val dao = AppDatabase.get(app).txDao()
    private var credentials: Credentials = store.load()
    private val client = BinanceClient { credentials }

    var hasCredentials by mutableStateOf(credentials.isComplete)
        private set
    var maskedKey by mutableStateOf(mask(credentials.apiKey))
        private set

    var balance by mutableStateOf(BalanceState())
        private set
    var pay by mutableStateOf<PayStep>(PayStep.Idle)
        private set
    var payError by mutableStateOf<String?>(null)
        private set
    var payInsufficient by mutableStateOf(false)
        private set
    var request by mutableStateOf<RequestStep>(RequestStep.Idle)
        private set
    var requestError by mutableStateOf<String?>(null)
        private set
    var syncMessage by mutableStateOf<String?>(null)
        private set
    var settingsMessage by mutableStateOf<String?>(null)
        private set

    private val dayStart = MutableStateFlow(Limits.startOfToday())

    val history: StateFlow<List<TxEntity>> =
        dao.observeAll().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val payUsedToday: StateFlow<Double> = dayStart.flatMapLatest {
        dao.observeUsdSince(listOf(TxType.PAY), listOf(TxStatus.PROCESSING, TxStatus.SUCCESS), it)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0.0)

    val receiveUsedToday: StateFlow<Double> = dayStart.flatMapLatest {
        dao.observeUsdSince(listOf(TxType.REQUEST), listOf(TxStatus.CREATED), it)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0.0)

    private var priceCache: Map<String, Double> = emptyMap()

    init {
        if (hasCredentials) {
            refreshBalance()
            viewModelScope.launch { reconcilePending() }
        }
    }

    // ---------------- Settings ----------------

    fun saveCredentials(apiKey: String, apiSecret: String) {
        val c = Credentials(apiKey.trim(), apiSecret.trim())
        if (!c.isComplete) {
            settingsMessage = "Enter both the API key and the secret."
            return
        }
        store.save(c)
        credentials = c
        hasCredentials = true
        maskedKey = mask(c.apiKey)
        settingsMessage = "Saved on this device (encrypted)."
        refreshBalance()
    }

    fun testConnection() {
        viewModelScope.launch {
            settingsMessage = "Testing…"
            settingsMessage = try {
                val assets = client.fundingAssets()
                "Connected. Funding Wallet has ${assets.size} asset(s)."
            } catch (e: Exception) {
                "Connection failed: ${friendly(e)}"
            }
        }
    }

    fun clearCredentials() {
        store.clear()
        credentials = Credentials("", "")
        hasCredentials = false
        maskedKey = ""
        balance = BalanceState()
        settingsMessage = "API credentials removed from this device."
    }

    fun clearHistory() {
        viewModelScope.launch {
            dao.clearBefore(Limits.startOfToday())
            settingsMessage = "History cleared. Today's transactions are kept for the daily limits."
        }
    }

    // ---------------- Balance ----------------

    fun refreshBalance() {
        dayStart.value = Limits.startOfToday()
        if (!hasCredentials) return
        viewModelScope.launch {
            balance = balance.copy(loading = true, error = null)
            try {
                val assets = client.fundingAssets()
                priceCache = runCatching { client.usdtPrices() }.getOrDefault(priceCache)
                val rows = assets.map { a ->
                    val total = a.free + a.locked + a.freeze
                    AssetRow(a, usdValue(a.asset, total))
                }.sortedByDescending { it.usd ?: 0.0 }
                balance = BalanceState(
                    assets = rows,
                    totalUsd = rows.sumOf { it.usd ?: 0.0 },
                    updatedAt = System.currentTimeMillis(),
                )
            } catch (e: Exception) {
                balance = balance.copy(loading = false, error = friendly(e))
            }
        }
    }

    private fun usdValue(asset: String, amount: Double): Double? = when {
        asset.uppercase() in STABLECOINS -> amount
        else -> priceCache[asset.uppercase()]?.let { it * amount }
    }

    /**
     * USD value used to enforce limits. Stablecoins are 1:1; any other coin gets a fresh
     * price from Binance every time (never the cached one), or null if none is available.
     */
    private suspend fun toUsd(asset: String, amount: Double): Double? {
        if (asset.uppercase() in STABLECOINS) return amount
        val price = runCatching { client.usdtPrice(asset) }.getOrNull() ?: return null
        priceCache = priceCache + (asset.uppercase() to price)
        return price * amount
    }

    // ---------------- Pay ----------------

    fun startPay(rawQr: String) {
        val raw = rawQr.trim()
        payError = null
        payInsufficient = false
        if (raw.isEmpty()) {
            payError = "Scan a QR code or paste a payment link."
            return
        }
        if (raw.contains("br.gov.bcb.pix", ignoreCase = true)) {
            payError = "PIX codes are not supported in this app. Use a Binance Pay QR code or link."
            return
        }
        if (!hasCredentials) {
            payError = "Add your API key and secret in Settings first."
            return
        }
        viewModelScope.launch {
            pay = PayStep.Parsing
            try {
                val qr = client.parseQr(raw)
                pay = PayStep.Ready(qr, raw)
            } catch (e: Exception) {
                pay = PayStep.Idle
                payError = friendly(e)
            }
        }
    }

    /** Checks limits and balance. The UI asks for confirmation only when this passes. */
    suspend fun checkPayment(amount: Double, currency: String): PayCheck {
        dayStart.value = Limits.startOfToday()
        if (amount <= 0.0 || amount.isNaN()) return PayCheck(0.0, "Enter an amount greater than 0.")
        val usd = toUsd(currency, amount)
            ?: return PayCheck(0.0, "Couldn't get a USD price for $currency, so the limit can't be checked.")
        if (usd > Limits.PAY_PER_TX_USD + 1e-9) {
            return PayCheck(usd, "This is ${usdText(usd)}. The limit is ${usdText(Limits.PAY_PER_TX_USD)} per payment.")
        }
        val used = dao.usdSince(listOf(TxType.PAY), listOf(TxStatus.PROCESSING, TxStatus.SUCCESS), Limits.startOfToday())
        if (used + usd > Limits.PAY_DAILY_USD + 1e-9) {
            val left = (Limits.PAY_DAILY_USD - used).coerceAtLeast(0.0)
            return PayCheck(usd, "Daily pay limit is ${usdText(Limits.PAY_DAILY_USD)}. You have ${usdText(left)} left today.")
        }
        val free = try {
            client.freeBalance(currency)
        } catch (e: Exception) {
            return PayCheck(usd, "Couldn't check your balance: ${friendly(e)}")
        }
        if (amount > free + 1e-12) {
            return PayCheck(usd, "Insufficient Balance. You have ${free.toPlain()} $currency in your Funding Wallet.", insufficient = true)
        }
        return PayCheck(usd)
    }

    fun showPayCheckError(check: PayCheck) {
        payError = check.error
        payInsufficient = check.insufficient
    }

    fun clearPayError() {
        payError = null
        payInsufficient = false
    }

    /** Called only after the user taps Confirm in the confirmation dialog. */
    fun confirmPay(qr: ParsedQr, amount: Double, currency: String) {
        // Take the guard synchronously, before any suspension, so a second tap can't get past it.
        // Sending also hides Cancel in the UI.
        if (pay !is PayStep.Ready) return
        val ready = pay
        pay = PayStep.Sending(qr, amount, currency)
        viewModelScope.launch {
            // Re-check right before sending in case the balance, price or usage changed.
            val check = checkPayment(amount, currency)
            if (check.error != null) {
                pay = ready
                showPayCheckError(check)
                return@launch
            }
            // Save the attempt first so it counts toward today's limit even if the app loses
            // the response after Binance has accepted the payment.
            val rowId = dao.insert(
                TxEntity(
                    type = TxType.PAY,
                    status = TxStatus.PROCESSING,
                    amount = amount,
                    currency = currency,
                    usdAmount = check.usd,
                    counterparty = qr.payee,
                    note = qr.description.ifBlank { null },
                    bizType = qr.bizType,
                )
            )
            val result = try {
                client.confirmPayment(qr, amount, currency)
            } catch (e: BinanceException) {
                // Binance answered and refused: nothing was paid.
                dao.get(rowId)?.let { dao.update(it.copy(status = TxStatus.FAILED, errorMessage = friendly(e))) }
                val insufficient = e.code == -7110
                pay = PayStep.Done(false, if (insufficient) "Insufficient Balance" else "Payment failed", friendly(e))
                refreshBalance()
                return@launch
            } catch (e: Exception) {
                // No answer (timeout, dropped connection): the payment may or may not have gone through.
                dao.get(rowId)?.let {
                    dao.update(it.copy(errorMessage = "Outcome unknown: ${friendly(e)}. Check the Binance app before paying again."))
                }
                pay = PayStep.Done(
                    false,
                    "Status unknown",
                    "The connection dropped before Binance replied, so the payment may have gone through. " +
                        "Check Pay history in the Binance app before trying again. It still counts toward today's limit."
                )
                refreshBalance()
                return@launch
            }

            dao.get(rowId)?.let {
                dao.update(it.copy(externalId = result.payOrderId.ifBlank { null }, usdAmount = result.usdAmount ?: check.usd))
            }
            when (poll(result.payOrderId, qr.bizType)) {
                "SUCCESS" -> {
                    dao.get(rowId)?.let { dao.update(it.copy(status = TxStatus.SUCCESS)) }
                    pay = PayStep.Done(true, "Payment sent", "${amount.toPlain()} $currency to 「${qr.payee}」\nOrder ${result.payOrderId}")
                }
                "FAILED", "FAIL" -> {
                    dao.get(rowId)?.let { dao.update(it.copy(status = TxStatus.FAILED, errorMessage = "Payment failed")) }
                    pay = PayStep.Done(false, "Payment failed", "Binance reported the payment as failed. No money should have left your wallet.")
                }
                else -> {
                    pay = PayStep.Done(false, "Still processing", "Binance hasn't confirmed it yet. Open History and tap sync to update it.\nOrder ${result.payOrderId}")
                }
            }
            refreshBalance()
        }
    }

    /** Looks up payments still marked PROCESSING and records their final status. */
    private suspend fun reconcilePending(): Int {
        var updated = 0
        for (tx in dao.byTypeAndStatus(TxType.PAY, TxStatus.PROCESSING)) {
            val orderId = tx.externalId ?: continue // no order id: outcome unknown, left for the user to check
            val status = runCatching { client.queryPaymentStatus(orderId, tx.bizType ?: "C2C_QR_CODE") }.getOrNull()
            when (status) {
                "SUCCESS" -> { dao.update(tx.copy(status = TxStatus.SUCCESS)); updated++ }
                "FAILED", "FAIL" -> { dao.update(tx.copy(status = TxStatus.FAILED, errorMessage = "Payment failed")); updated++ }
            }
        }
        return updated
    }

    private suspend fun poll(payOrderId: String, bizType: String): String {
        repeat(30) {
            delay(2000)
            val status = runCatching { client.queryPaymentStatus(payOrderId, bizType) }.getOrNull()
            if (status == "SUCCESS" || status == "FAILED" || status == "FAIL") return status
        }
        return "PROCESSING"
    }

    fun resetPay() {
        pay = PayStep.Idle
        clearPayError()
    }

    // ---------------- Request ----------------

    fun createRequest(amountText: String, currency: String, note: String) {
        requestError = null
        val amount = amountText.trim().toDoubleOrNull()
        if (amount == null || amount <= 0.0) {
            requestError = "Enter an amount greater than 0."
            return
        }
        if (!hasCredentials) {
            requestError = "Add your API key and secret in Settings first."
            return
        }
        viewModelScope.launch {
            request = RequestStep.Creating
            dayStart.value = Limits.startOfToday()
            val usd = toUsd(currency, amount)
            val error = when {
                usd == null -> "Couldn't get a USD price for $currency, so the limit can't be checked."
                usd > Limits.RECEIVE_PER_TX_USD + 1e-9 ->
                    "This is ${usdText(usd)}. The limit is ${usdText(Limits.RECEIVE_PER_TX_USD)} per request."
                else -> {
                    val used = dao.usdSince(listOf(TxType.REQUEST), listOf(TxStatus.CREATED), Limits.startOfToday())
                    if (used + usd > Limits.RECEIVE_DAILY_USD + 1e-9) {
                        val left = (Limits.RECEIVE_DAILY_USD - used).coerceAtLeast(0.0)
                        "Daily receive limit is ${usdText(Limits.RECEIVE_DAILY_USD)}. You have ${usdText(left)} left today."
                    } else null
                }
            }
            if (error != null) {
                request = RequestStep.Idle
                requestError = error
                return@launch
            }
            try {
                val code = client.createReceive(currency, amount, note.ifBlank { null })
                dao.insert(
                    TxEntity(
                        externalId = code.shareLink.ifBlank { null },
                        type = TxType.REQUEST,
                        status = TxStatus.CREATED,
                        amount = amount,
                        currency = currency,
                        usdAmount = usd!!,
                        note = note.ifBlank { null },
                        link = code.shareLink,
                    )
                )
                request = RequestStep.Created(code)
            } catch (e: Exception) {
                request = RequestStep.Idle
                requestError = friendly(e)
            }
        }
    }

    fun resetRequest() {
        request = RequestStep.Idle
        requestError = null
    }

    // ---------------- History sync ----------------

    fun syncHistory() {
        if (!hasCredentials) {
            syncMessage = "Add your API key and secret in Settings first."
            return
        }
        viewModelScope.launch {
            syncMessage = "Syncing…"
            try {
                val items = client.payHistory(limit = 100)
                if (priceCache.isEmpty()) priceCache = runCatching { client.usdtPrices() }.getOrDefault(emptyMap())
                val rows = items.filter { it.transactionId.isNotBlank() }.map {
                    val abs = kotlin.math.abs(it.amount)
                    TxEntity(
                        externalId = it.transactionId,
                        type = if (it.amount < 0) TxType.SENT else TxType.RECEIVED,
                        status = TxStatus.SUCCESS,
                        amount = abs,
                        currency = it.currency,
                        usdAmount = usdValue(it.currency, abs) ?: 0.0,
                        counterparty = it.counterparty,
                        note = it.orderType,
                        createdAt = it.time,
                    )
                }
                val added = dao.insertIgnore(rows).count { it != -1L }
                val resolved = reconcilePending()
                syncMessage = "Synced. $added new transaction(s)" +
                    (if (resolved > 0) ", $resolved pending payment(s) updated." else ".")
            } catch (e: Exception) {
                syncMessage = "Sync failed: ${friendly(e)}"
            }
        }
    }

    // ---------------- Helpers ----------------

    private fun friendly(e: Exception): String {
        if (e is BinanceException) {
            return when (e.code) {
                -7100 -> "Payment limits aren't set up. In the Binance app go to Profile > Payment > Agent Pay Settings and set them."
                -7101 -> "Over your Binance single-payment limit. Pay manually in the Binance app."
                -7102 -> "Over your Binance daily payment limit. Pay manually in the Binance app."
                -7110 -> "Insufficient Balance in your Binance account."
                -7130 -> "This isn't a valid Binance Pay QR code or link."
                -7131 -> "This payment code is invalid or expired. Ask for a new one."
                -2015, -2014, -1022 -> "Binance rejected the API key (wrong key, missing permission, or IP restriction)."
                else -> e.message ?: "Unknown error"
            }
        }
        return when (e) {
            is java.net.UnknownHostException -> "No internet connection."
            is java.net.SocketTimeoutException -> "Binance took too long to respond. Try again."
            else -> e.message ?: e.javaClass.simpleName
        }
    }

    private fun mask(key: String): String =
        if (key.length <= 8) (if (key.isEmpty()) "" else "••••") else key.take(4) + "••••" + key.takeLast(4)
}

fun usdText(v: Double): String = "$" + String.format(java.util.Locale.US, "%.2f", v)

fun Double.toPlain(): String = java.math.BigDecimal.valueOf(this).stripTrailingZeros().toPlainString()
