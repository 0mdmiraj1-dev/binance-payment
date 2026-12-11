@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.miraj.paylink.ui

import android.content.Intent
import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CallMade
import androidx.compose.material.icons.automirrored.filled.CallReceived
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import com.miraj.paylink.data.Limits
import com.miraj.paylink.data.REQUEST_CURRENCIES
import com.miraj.paylink.data.TxEntity
import com.miraj.paylink.data.TxStatus
import com.miraj.paylink.data.TxType
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class Tab(val label: String, val icon: ImageVector) {
    Home("Home", Icons.Filled.AccountBalanceWallet),
    Pay("Pay", Icons.Filled.QrCodeScanner),
    Request("Request", Icons.Filled.QrCode2),
    History("History", Icons.Filled.History),
    Settings("Settings", Icons.Filled.Settings),
}

@Composable
fun PayLinkRoot(vm: AppViewModel) {
    var tab by rememberSaveable { mutableStateOf(Tab.Home) }
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            NavigationBar(containerColor = Card) {
                Tab.entries.forEach { t ->
                    NavigationBarItem(
                        selected = tab == t,
                        onClick = { tab = t },
                        icon = { Icon(t.icon, contentDescription = t.label) },
                        label = { Text(t.label) },
                    )
                }
            }
        }
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            when (tab) {
                Tab.Home -> HomeScreen(vm, onGo = { tab = it })
                Tab.Pay -> PayScreen(vm)
                Tab.Request -> RequestScreen(vm)
                Tab.History -> HistoryScreen(vm)
                Tab.Settings -> SettingsScreen(vm)
            }
        }
    }
}

// ============================ Home ============================

@Composable
private fun HomeScreen(vm: AppViewModel, onGo: (Tab) -> Unit) {
    val payUsed by vm.payUsedToday.collectAsState()
    val receiveUsed by vm.receiveUsedToday.collectAsState()
    val b = vm.balance

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text("PayLink", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text("Uses your Binance account", color = Muted, fontSize = 13.sp)
        }

        if (!vm.hasCredentials) {
            item {
                Notice(
                    text = "Add your Binance API key and secret to get started.",
                    action = "Open Settings",
                    onAction = { onGo(Tab.Settings) },
                )
            }
        }

        item {
            Panel {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Funding Wallet", color = Muted, fontSize = 13.sp)
                        Text(
                            if (b.assets.isEmpty() && b.updatedAt == null) "—" else "≈ " + usdText(b.totalUsd),
                            fontSize = 32.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    if (b.loading) {
                        CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                    } else {
                        IconButton(onClick = { vm.refreshBalance() }) {
                            Icon(Icons.Filled.Refresh, contentDescription = "Refresh balance")
                        }
                    }
                }
                b.error?.let { Text(it, color = Danger, fontSize = 13.sp) }
                b.updatedAt?.let {
                    Text("Updated ${timeText(it)}", color = Muted, fontSize = 12.sp)
                }
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(onClick = { onGo(Tab.Pay) }, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Filled.QrCodeScanner, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp)); Text("Pay")
                    }
                    Button(
                        onClick = { onGo(Tab.Request) },
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(containerColor = Mint, contentColor = Ink),
                    ) {
                        Icon(Icons.Filled.QrCode2, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp)); Text("Request")
                    }
                }
            }
        }

        item {
            Panel {
                Text("Today's limits", fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(10.dp))
                UsageBar("Paid", payUsed, Limits.PAY_DAILY_USD, Amber)
                Spacer(Modifier.height(10.dp))
                UsageBar("Requested", receiveUsed, Limits.RECEIVE_DAILY_USD, Mint)
                Spacer(Modifier.height(8.dp))
                Text(
                    "Max ${usdText(Limits.PAY_PER_TX_USD)} per payment or request. Resets at midnight.",
                    color = Muted, fontSize = 12.sp
                )
            }
        }

        if (b.assets.isNotEmpty()) {
            item { Text("Assets", fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 4.dp)) }
            items(b.assets, key = { it.asset.asset }) { row ->
                Panel(padding = 14.dp) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CoinBadge(row.asset.asset)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(row.asset.asset, fontWeight = FontWeight.SemiBold)
                            val locked = row.asset.locked + row.asset.freeze
                            if (locked > 0) Text("Locked ${locked.toPlain()}", color = Muted, fontSize = 12.sp)
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(row.asset.free.toPlain(), fontWeight = FontWeight.SemiBold, fontFamily = FontFamily.Monospace)
                            row.usd?.let { Text("≈ " + usdText(it), color = Muted, fontSize = 12.sp) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun UsageBar(label: String, used: Double, max: Double, color: Color) {
    Row {
        Text(label, Modifier.weight(1f), fontSize = 14.sp)
        Text("${usdText(used)} / ${usdText(max)}", fontSize = 14.sp, fontFamily = FontFamily.Monospace)
    }
    Spacer(Modifier.height(6.dp))
    LinearProgressIndicator(
        progress = { (used / max).toFloat().coerceIn(0f, 1f) },
        modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
        color = if (used >= max) Danger else color,
        trackColor = CardHigh,
        drawStopIndicator = {},
    )
}

// ============================ Pay ============================

@Composable
private fun PayScreen(vm: AppViewModel) {
    val step = vm.pay
    var linkText by rememberSaveable { mutableStateOf("") }
    val scanner = rememberLauncherForScan { contents ->
        linkText = contents
        vm.startPay(contents)
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        ScreenTitle("Pay", "Scan a Binance Pay QR code or paste a payment link")

        when (step) {
            is PayStep.Idle, is PayStep.Parsing -> {
                Button(
                    onClick = { scanner() },
                    modifier = Modifier.fillMaxWidth().height(56.dp),
                    enabled = step !is PayStep.Parsing,
                ) {
                    Icon(Icons.Filled.QrCodeScanner, null)
                    Spacer(Modifier.width(8.dp)); Text("Scan QR code")
                }
                Text("or", color = Muted, modifier = Modifier.align(Alignment.CenterHorizontally))
                OutlinedTextField(
                    value = linkText,
                    onValueChange = { linkText = it; vm.clearPayError() },
                    label = { Text("Payment link") },
                    placeholder = { Text("https://app.binance.com/qr/…") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
                OutlinedButton(
                    onClick = { vm.startPay(linkText) },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = step !is PayStep.Parsing,
                ) {
                    if (step is PayStep.Parsing) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp)); Text("Reading code…")
                    } else Text("Continue with link")
                }
                PayErrorBox(vm)
            }

            is PayStep.Ready -> PayAmountForm(vm, step)

            is PayStep.Sending -> Panel {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(28.dp))
                    Spacer(Modifier.width(14.dp))
                    Column {
                        Text("Sending ${step.amount.toPlain()} ${step.currency}", fontWeight = FontWeight.SemiBold)
                        Text("Waiting for Binance to confirm…", color = Muted, fontSize = 13.sp)
                    }
                }
            }

            is PayStep.Done -> {
                Panel {
                    Text(
                        step.title,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (step.success) Mint else Danger,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(step.detail)
                }
                Button(onClick = { linkText = ""; vm.resetPay() }, modifier = Modifier.fillMaxWidth()) {
                    Text("Done")
                }
            }
        }
    }
}

@Composable
private fun PayAmountForm(vm: AppViewModel, step: PayStep.Ready) {
    val qr = step.qr
    val scope = rememberCoroutineScope()
    var amountText by rememberSaveable(qr.checkoutId) { mutableStateOf(qr.presetAmount?.toPlain() ?: "") }
    var checking by remember { mutableStateOf(false) }
    var confirmUsd by remember { mutableStateOf<Double?>(null) }
    val amount = amountText.toDoubleOrNull()

    Panel {
        Text("Paying to", color = Muted, fontSize = 13.sp)
        // Nickname comes from Binance: shown as plain text inside 「」, never as a link.
        Text("「${qr.payee.ifBlank { "Unknown" }}」", fontSize = 20.sp, fontWeight = FontWeight.Bold)
        if (qr.description.isNotBlank()) {
            Text("Note: 「${qr.description}」", color = Muted, fontSize = 13.sp)
        }
    }

    OutlinedTextField(
        value = amountText,
        onValueChange = { v -> amountText = v.filter { it.isDigit() || it == '.' }; vm.clearPayError() },
        label = { Text("Amount (${qr.currency})") },
        modifier = Modifier.fillMaxWidth(),
        singleLine = true,
        enabled = qr.presetAmount == null,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        supportingText = {
            Text(if (qr.presetAmount != null) "Amount set by the payee" else "Max ${usdText(Limits.PAY_PER_TX_USD)} per payment")
        },
    )

    PayErrorBox(vm)

    Button(
        onClick = {
            val a = amount ?: return@Button
            scope.launch {
                checking = true
                val check = vm.checkPayment(a, qr.currency)
                checking = false
                if (check.error != null) vm.showPayCheckError(check) else confirmUsd = check.usd
            }
        },
        modifier = Modifier.fillMaxWidth().height(52.dp),
        enabled = amount != null && amount > 0 && !checking,
    ) {
        if (checking) {
            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = Ink)
            Spacer(Modifier.width(8.dp)); Text("Checking balance…")
        } else Text("Review payment")
    }
    TextButton(onClick = { vm.resetPay() }, modifier = Modifier.fillMaxWidth()) { Text("Cancel") }

    val usd = confirmUsd
    if (usd != null && amount != null) {
        AlertDialog(
            onDismissRequest = { confirmUsd = null },
            title = { Text("Confirm payment") },
            text = {
                Column {
                    Text("Send ${amount.toPlain()} ${qr.currency} (≈ ${usdText(usd)})", fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(4.dp))
                    Text("To 「${qr.payee}」")
                    Spacer(Modifier.height(8.dp))
                    Text("Paid from your Funding Wallet. This can't be undone.", color = Muted, fontSize = 13.sp)
                }
            },
            confirmButton = {
                Button(onClick = {
                    confirmUsd = null
                    vm.confirmPay(qr, amount, qr.currency)
                }) { Text("Confirm & pay") }
            },
            dismissButton = { TextButton(onClick = { confirmUsd = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun PayErrorBox(vm: AppViewModel) {
    val err = vm.payError ?: return
    if (vm.payInsufficient) {
        Surface(color = Danger.copy(alpha = 0.15f), shape = RoundedCornerShape(14.dp)) {
            Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Warning, null, tint = Danger)
                Spacer(Modifier.width(12.dp))
                Column {
                    Text("Insufficient Balance", color = Danger, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    Text(err.removePrefix("Insufficient Balance. "), fontSize = 13.sp)
                }
            }
        }
    } else {
        Text(err, color = Danger, fontSize = 14.sp)
    }
}

// ============================ Request ============================

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RequestScreen(vm: AppViewModel) {
    val receiveUsed by vm.receiveUsedToday.collectAsState()
    var amountText by rememberSaveable { mutableStateOf("") }
    var currency by rememberSaveable { mutableStateOf(REQUEST_CURRENCIES.first()) }
    var note by rememberSaveable { mutableStateOf("") }
    var menuOpen by remember { mutableStateOf(false) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        ScreenTitle("Request payment", "Create a QR code and link anyone with Binance can pay")

        when (val step = vm.request) {
            is RequestStep.Created -> RequestResult(step, onNew = {
                amountText = ""; note = ""; vm.resetRequest()
            })

            else -> {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = amountText,
                        onValueChange = { v -> amountText = v.filter { it.isDigit() || it == '.' } },
                        label = { Text("Amount") },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    )
                    ExposedDropdownMenuBox(
                        expanded = menuOpen,
                        onExpandedChange = { menuOpen = it },
                        modifier = Modifier.width(130.dp),
                    ) {
                        OutlinedTextField(
                            value = currency,
                            onValueChange = {},
                            readOnly = true,
                            label = { Text("Coin") },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(menuOpen) },
                            modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable),
                        )
                        androidx.compose.material3.DropdownMenu(
                            expanded = menuOpen,
                            onDismissRequest = { menuOpen = false },
                        ) {
                            REQUEST_CURRENCIES.forEach { c ->
                                DropdownMenuItem(text = { Text(c) }, onClick = { currency = c; menuOpen = false })
                            }
                        }
                    }
                }
                OutlinedTextField(
                    value = note,
                    onValueChange = { if (it.length <= 80) note = it },
                    label = { Text("Note (optional)") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
                Text(
                    "Max ${usdText(Limits.RECEIVE_PER_TX_USD)} per request · " +
                        "${usdText((Limits.RECEIVE_DAILY_USD - receiveUsed).coerceAtLeast(0.0))} left today",
                    color = Muted, fontSize = 13.sp
                )
                vm.requestError?.let { Text(it, color = Danger, fontSize = 14.sp) }
                Button(
                    onClick = { vm.createRequest(amountText, currency, note) },
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                    enabled = vm.request !is RequestStep.Creating,
                    colors = ButtonDefaults.buttonColors(containerColor = Mint, contentColor = Ink),
                ) {
                    if (vm.request is RequestStep.Creating) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = Ink)
                        Spacer(Modifier.width(8.dp)); Text("Creating…")
                    } else Text("Create QR & link")
                }
            }
        }
    }
}

@Composable
private fun RequestResult(step: RequestStep.Created, onNew: () -> Unit) {
    val code = step.code
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }
    val qrBitmap = remember(code.shareLink) { qrBitmap(code.shareLink, 720) }

    Panel {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                "${code.amount?.toPlain() ?: ""} ${code.currency}".trim(),
                fontSize = 26.sp, fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(12.dp))
            if (qrBitmap != null) {
                Box(
                    Modifier.clip(RoundedCornerShape(16.dp)).background(Color.White).padding(14.dp)
                ) {
                    Image(
                        bitmap = qrBitmap.asImageBitmap(),
                        contentDescription = "Payment request QR code",
                        modifier = Modifier.size(240.dp),
                        filterQuality = FilterQuality.None,
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            Text(
                code.shareLink,
                fontFamily = FontFamily.Monospace,
                fontSize = 12.sp,
                color = Muted,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedButton(
            onClick = { clipboard.setText(AnnotatedString(code.shareLink)); copied = true },
            modifier = Modifier.weight(1f),
        ) {
            Icon(Icons.Filled.ContentCopy, null, Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp)); Text(if (copied) "Copied" else "Copy link")
        }
        Button(
            onClick = {
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, "Please pay ${code.amount?.toPlain() ?: ""} ${code.currency}: ${code.shareLink}")
                }
                context.startActivity(Intent.createChooser(send, "Share payment link"))
            },
            modifier = Modifier.weight(1f),
        ) {
            Icon(Icons.Filled.Share, null, Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp)); Text("Share")
        }
    }
    TextButton(onClick = onNew, modifier = Modifier.fillMaxWidth()) { Text("New request") }
}

// ============================ History ============================

private enum class HistoryFilter(val label: String, val types: Set<String>) {
    All("All", setOf(TxType.PAY, TxType.SENT, TxType.RECEIVED, TxType.REQUEST)),
    Sent("Sent", setOf(TxType.PAY, TxType.SENT)),
    Received("Received", setOf(TxType.RECEIVED)),
    Requests("Requests", setOf(TxType.REQUEST)),
}

@Composable
private fun HistoryScreen(vm: AppViewModel) {
    val all by vm.history.collectAsState()
    var filter by rememberSaveable { mutableStateOf(HistoryFilter.All) }
    val rows = all.filter { it.type in filter.types }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    ScreenTitle("History", "Saved on this device")
                }
                IconButton(onClick = { vm.syncHistory() }) {
                    Icon(Icons.Filled.Sync, contentDescription = "Sync from Binance")
                }
            }
            vm.syncMessage?.let { Text(it, color = Muted, fontSize = 13.sp) }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                HistoryFilter.entries.forEach { f ->
                    FilterChip(selected = filter == f, onClick = { filter = f }, label = { Text(f.label) })
                }
            }
        }
        if (rows.isEmpty()) {
            item {
                Text(
                    "No transactions yet. Payments and requests you make appear here. " +
                        "Tap sync to import your Binance Pay history.",
                    color = Muted, modifier = Modifier.padding(top = 24.dp)
                )
            }
        }
        items(rows, key = { it.id }) { tx -> HistoryRow(tx) }
    }
}

@Composable
private fun HistoryRow(tx: TxEntity) {
    val outgoing = tx.type == TxType.PAY || tx.type == TxType.SENT
    val (title, icon, tint) = when (tx.type) {
        TxType.REQUEST -> Triple("Request", Icons.Filled.QrCode2, Mint)
        TxType.RECEIVED -> Triple("Received", Icons.AutoMirrored.Filled.CallReceived, Mint)
        else -> Triple("Paid", Icons.AutoMirrored.Filled.CallMade, Amber)
    }
    Panel(padding = 14.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(38.dp).clip(CircleShape).background(tint.copy(alpha = 0.15f)),
                contentAlignment = Alignment.Center
            ) { Icon(icon, null, tint = tint, modifier = Modifier.size(20.dp)) }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    title + (tx.counterparty?.let { " · 「$it」" } ?: ""),
                    fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis
                )
                Text(
                    timeText(tx.createdAt) + (tx.note?.let { " · $it" } ?: ""),
                    color = Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    (if (outgoing) "−" else if (tx.type == TxType.RECEIVED) "+" else "") +
                        "${tx.amount.toPlain()} ${tx.currency}",
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 14.sp,
                )
                StatusLabel(tx.status)
            }
        }
        tx.errorMessage?.let { Text(it, color = Danger, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp)) }
    }
}

@Composable
private fun StatusLabel(status: String) {
    val (text, color) = when (status) {
        TxStatus.SUCCESS -> "Completed" to Mint
        TxStatus.FAILED -> "Failed" to Danger
        TxStatus.PROCESSING -> "Processing" to Amber
        TxStatus.CREATED -> "Link created" to Muted
        else -> status to Muted
    }
    Text(text, color = color, fontSize = 12.sp)
}

// ============================ Settings ============================

@Composable
private fun SettingsScreen(vm: AppViewModel) {
    var apiKey by remember { mutableStateOf("") }
    var apiSecret by remember { mutableStateOf("") }
    var showSecret by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf<String?>(null) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        ScreenTitle("Settings", "API credentials are stored encrypted on this phone only")

        Panel {
            Text("Binance API", fontWeight = FontWeight.SemiBold)
            Text(
                if (vm.hasCredentials) "Saved key: ${vm.maskedKey}" else "No key saved",
                color = if (vm.hasCredentials) Mint else Muted, fontSize = 13.sp
            )
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = apiKey,
                onValueChange = { apiKey = it.trim() },
                label = { Text(if (vm.hasCredentials) "New API key" else "API key") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = apiSecret,
                onValueChange = { apiSecret = it.trim() },
                label = { Text(if (vm.hasCredentials) "New API secret" else "API secret") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                visualTransformation = if (showSecret) VisualTransformation.None else PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                trailingIcon = {
                    IconButton(onClick = { showSecret = !showSecret }) {
                        Icon(if (showSecret) Icons.Filled.VisibilityOff else Icons.Filled.Visibility, "Show secret")
                    }
                },
            )
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = { vm.saveCredentials(apiKey, apiSecret); apiKey = ""; apiSecret = "" },
                    modifier = Modifier.weight(1f),
                    enabled = apiKey.isNotBlank() && apiSecret.isNotBlank(),
                ) { Text("Save") }
                OutlinedButton(
                    onClick = { vm.testConnection() },
                    modifier = Modifier.weight(1f),
                    enabled = vm.hasCredentials,
                ) { Text("Test") }
            }
            vm.settingsMessage?.let {
                Spacer(Modifier.height(8.dp)); Text(it, fontSize = 13.sp, color = Muted)
            }
        }

        Panel {
            Text("How to get a key", fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            listOf(
                "Binance app → Profile → API Management → Create API.",
                "Turn on Enable Reading and the payment permission.",
                "Binance app → Profile → Payment → Agent Pay Settings: set your single and daily limits (needs MFA).",
                "Paste the key and secret above. Never share them.",
            ).forEachIndexed { i, s ->
                Text("${i + 1}. $s", fontSize = 13.sp, color = Muted, modifier = Modifier.padding(vertical = 2.dp))
            }
        }

        Panel {
            Text("Limits in this app", fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            LimitLine("Pay, per payment", Limits.PAY_PER_TX_USD)
            LimitLine("Pay, per day", Limits.PAY_DAILY_USD)
            HorizontalDivider(Modifier.padding(vertical = 6.dp), color = MaterialTheme.colorScheme.outline)
            LimitLine("Request, per request", Limits.RECEIVE_PER_TX_USD)
            LimitLine("Request, per day", Limits.RECEIVE_DAILY_USD)
            Spacer(Modifier.height(6.dp))
            Text("Your Binance Agent Pay limits also apply.", color = Muted, fontSize = 12.sp)
        }

        Panel {
            Text("Data", fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = { confirmClear = "history" }, modifier = Modifier.fillMaxWidth()) {
                Text("Clear transaction history")
            }
            OutlinedButton(
                onClick = { confirmClear = "keys" },
                modifier = Modifier.fillMaxWidth(),
                enabled = vm.hasCredentials,
                colors = ButtonDefaults.outlinedButtonColors(contentColor = Danger),
            ) { Text("Remove API credentials") }
        }
    }

    confirmClear?.let { what ->
        AlertDialog(
            onDismissRequest = { confirmClear = null },
            title = { Text(if (what == "keys") "Remove API credentials?" else "Clear history?") },
            text = {
                Text(
                    if (what == "keys") "You'll need to paste your key and secret again to use the app."
                    else "This deletes history saved on this phone before today. Today's transactions stay " +
                        "so the daily limits keep working. Nothing changes on Binance."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    if (what == "keys") vm.clearCredentials() else vm.clearHistory()
                    confirmClear = null
                }) { Text("Remove", color = Danger) }
            },
            dismissButton = { TextButton(onClick = { confirmClear = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun LimitLine(label: String, value: Double) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Text(label, Modifier.weight(1f), fontSize = 14.sp)
        Text(usdText(value), fontFamily = FontFamily.Monospace, fontSize = 14.sp)
    }
}

// ============================ Shared pieces ============================

@Composable
private fun ScreenTitle(title: String, subtitle: String) {
    Column {
        Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text(subtitle, color = Muted, fontSize = 13.sp)
    }
}

@Composable
private fun Panel(padding: androidx.compose.ui.unit.Dp = 18.dp, content: @Composable () -> Unit) {
    Surface(color = Card, shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(padding)) { content() }
    }
}

@Composable
private fun Notice(text: String, action: String, onAction: () -> Unit) {
    Surface(
        color = Amber.copy(alpha = 0.12f),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth().clickable(onClick = onAction)
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(text)
            Spacer(Modifier.height(4.dp))
            Text(action, color = Amber, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun CoinBadge(asset: String) {
    Box(
        Modifier.size(36.dp).clip(CircleShape).background(CardHigh),
        contentAlignment = Alignment.Center
    ) {
        Text(asset.take(1), fontWeight = FontWeight.Bold, color = Amber)
    }
}

/** Opens the QR scanner and returns a function that launches it. */
@Composable
private fun rememberLauncherForScan(onResult: (String) -> Unit): () -> Unit {
    val launcher = androidx.activity.compose.rememberLauncherForActivityResult(ScanContract()) { result ->
        result.contents?.let(onResult)
    }
    return {
        launcher.launch(
            ScanOptions()
                .setDesiredBarcodeFormats(ScanOptions.QR_CODE)
                .setPrompt("Point at a Binance Pay QR code")
                .setBeepEnabled(false)
                .setOrientationLocked(false)
        )
    }
}

private fun qrBitmap(text: String, size: Int): Bitmap? = try {
    val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size, mapOf(EncodeHintType.MARGIN to 0))
    val pixels = IntArray(size * size) { i ->
        if (matrix[i % size, i / size]) android.graphics.Color.BLACK else android.graphics.Color.WHITE
    }
    Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
} catch (e: Exception) {
    null
}

private fun timeText(millis: Long): String =
    SimpleDateFormat("d MMM, h:mm a", Locale.getDefault()).format(Date(millis))
