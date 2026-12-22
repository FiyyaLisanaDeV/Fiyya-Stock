package dev.fiyya.stockengine.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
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
import dev.fiyya.stockengine.ui.theme.StatusEmerald
import dev.fiyya.stockengine.ui.theme.StatusIndigo
import java.util.Locale

@Composable
fun HomeScreen(
    vm: MainViewModel,
    onOpenEmiten: (String) -> Unit,
    onOpenTrade: (String?) -> Unit,
    onOpenDividendCalendar: () -> Unit,
    onOpenAudit: () -> Unit
) {
    val state by vm.overview.collectAsState()
    var showMacroDialog by remember { mutableStateOf(false) }
    var drawdownTicker by remember { mutableStateOf<String?>(null) }

    when (val s = state) {
        is UiDataState.Loading -> Column(
            modifier = Modifier.fillMaxSize().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            SkeletonBlock(120)
            SkeletonBlock(86)
            SkeletonBlock(140)
        }
        is UiDataState.OfflineEmpty -> Box(Modifier.fillMaxSize().padding(16.dp)) {
            ErrorRetryCard(s.message, onRetry = { vm.loadOverview() })
        }
        is UiDataState.Error -> Box(Modifier.fillMaxSize().padding(16.dp)) {
            ErrorRetryCard(s.message, onRetry = { vm.loadOverview() })
        }
        is UiDataState.Unauthorized -> Box(Modifier.fillMaxSize().padding(16.dp)) {
            SkeletonBlock(100)
        }
        is UiDataState.Online, is UiDataState.OfflineStale -> {
            val data: OverviewResponse = s.dataOrNull()!!
            val offline = s.isOffline

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                if (s is UiDataState.OfflineStale) {
                    item { StaleOfflineBanner(s.fetchedAtEpochMs) }
                }

                // Hero Portfolio Card
                item {
                    CockpitCard(onClick = { onOpenTrade(null) }) {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "Total Nilai Portofolio",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            StatusPill("Cash ${String.format(Locale.US, "%.1f%%", data.portfolio.cashBufferPct)}")
                        }
                        Text(
                            formatIdr(data.portfolio.totalPortfolioIdr),
                            style = MaterialTheme.typography.headlineSmall
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            MetricCell("Ekuitas Saham", formatCompactIdr(data.portfolio.totalEquityIdr), Modifier.weight(1f))
                            MetricCell("Saldo Kas RDN", formatCompactIdr(data.portfolio.cashBalanceIdr), Modifier.weight(1f))
                        }
                    }
                }

                // 2-Column KPI Row
                item {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        CockpitCard(modifier = Modifier.weight(1f), onClick = onOpenDividendCalendar) {
                            Text("Est. Dividen / Thn", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(formatCompactIdr(data.portfolio.estAnnualDividendIdr), style = MaterialTheme.typography.titleMedium, color = StatusEmerald)
                            Text("YoC ${String.format(Locale.US, "%.2f%%", data.portfolio.portfolioYocPct)} → Kalender", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                        }
                        CockpitCard(modifier = Modifier.weight(1f), onClick = onOpenAudit) {
                            Text("Skor Disiplin", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("B:${data.audit.baseline2026BuyScore} • J:${data.audit.baseline2026SellScore}", style = MaterialTheme.typography.titleMedium)
                            Text("Target Jual ≥ ${data.audit.target2027SellScore}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }

                // Macro 10Y Strip
                item {
                    CockpitCard {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Makro 10Y & Rezim", style = MaterialTheme.typography.titleMedium)
                            StatusPill(data.macroRegime.regime)
                        }
                        val m = data.macroLatest
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            MetricCell("ID10Y", formatOptNum(m?.id10y, "%"))
                            MetricCell("UST10Y", formatOptNum(m?.ust10y, "%"))
                            MetricCell("CDS 5Y", formatOptNum(m?.cds5y, " bps"))
                            MetricCell("BI-Rate", formatOptNum(m?.biRate, "%"))
                            MetricCell("USD/IDR", m?.usdidr?.let { String.format(Locale("id", "ID"), "%,.0f", it) } ?: "—")
                        }
                        Text(data.macroRegime.rationale, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        OutlinedButton(
                            onClick = { showMacroDialog = true },
                            enabled = !offline,
                            shape = RoundedCornerShape(10.dp)
                        ) { Text("Update Makro Cepat") }
                    }
                }

                // Core Thesis Health Cards
                item { Text("Kesehatan Tesis Inti", style = MaterialTheme.typography.titleMedium) }
                items(data.thesisCards) { card ->
                    CockpitCard(onClick = { onOpenEmiten(card.emiten.ticker) }) {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    "${card.emiten.ticker}  •  ${card.price?.let { formatIdr(it) } ?: "—"}",
                                    style = MaterialTheme.typography.titleMedium
                                )
                                Text(
                                    card.emiten.name,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1
                                )
                            }
                            StatusPill(card.thesisEvaluation?.status ?: "WATCH")
                        }

                        card.buyScore?.let { bs ->
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("Buy Score", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text("${bs.totalScore}/100 (${bs.category})", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                                }
                                LinearProgressIndicator(
                                    progress = { (bs.totalScore / 100f).coerceIn(0f, 1f) },
                                    modifier = Modifier.fillMaxWidth().height(6.dp),
                                    color = statusColor(bs.category),
                                    trackColor = MaterialTheme.colorScheme.surfaceVariant
                                )
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (card.thesisEvaluation?.isStaleThesis == true) {
                                StatusPill("LK >100 Hari", StatusAmber)
                            }
                            if (card.thesisEvaluation?.nonFundamentalDrawdownDetected == true) {
                                StatusPill("Non-Fundamental Drawdown", StatusIndigo)
                            }
                        }

                        card.position?.let { p ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                MetricCell("Posisi", "${p.totalLots} lot")
                                MetricCell("Avg Price", formatIdr(p.avgPriceIdr))
                                MetricCell("Bobot", String.format(Locale.US, "%.1f%%", p.actualWeightPct))
                                MetricCell("YoC", String.format(Locale.US, "%.1f%%", p.yieldOnCostPct), valueColor = StatusEmerald)
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = { onOpenEmiten(card.emiten.ticker) },
                                enabled = !offline,
                                shape = RoundedCornerShape(10.dp)
                            ) { Text("Detail & Verifikasi") }
                            TextButton(
                                onClick = { drawdownTicker = card.emiten.ticker },
                                enabled = !offline
                            ) { Text("Label Drawdown") }
                        }
                    }
                }

                // Action Queue
                if (data.actionQueue.isNotEmpty()) {
                    item { Text("Antrean Tindakan", style = MaterialTheme.typography.titleMedium) }
                    items(data.actionQueue) { item ->
                        CockpitCard {
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(item.title, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                                Spacer(Modifier.width(8.dp))
                                FilledTonalButton(
                                    onClick = {
                                        when (item.type) {
                                            "UPCOMING_CUM_DATE" -> onOpenDividendCalendar()
                                            "STALE_FINANCIALS" -> item.ticker?.let(onOpenEmiten)
                                            else -> onOpenTrade(item.ticker)
                                        }
                                    },
                                    shape = RoundedCornerShape(10.dp)
                                ) { Text(item.actionLabel) }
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
            title = { Text("Tandai Non-Fundamental ($ticker)") },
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
                }) { Text("Simpan Indigo") }
            },
            dismissButton = { TextButton(onClick = { drawdownTicker = null }) { Text("Batal") } }
        )
    }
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
        title = { Text("Update Makro Cepat (10Y)") },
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
