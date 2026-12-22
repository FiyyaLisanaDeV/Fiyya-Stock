package dev.fiyya.stockengine.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.fiyya.stockengine.data.remote.TradeRequest
import dev.fiyya.stockengine.ui.MainViewModel
import dev.fiyya.stockengine.ui.components.*
import dev.fiyya.stockengine.ui.theme.StatusAmber
import dev.fiyya.stockengine.ui.theme.StatusRose

@Composable
fun TradeScreen(
    vm: MainViewModel,
    initialTicker: String? = null
) {
    val overviewState by vm.overview.collectAsState()
    val offline = overviewState.isOffline
    val allocation by vm.allocation.collectAsState()
    val tradeEval by vm.tradeEval.collectAsState()
    val isSubmitting by vm.isSubmitting.collectAsState()

    var subTab by remember { mutableIntStateOf(if (initialTicker != null) 1 else 0) }
    val tabs = listOf("Simulator", "Trade Gate", "Rekonsiliasi")

    // Simulator state
    var depositStr by remember { mutableStateOf("3000000") }
    var bufferPct by remember { mutableFloatStateOf(15f) }

    // Trade Gate state
    var action by remember { mutableStateOf("BUY") }
    var ticker by remember(initialTicker) { mutableStateOf(initialTicker ?: "ADRO") }
    var priceStr by remember { mutableStateOf("2380") }
    var lotsStr by remember { mutableStateOf("5") }
    var reason by remember { mutableStateOf("THESIS_ACCUMULATION") }
    var notes by remember { mutableStateOf("") }
    var overrideWarning by remember { mutableStateOf(false) }

    // Reconcile state
    var actualRdnStr by remember { mutableStateOf("") }
    var reconcileNotes by remember { mutableStateOf("Rekonsiliasi saldo RDN bulanan") }

    Column(Modifier.fillMaxSize()) {
        ScrollableTabRow(
            selectedTabIndex = subTab,
            edgePadding = 16.dp,
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            tabs.forEachIndexed { idx, label ->
                Tab(
                    selected = subTab == idx,
                    onClick = { subTab = idx },
                    text = { Text(label, maxLines = 1, softWrap = false) }
                )
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            when (subTab) {
                0 -> item {
                    CockpitCard {
                        Text("Simulator Setoran Baru (Inflow Rebalancer)", style = MaterialTheme.typography.titleMedium)
                        OutlinedTextField(
                            value = depositStr,
                            onValueChange = { depositStr = it },
                            label = { Text("Nominal Setoran Baru (Rp)") },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text("Target Cash Buffer: ${bufferPct.toInt()}%", style = MaterialTheme.typography.labelMedium)
                        Slider(value = bufferPct, onValueChange = { bufferPct = it }, valueRange = 10f..20f)
                        Button(
                            onClick = {
                                depositStr.toDoubleOrNull()?.let { vm.simulateDeposit(it, bufferPct.toDouble()) }
                            },
                            enabled = !offline,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Hitung Alokasi Lot Bulat") }

                        allocation?.let { sim ->
                            HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                MetricCell("Cash Buffer", formatIdr(sim.reservedCashBufferIdr), Modifier.weight(1f))
                                MetricCell("Dana Investasi", formatIdr(sim.investableIdr), Modifier.weight(1f))
                            }
                            sim.recommendations.forEach { rec ->
                                Row(
                                    Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column {
                                        Text("${rec.ticker} • ${rec.recommendedLots} lot", style = MaterialTheme.typography.titleSmall)
                                        Text(formatIdr(rec.estCostIdr), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    FilledTonalButton(
                                        onClick = {
                                            action = "BUY"
                                            ticker = rec.ticker
                                            priceStr = rec.priceUsedIdr.toLong().toString()
                                            lotsStr = rec.recommendedLots.toString()
                                            reason = "REBALANCE_INFLOW"
                                            subTab = 1
                                        },
                                        shape = RoundedCornerShape(10.dp)
                                    ) { Text("Kirim ke Gate") }
                                }
                            }
                        }
                    }
                }
                1 -> item {
                    CockpitCard {
                        Text("Pre-Trade Decision Gate", style = MaterialTheme.typography.titleMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(selected = action == "BUY", onClick = { action = "BUY" }, label = { Text("BUY") })
                            FilterChip(selected = action == "SELL", onClick = {
                                action = "SELL"
                                reason = "PROFIT_TAKE_MAX_1_3"
                            }, label = { Text("SELL") })
                        }
                        OutlinedTextField(ticker, { ticker = it.uppercase() }, label = { Text("Ticker") }, singleLine = true, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth())
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(priceStr, { priceStr = it }, label = { Text("Harga (Rp)") }, singleLine = true, shape = RoundedCornerShape(12.dp), modifier = Modifier.weight(1f))
                            OutlinedTextField(lotsStr, { lotsStr = it }, label = { Text("Lot") }, singleLine = true, shape = RoundedCornerShape(12.dp), modifier = Modifier.weight(1f))
                        }
                        OutlinedTextField(reason, { reason = it }, label = { Text("Kategori Alasan") }, singleLine = true, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(notes, { notes = it }, label = { Text("Catatan / Alasan Tertulis") }, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth())

                        Button(
                            onClick = {
                                vm.evaluateTrade(
                                    TradeRequest(
                                        ticker = ticker.trim(),
                                        action = action,
                                        price = priceStr.toDoubleOrNull() ?: 0.0,
                                        lots = lotsStr.toLongOrNull() ?: 0L,
                                        reasonCategory = reason,
                                        notes = notes,
                                        overrideWarning = overrideWarning
                                    )
                                )
                            },
                            enabled = !offline,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Evaluasi Guardrails") }

                        tradeEval?.let { ev ->
                            HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                StatusPill(ev.guardrail.severity)
                                Text("Skor ${ev.guardrail.decisionScore}/100 • Tesis ${ev.thesisStatus}", style = MaterialTheme.typography.labelMedium)
                            }
                            ev.guardrail.warnings.forEach { w ->
                                Text(w, color = if (ev.guardrail.severity == "BLOCKED") StatusRose else StatusAmber, style = MaterialTheme.typography.bodySmall)
                            }
                            ev.guardrail.suggestedMaxSellLots?.let { cap ->
                                OutlinedButton(onClick = { lotsStr = cap.toString() }, shape = RoundedCornerShape(10.dp)) {
                                    Text("Sesuaikan ke 1/3 Posisi ($cap lot)")
                                }
                            }
                            if (ev.guardrail.requiresOverride) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Checkbox(checked = overrideWarning, onCheckedChange = { overrideWarning = it })
                                    Text("Saya sadar menyimpang dari strategi (min. 15 karakter)", style = MaterialTheme.typography.bodySmall)
                                }
                            }
                            val canSave = !offline && !isSubmitting && (!ev.guardrail.requiresOverride || (overrideWarning && notes.trim().length >= 15))
                            Button(
                                onClick = {
                                    vm.submitTrade(
                                        TradeRequest(
                                            ticker = ticker.trim(),
                                            action = action,
                                            price = priceStr.toDoubleOrNull() ?: 0.0,
                                            lots = lotsStr.toLongOrNull() ?: 0L,
                                            reasonCategory = reason,
                                            notes = notes,
                                            overrideWarning = overrideWarning
                                        )
                                    ) {
                                        notes = ""
                                        overrideWarning = false
                                    }
                                },
                                enabled = canSave,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) { Text(if (isSubmitting) "Menyimpan..." else "Simpan ke Ledger") }
                        }
                    }
                }
                2 -> item {
                    CockpitCard {
                        Text("Rekonsiliasi Saldo RDN Bulanan", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Selisih pembulatan atau bunga RDN dicatat sebagai ADJUSTMENT di cash_ledger tanpa merusak skor disiplin transaksi.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedTextField(actualRdnStr, { actualRdnStr = it }, label = { Text("Saldo RDN Aktual (Rp)") }, singleLine = true, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(reconcileNotes, { reconcileNotes = it }, label = { Text("Catatan") }, singleLine = true, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth())
                        Button(
                            onClick = {
                                actualRdnStr.toDoubleOrNull()?.let { vm.reconcileRdn(it, reconcileNotes) }
                            },
                            enabled = !offline,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Catat ADJUSTMENT") }
                    }
                }
            }
        }
    }
}
