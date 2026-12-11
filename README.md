# PayLink — Android app for paying and requesting with your Binance account

A native Android app (Kotlin + Jetpack Compose) that uses **your own Binance API key** to:

- **Pay with QR or link**: scan a Binance Pay QR code or paste an `app.binance.com/qr/…` link, review, confirm, done. Money comes from your Funding Wallet.
- **Request payment**: create a QR code and share link for a set amount and coin.
- **Check balance**: your Funding Wallet assets with an estimated USD total.
- **Insufficient Balance check**: before every payment the app reads your free balance for that coin. If the amount is larger, the payment is blocked and **Insufficient Balance** is shown.
- **Limits**:
  | | Per transaction | Per day |
  |---|---|---|
  | Pay | $50 | $100 |
  | Request (receive) | $50 | $100 |

  Daily limits reset at local midnight. Coins other than stablecoins are converted to USD using Binance's live price.
- **History**: every payment and request is saved in a local database on the phone (Room / SQLite). Tap sync to import your Binance Pay history too.
- **Settings**: enter your API key and secret. They're encrypted with a key in the Android Keystore and never leave the phone.

## Get the APK

Every push builds a debug APK with GitHub Actions:
**Actions → Build APK → latest run → Artifacts → `PayLink-debug-apk`**. Unzip it and install `app-debug.apk` on your phone (allow "Install unknown apps").

Or build it yourself with Android Studio (Ladybug or newer) or `./gradlew assembleDebug` (JDK 17, Android SDK 35).

## Set up your Binance account

1. Binance app → **Profile → API Management → Create API**. Turn on **Enable Reading** and the **payment** permission.
2. Binance app → **Profile → Payment → Agent Pay Settings** → complete MFA and set your single-transaction and daily limits. Without this, payments fail with `LIMIT_NOT_CONFIGURED (-7100)`.
3. Open PayLink → **Settings**, paste the key and secret, tap **Save**, then **Test**.

> Never give anyone your API secret. Don't enable withdrawal permission; this app doesn't need it.

## How it works

The payment calls are the same ones used by Binance's official [payment skill](https://github.com/binance/binance-skills-hub/tree/main/skills/binance/payment):

| Feature | Endpoint |
|---|---|
| Read QR / link | `POST bpay.binanceapi.com/binancepay/openapi/user/c2c/parseQr` |
| Pay | `POST …/user/c2c/confirmPayment`, then `…/user/c2c/queryPaymentStatus` |
| Request | `POST …/user/c2c/createReceive` |
| Balance | `POST api.binance.com/sapi/v1/asset/get-funding-asset` |
| History sync | `GET api.binance.com/sapi/v1/pay/transactions` |

Binance Pay calls are signed with HMAC-SHA512 (`timestamp\nnonce\nbody\n`), and SAPI calls with HMAC-SHA256 over the query string.

## Project layout

```
app/src/main/java/com/miraj/paylink/
  MainActivity.kt          entry point (screenshots blocked with FLAG_SECURE)
  data/Database.kt         Room database: transactions table + queries
  data/CredentialStore.kt  Keystore-encrypted API key storage
  data/Limits.kt           $50 / $100 limits
  net/BinanceClient.kt     signed Binance Pay + SAPI client
  ui/AppViewModel.kt       pay / request / balance / history logic and limit checks
  ui/Screens.kt            Home, Pay, Request, History, Settings screens
```

## Notes

- PIX (Brazil) QR codes aren't supported; only Binance Pay QR codes and links.
- Your Binance Agent Pay limits apply on top of the app's limits.
- Clearing history in Settings keeps today's transactions, so it can't be used to reset the daily limits.
