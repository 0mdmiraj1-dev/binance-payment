package com.miraj.paylink.data

import java.time.LocalDate
import java.time.ZoneId

/** Spending and receiving caps, in US dollars. */
object Limits {
    const val PAY_PER_TX_USD = 50.0
    const val PAY_DAILY_USD = 100.0
    const val RECEIVE_PER_TX_USD = 50.0
    const val RECEIVE_DAILY_USD = 100.0

    /** Start of today on the phone's clock, in epoch millis. Daily limits reset at local midnight. */
    fun startOfToday(): Long =
        LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
}

/** Coins treated as worth exactly one US dollar. */
val STABLECOINS = setOf("USDT", "USDC", "FDUSD", "TUSD", "DAI", "USDP", "USD1", "BUSD")

/** Currencies offered when creating a request. */
val REQUEST_CURRENCIES = listOf("USDT", "USDC", "FDUSD", "BTC", "ETH", "BNB")
