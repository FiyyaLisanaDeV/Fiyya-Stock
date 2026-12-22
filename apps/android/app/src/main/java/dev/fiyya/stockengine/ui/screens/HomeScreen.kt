package dev.fiyya.stockengine.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.fiyya.stockengine.data.remote.MacroUpdateRequest
import dev.fiyya.stockengine.data.remote.OverviewResponse
import dev.fiyya.stockengine.data.repository.UiDataState
import dev.fiyya.stockengine.ui.MainViewModel
import dev.fiyya.stockengine.ui.components.*
import dev.fiyya.stockengine.ui.theme.StatusAmber
import dev.fiyya.stockengine.ui.theme.StatusIndigo

@Composable
fun HomeScreen(
    vm: MainViewModel,
    onOpenEmiten: (String) -> Unit,
    onOpenTrade: (String?) -> Unit,
    onOpenDividendCalendar: () -> Unit,
    onOpenAudit: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val state by vm.overview.collectAsState()
    var showMacroDialog by remember { mutableStateOf(false) }
    var drawdownTicker by remember { mutableStateOf<String?>(null) }

    when (val s = state) {
        is UiDataState.Loading -> Column(
            modifier = Modifier.fillMaxSize().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            SkeletonBlock(96)
            SkeletonBlock(72)
            SkeletonBlock(140)
            SkeletonBlock(140)
        }
        is UiDataState.Unauthorized -> Box(Modifier.fillMaxSize().padding(16.dp)) {
            ErrorRetryCard(
                message = "Sesi / Bearer Token tidak valid (401). Perbarui token di Pengaturan.",
                onRetry = onOpenSettings,
                buttonLabel = "Buka Pengaturan"
            )
        }
        is UiDataState.OfflineEmpty -> Box(Modifier.fillMaxSize().padding(16.dp)) {
            ErrorRetryCard(s.message, onRetry = { vm.loadOverview() })
        }
        is UiDataState.Error -> Box(Modifier.fillMaxSize().padding(16.dp)) {
            ErrorRetryCard(s.message, onRetry = { vm.loadOverview() })
        }
        is UiDataState.Online, is UiDataState.OfflineStale -> {
            val data: OverviewResponse = s.dataOrNull()!!
            val offline = s.isOffline
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (s is UiDataState.OfflineStale) {
                    item { StaleOfflineBanner(s.fetchedAtEpochMs) }
                }

                // 2.1 Top KPI Row (4 Cards)
                item {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        KpiCard(
                            title = "Nilai Portofolio",
                            value = formatIdr(data.portfolio.totalPortfolioIdr),
                            sub = "Saham: ${formatIdr(data.portfolio.totalEquityIdr)}",
                            modifier = Modifier.weight(1f),
                            onClick = { onOpenTrade(null) }
                        )
                        KpiCard(
                            title = "Est. Dividen & YoC",
                            value = formatIdr(data.portfolio.estAnnualDividendIdr),
                            sub = "YoC ${String.format("%.2f%%", data.portfolio.portfolioYocPct)}",
                            modifier = Modifier.weight(1f),
                            onClick = onOpenDividendCalendar
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        KpiCard(
                            title = "Cash Buffer",
                            value = String.format("%.1f%%", data.portfolio.cashBufferPct),
                            sub = formatIdr(data.portfolio.cashBalanceIdr),
                            modifier = Modifier.weight(1f),
                            onClick = { onOpenTrade(null) }
                        )
                        KpiCard(
                            title = "Skor Disiplin",
                            value = "B:${data.audit.baseline2026BuyScore} / J:${data.audit.baseline2026SellScore}",
                            sub = "Target Jual >= ${data.audit.target2027SellScore}",
                            modifier = Modifier.weight(1f),
                            onClick = onOpenAudit
                        )
                    }
                }

                // 2.2 Macro 10Y Strip
                item {
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Strip Makro 10Y", style = MaterialTheme.typography.titleMedium)
                                StatusPill(data.macroRegime.regime)
                            }
                            val m = data.macroLatest
                            Text(
                                "ID10Y: ${formatOptNum(m?.id10y, "%")} • UST10Y: ${formatOptNum(m?.ust10y, "%")} • CDS5Y: ${formatOptNum(m?.cds5y, " bps")}",
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Text(
                                "BI-Rate: ${formatOptNum(m?.biRate, "%")} • USD/IDR: ${formatOptNum(m?.usdidr)}",
                                style = MaterialTheme.typography.labelMedium
                            )
                            Text(data.macroRegime.rationale, style = MaterialTheme.typography.bodySmall)
                            OutlinedButton(
                                onClick = { showMacroDialog = true },
                                enabled = !offline
                            ) {
                                Text("Update Makro Cepat")
                            }
                        }
                    }
                }

                // 2.3 Core Thesis Health Cards
                item {
                    Text("Kesehatan Tesis Inti", style = MaterialTheme.typography.titleMedium)
                }
                items(data.thesisCards) { card ->
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpenEmiten(card.emiten.ticker) }
                    ) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column {
                                    Text(
                                        "${card.emiten.ticker} • ${card.price?.let { formatIdr(it) } ?: "—"}",
                                        style = MaterialTheme.typography.titleMedium
                                    )
                                    Text(card.emiten.name, style = MaterialTheme.typography.bodySmall)
                                }
                                StatusPill(card.thesisEvaluation?.status ?: "WATCH")
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                card.buyScore?.let {
                                    StatusPill("Skor ${it.totalScore}/100 (${it.category})")
                                }
                                if (card.thesisEvaluation?.isStaleThesis == true) {
                                    StatusPill("LK >100 Hari", StatusAmber)
                                }
                                if (card.thesisEvaluation?.nonFundamentalDrawdownDetected == true) {
                                    StatusPill("Non-Fundamental Drawdown", StatusIndigo)
                                }
                            }
                            card.position?.let { p ->
                                Text(
                                    "${p.totalLots} lot • Avg ${formatIdr(p.avgPriceIdr)} • Bobot ${String.format("%.1f%%", p.actualWeightPct)} • YoC ${String.format("%.2f%%", p.yieldOnCostPct)}",
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = { onOpenEmiten(card.emiten.ticker) },
                                    enabled = !offline
                                ) { Text("Verifikasi LK") }
                                TextButton(
                                    onClick = { drawdownTicker = card.emiten.ticker },
                                    enabled = !offline
                                ) { Text("Tandai Non-Fundamental") }
                            }
                        }
                    }
                }

                // 2.4 Action Queue
                if (data.actionQueue.isNotEmpty()) {
                    item { Text("Antrean Tindakan", style = MaterialTheme.typography.titleMedium) }
                    items(data.actionQueue) { item ->
                        Card(Modifier.fillMaxWidth()) {
                            Row(
                                Modifier.fillMaxWidth().padding(12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    item.title,
                                    modifier = Modifier.weight(1f),
                                    style = MaterialTheme.typography.bodyMedium
                                )
                                TextButton(onClick = {
                                    when (item.type) {
                                        "UPCOMING_CUM_DATE" -> onOpenDividendCalendar()
                                        "STALE_FINANCIALS" -> item.ticker?.let(onOpenEmiten)
                                        else -> onOpenTrade(item.ticker)
                                    }
                                }) {
                                    Text(item.actionLabel)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showMacroDialog) {
        QuickMacroDialog(
            onDismiss = { showMacroDialog = false },
            onSave = { req ->
                vm.submitMacroUpdate(req)
                showMacroDialog = false
            }
        )
    }

    drawdownTicker?.let { ticker ->
        var note by remember { mutableStateOf("Koreksi sentimen eksternal (Non-Fundamental)") }
        AlertDialog(
            onDismissRequest = { drawdownTicker = null },
            title = { Text("Tandai Non-Fundamental Drawdown ($ticker)") },
            text = {
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("Catatan sentimen (mis. MSCI)") },
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(onClick = {
                    vm.tagNonFundamentalDrawdown(ticker, -10.5, note)
                    drawdownTicker = null
                }) { Text("Simpan Label Indigo") }
            },
            dismissButton = {
                TextButton(onClick = { drawdownTicker = null }) { Text("Batal") }
            }
        )
    }
}

@Composable
private fun KpiCard(
    title: String,
    value: String,
    sub: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Card(modifier = modifier.clickable(onClick = onClick)) {
        Column(Modifier.padding(12.dp)) {
            Text(title, style = MaterialTheme.typography.labelMedium)
            Spacer(Modifier.height(4.dp))
            Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(sub, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun QuickMacroDialog(
    onDismiss: () -> Unit,
    onSave: (MacroUpdateRequest) -> Unit
) {
    var id10y by remember { mutableStateOf("") }
    var ust10y by remember { mutableStateOf("") }
    var cds5y by remember { mutableStateOf("") }
    var biRate by remember { mutableStateOf("") }
    var usdidr by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Update Makro Cepat (10Y)") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(id10y, { id10y = it }, label = { Text("ID10Y (%)") })
                OutlinedTextField(ust10y, { ust10y = it }, label = { Text("UST 10Y (%)") })
                OutlinedTextField(cds5y, { cds5y = it }, label = { Text("CDS 5Y (bps)") })
                OutlinedTextField(biRate, { biRate = it }, label = { Text("BI-Rate (%)") })
                OutlinedTextField(usdidr, { usdidr = it }, label = { Text("USD/IDR") })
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
            }) { Text("Simpan & Hitung Ulang") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Batal") } }
    )
}
