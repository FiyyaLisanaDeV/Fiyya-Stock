package dev.fiyya.stockengine.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.HealthAndSafety
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.fiyya.stockengine.data.remote.InitialHoldingInput
import dev.fiyya.stockengine.data.remote.MacroUpdateRequest
import dev.fiyya.stockengine.data.remote.OverviewResponse
import dev.fiyya.stockengine.data.repository.UiDataState
import dev.fiyya.stockengine.ui.MainViewModel
import dev.fiyya.stockengine.ui.components.*
import dev.fiyya.stockengine.ui.theme.StatusAmber
import dev.fiyya.stockengine.ui.theme.StatusEmerald
import dev.fiyya.stockengine.ui.theme.StatusIndigo
import dev.fiyya.stockengine.ui.theme.StatusRose
import java.util.Locale

@Composable
fun HomeScreen(
    vm: MainViewModel,
    onOpenEmiten: (String) -> Unit,
    onOpenTradeGate: (String?) -> Unit,
    onOpenSimulator: () -> Unit,
    onOpenDividendCalendar: () -> Unit
) {
    val state by vm.overview.collectAsState()
    var showCashDialog by remember { mutableStateOf(false) }
    var showDividendDialog by remember { mutableStateOf(false) }
    var showResetDialog by remember { mutableStateOf(false) }
    var showMacroDialog by remember { mutableStateOf(false) }

    when (val s = state) {
        is UiDataState.Loading -> Column(
            modifier = Modifier.fillMaxSize().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            SkeletonBlock(168)
            SkeletonBlock(110)
            SkeletonBlock(110)
            SkeletonBlock(150)
        }
        is UiDataState.OfflineEmpty -> Box(Modifier.fillMaxSize().padding(16.dp)) {
            ErrorRetryCard(s.message, onRetry = { vm.loadOverview() })
        }
        is UiDataState.Error -> Box(Modifier.fillMaxSize().padding(16.dp)) {
            ErrorRetryCard(s.message, onRetry = { vm.loadOverview() })
        }
        is UiDataState.Unauthorized -> Box(Modifier.fillMaxSize().padding(16.dp)) { SkeletonBlock(120) }
        is UiDataState.Online, is UiDataState.OfflineStale -> {
            val data: OverviewResponse = s.dataOrNull()!!
            val offline = s.isOffline
            val port = data.portfolio
            val pnl = port.unrealizedPnlIdr
            val pnlPct = if (port.totalCostIdr > 0) (pnl / port.totalCostIdr) * 100.0 else 0.0
            val pnlColor = if (pnl >= 0) StatusEmerald else StatusRose

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                if (s is UiDataState.OfflineStale) {
                    item { StaleOfflineBanner(s.fetchedAtEpochMs) }
                }

                // =============================================================
                // CARD 1: TOTAL PORTOFOLIO + STACKED ALLOCATION BAR + QUICK ACTIONS
                // =============================================================
                item {
                    CockpitCard {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "Total Portofolio",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            TextButton(
                                onClick = { showResetDialog = true },
                                enabled = !offline,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                            ) {
                                Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(14.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Atur Awal", style = MaterialTheme.typography.labelMedium)
                            }
                        }

                        Text(
                            formatIdr(port.totalPortfolioIdr),
                            style = MaterialTheme.typography.headlineSmall,
                            fontSize = 26.sp
                        )

                        StatusPill(
                            label = "${if (pnl >= 0) "+" else ""}${formatIdr(pnl)} (${String.format(Locale.US, "%+.1f%%", pnlPct)})",
                            color = pnlColor
                        )

                        // Stacked Allocation Bar (visual correlation to Card 4 holdings + Cash)
                        val barColors = listOf(
                            MaterialTheme.colorScheme.primary,
                            StatusIndigo,
                            StatusEmerald,
                            StatusAmber
                        )
                        val segments = buildList {
                            port.positions.forEachIndexed { idx, pos ->
                                if (pos.actualWeightPct > 0.5) {
                                    add(Triple(pos.ticker, pos.actualWeightPct.toFloat(), barColors[idx % barColors.size]))
                                }
                            }
                            if (port.cashBufferPct > 0.5) {
                                add(Triple("Kas", port.cashBufferPct.toFloat(), Color(0xFF64748B)))
                            }
                        }
                        if (segments.isNotEmpty()) {
                            Spacer(Modifier.height(4.dp))
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(22.dp)
                                    .clip(RoundedCornerShape(8.dp)),
                                horizontalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                segments.forEach { (label, wt, color) ->
                                    Box(
                                        modifier = Modifier
                                            .weight(wt.coerceAtLeast(1f))
                                            .fillMaxHeight()
                                            .background(color),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (wt >= 14f) {
                                            Text(
                                                "$label ${wt.toInt()}%",
                                                color = Color.White,
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1
                                            )
                                        }
                                    }
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                segments.take(4).forEach { (label, wt, color) ->
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Box(Modifier.size(8.dp).clip(CircleShape).background(color))
                                        Text("$label (${wt.toInt()}%)", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                        }

                        Spacer(Modifier.height(4.dp))
                        // 3 Quick Action Pills right inside Card 1
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            QuickActionPill("+ Beli/Jual", enabled = !offline, modifier = Modifier.weight(1f)) {
                                onOpenTradeGate(null)
                            }
                            QuickActionPill("+ Kas RDN", enabled = !offline, modifier = Modifier.weight(1f)) {
                                showCashDialog = true
                            }
                            QuickActionPill("+ Dividen", enabled = !offline, modifier = Modifier.weight(1f)) {
                                showDividendDialog = true
                            }
                        }
                    }
                }

                // =============================================================
                // CARD 2: DIVIDEN & JADWAL TERDEKAT (Correlated to Card 1 Lots)
                // =============================================================
                item {
                    CockpitCard(onClick = onOpenDividendCalendar) {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Icon(Icons.Default.CalendarMonth, contentDescription = null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                                Text("Dividen & Jadwal Terdekat", style = MaterialTheme.typography.titleMedium)
                            }
                            Text("Semua", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                        }

                        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                "Est. ${formatIdr(port.estAnnualDividendIdr)}/thn",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                "(YoC ${String.format(Locale.US, "%.1f%%", port.portfolioYocPct)})",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        data.nextDividendEvent?.let { nextEv ->
                            Surface(
                                color = StatusEmerald.copy(alpha = 0.12f),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                val payoutText = nextEv.estDividendPayoutIdr?.let {
                                    " • Est. +${formatIdr(it)} (${nextEv.ownedLots} lot)"
                                } ?: ""
                                Text(
                                    text = "H-${nextEv.daysUntil} ${nextEv.ticker ?: ""} ${nextEv.eventDate}$payoutText",
                                    color = StatusEmerald,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)
                                )
                            }
                        }
                    }
                }

                // =============================================================
                // CARD 3: KESEHATAN PORTOFOLIO & KONTEKS MAKRO (Correlated to Card 1)
                // =============================================================
                item {
                    val topAlert = data.actionQueue.firstOrNull {
                        it.type == "CONCENTRATION_BREACH" || it.type == "BUY_ZONE_TRIGGERED" || it.type == "STALE_FINANCIALS"
                    }
                    CockpitCard {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Default.HealthAndSafety, contentDescription = null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                            Text("Kesehatan Portofolio", style = MaterialTheme.typography.titleMedium)
                        }

                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            shape = RoundedCornerShape(999.dp),
                            modifier = Modifier.clickable(enabled = !offline) { showMacroDialog = true }
                        ) {
                            Text(
                                text = "Rezim Makro: ${data.macroRegime.regime} (Target Kas ${data.macroRegime.recommendedCashBufferPct.toInt()}%) • Tap Ubah",
                                style = MaterialTheme.typography.labelMedium,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                            )
                        }

                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                color = StatusAmber.copy(alpha = 0.12f),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Row(
                                    Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(Icons.Default.WarningAmber, contentDescription = null, tint = StatusAmber, modifier = Modifier.size(16.dp))
                                    Text(
                                        text = topAlert?.title ?: "Portofolio selaras dengan aturan disiplin 2027.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            Button(
                                onClick = onOpenSimulator,
                                enabled = !offline,
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
                            ) {
                                Text("Simulasi", maxLines = 1, softWrap = false)
                            }
                        }
                    }
                }

                // =============================================================
                // CARD 4: SAHAM SAYA (HOLDINGS — Components of Card 1)
                // =============================================================
                item {
                    CockpitCard {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Saham Saya", style = MaterialTheme.typography.titleMedium)
                            Text("${port.positions.size} emiten", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }

                        if (port.positions.isEmpty()) {
                            Text(
                                "Belum ada posisi saham. Tap '+ Beli/Jual' atau 'Atur Awal' di atas untuk memasukkan portofolio Anda.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            port.positions.forEachIndexed { idx, pos ->
                                if (idx > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                                val cardMeta = data.thesisCards.find { it.emiten.ticker == pos.ticker }
                                val thesisStatus = cardMeta?.thesisEvaluation?.status ?: "WATCH"
                                val buyScore = cardMeta?.buyScore?.totalScore
                                val posPnlColor = if (pos.unrealizedPnlIdr >= 0) StatusEmerald else StatusRose

                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onOpenEmiten(pos.ticker) }
                                        .padding(vertical = 6.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(pos.ticker, style = MaterialTheme.typography.titleMedium)
                                        Text(
                                            cardMeta?.emiten?.name ?: pos.ticker,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            StatusPill(thesisStatus)
                                            buyScore?.let { StatusPill("Skor $it") }
                                            if (cardMeta?.thesisEvaluation?.nonFundamentalDrawdownDetected == true) {
                                                StatusPill("Drawdown", StatusIndigo)
                                            }
                                        }
                                    }
                                    Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(formatIdr(pos.marketValueIdr), style = MaterialTheme.typography.titleSmall)
                                        Text(
                                            "${pos.totalLots} lot • Avg ${formatIdr(pos.avgPriceIdr)}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Text(
                                            String.format(Locale.US, "%+.1f%%", pos.unrealizedPnlPct),
                                            style = MaterialTheme.typography.labelMedium,
                                            color = posPnlColor,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Dialog 1: + Kas RDN (Deposit / Withdraw / Reconcile)
    if (showCashDialog) {
        CashRdnDialog(
            onDismiss = { showCashDialog = false },
            onDeposit = { amt, note ->
                vm.submitCashEntry("DEPOSIT", amt, null, note)
                showCashDialog = false
            },
            onWithdraw = { amt, note ->
                vm.submitCashEntry("WITHDRAW", amt, null, note)
                showCashDialog = false
            },
            onReconcile = { actual, note ->
                vm.reconcileRdn(actual, note)
                showCashDialog = false
            }
        )
    }

    // Dialog 2: + Dividen Diterima
    if (showDividendDialog) {
        DividendEntryDialog(
            onDismiss = { showDividendDialog = false },
            onSave = { ticker, amt, note ->
                vm.submitCashEntry("DIVIDEND", amt, ticker, note)
                showDividendDialog = false
            }
        )
    }

    // Dialog 3: Atur Portofolio Awal (Replace pilot seed with user's actual portfolio)
    if (showResetDialog) {
        ResetInitialPortfolioDialog(
            onDismiss = { showResetDialog = false },
            onSave = { cash, holdings ->
                vm.resetInitialPortfolio(cash, holdings) { showResetDialog = false }
            }
        )
    }

    // Dialog 4: Quick Macro Update
    if (showMacroDialog) {
        QuickMacroDialog(
            onDismiss = { showMacroDialog = false },
            onSave = { req ->
                vm.submitMacroUpdate(req)
                showMacroDialog = false
            }
        )
    }
}

@Composable
private fun QuickActionPill(
    label: String,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
        shape = RoundedCornerShape(10.dp),
        modifier = modifier
    ) {
        Box(
            modifier = Modifier.padding(vertical = 10.dp, horizontal = 6.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
private fun CashRdnDialog(
    onDismiss: () -> Unit,
    onDeposit: (Double, String) -> Unit,
    onWithdraw: (Double, String) -> Unit,
    onReconcile: (Double, String) -> Unit
) {
    var mode by remember { mutableStateOf("DEPOSIT") }
    var amountStr by remember { mutableStateOf("") }
    var notes by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Update Kas RDN") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(selected = mode == "DEPOSIT", onClick = { mode = "DEPOSIT" }, label = { Text("Setor") })
                    FilterChip(selected = mode == "WITHDRAW", onClick = { mode = "WITHDRAW" }, label = { Text("Tarik") })
                    FilterChip(selected = mode == "RECONCILE", onClick = { mode = "RECONCILE" }, label = { Text("Sesuaikan") })
                }
                val fieldLabel = if (mode == "RECONCILE") "Saldo RDN Aktual di Sekuritas (Rp)" else "Nominal (Rp)"
                OutlinedTextField(amountStr, { amountStr = it }, label = { Text(fieldLabel) }, singleLine = true)
                OutlinedTextField(notes, { notes = it }, label = { Text("Catatan (opsional)") }, singleLine = true)
            }
        },
        confirmButton = {
            Button(onClick = {
                val amt = amountStr.toDoubleOrNull() ?: return@Button
                when (mode) {
                    "DEPOSIT" -> onDeposit(amt, notes.ifBlank { "Setoran kas RDN" })
                    "WITHDRAW" -> onWithdraw(amt, notes.ifBlank { "Penarikan kas RDN" })
                    else -> onReconcile(amt, notes.ifBlank { "Rekonsiliasi saldo RDN" })
                }
            }) { Text("Simpan") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Batal") } }
    )
}

@Composable
private fun DividendEntryDialog(
    onDismiss: () -> Unit,
    onSave: (String, Double, String) -> Unit
) {
    var ticker by remember { mutableStateOf("BMRI") }
    var amountStr by remember { mutableStateOf("") }
    var notes by remember { mutableStateOf("Dividen masuk ke RDN") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Catat Dividen Diterima") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(ticker, { ticker = it.uppercase() }, label = { Text("Ticker (mis. BMRI)") }, singleLine = true)
                OutlinedTextField(amountStr, { amountStr = it }, label = { Text("Nominal Bersih Masuk RDN (Rp)") }, singleLine = true)
                OutlinedTextField(notes, { notes = it }, label = { Text("Catatan") }, singleLine = true)
            }
        },
        confirmButton = {
            Button(onClick = {
                val amt = amountStr.toDoubleOrNull() ?: return@Button
                onSave(ticker.trim(), amt, notes)
            }) { Text("Simpan") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Batal") } }
    )
}

@Composable
private fun ResetInitialPortfolioDialog(
    onDismiss: () -> Unit,
    onSave: (Double, List<InitialHoldingInput>) -> Unit
) {
    var cashStr by remember { mutableStateOf("1000000") }
    var rows by remember {
        mutableStateOf(
            listOf(
                Triple("BMRI", "10", "4000"),
                Triple("ADRO", "5", "2400")
            )
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Atur Portofolio Aktual Anda") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Ganti data contoh dengan saldo RDN & saham yang Anda pegang saat ini.",
                    style = MaterialTheme.typography.bodySmall
                )
                OutlinedTextField(cashStr, { cashStr = it }, label = { Text("Saldo Kas RDN Saat Ini (Rp)") }, singleLine = true)
                rows.forEachIndexed { idx, (t, l, p) ->
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        OutlinedTextField(
                            value = t,
                            onValueChange = { nv -> rows = rows.toMutableList().also { it[idx] = Triple(nv.uppercase(), l, p) } },
                            label = { Text("Ticker") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = l,
                            onValueChange = { nv -> rows = rows.toMutableList().also { it[idx] = Triple(t, nv, p) } },
                            label = { Text("Lot") },
                            singleLine = true,
                            modifier = Modifier.weight(0.8f)
                        )
                        OutlinedTextField(
                            value = p,
                            onValueChange = { nv -> rows = rows.toMutableList().also { it[idx] = Triple(t, l, nv) } },
                            label = { Text("Avg Rp") },
                            singleLine = true,
                            modifier = Modifier.weight(1.2f)
                        )
                    }
                }
                TextButton(onClick = { rows = rows + Triple("", "", "") }) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Tambah Baris Saham")
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                val cash = cashStr.toDoubleOrNull() ?: 0.0
                val holdings = rows.mapNotNull { (t, l, p) ->
                    val lots = l.toLongOrNull()
                    val price = p.toDoubleOrNull()
                    if (t.isNotBlank() && lots != null && lots > 0 && price != null && price > 0.0) {
                        InitialHoldingInput(t.trim(), lots, price)
                    } else null
                }
                onSave(cash, holdings)
            }) { Text("Terapkan Portofolio") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Batal") } }
    )
}

@Composable
private fun QuickMacroDialog(onDismiss: () -> Unit, onSave: (MacroUpdateRequest) -> Unit) {
    var id10y by remember { mutableStateOf("") }
    var ust10y by remember { mutableStateOf("") }
    var cds5y by remember { mutableStateOf("") }
    var biRate by remember { mutableStateOf("") }
    var usdidr by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Update Makro 10Y") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(id10y, { id10y = it }, label = { Text("ID10Y (%)") }, singleLine = true)
                OutlinedTextField(ust10y, { ust10y = it }, label = { Text("UST 10Y (%)") }, singleLine = true)
                OutlinedTextField(cds5y, { cds5y = it }, label = { Text("CDS 5Y (bps)") }, singleLine = true)
                OutlinedTextField(biRate, { biRate = it }, label = { Text("BI-Rate (%)") }, singleLine = true)
                OutlinedTextField(usdidr, { usdidr = it }, label = { Text("USD/IDR") }, singleLine = true)
            }
        },
        confirmButton = {
            Button(onClick = {
                onSave(
                    MacroUpdateRequest(
                        id10y = id10y.toDoubleOrNull(),
                        ust10y = ust10y.toDoubleOrNull(),
                        cds5y = cds5y.toDoubleOrNull(),
                        biRate = biRate.toDoubleOrNull(),
                        usdidr = usdidr.toDoubleOrNull()
                    )
                )
            }) { Text("Simpan") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Batal") } }
    )
}
