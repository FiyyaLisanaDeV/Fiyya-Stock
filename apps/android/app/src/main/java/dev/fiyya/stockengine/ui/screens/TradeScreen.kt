package dev.fiyya.stockengine.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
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

    // Inflow Rebalancer state
    var depositStr by remember { mutableStateOf("3000000") }
    var bufferPct by remember { mutableFloatStateOf(15f) }

    // Pre-Trade Gate 3-step state
    var action by remember { mutableStateOf("BUY") }
    var ticker by remember(initialTicker) { mutableStateOf(initialTicker ?: "ADRO") }
    var priceStr by remember { mutableStateOf("2380") }
    var lotsStr by remember { mutableStateOf("5") }
    var reason by remember { mutableStateOf("THESIS_ACCUMULATION") }
    var notes by remember { mutableStateOf("") }
    var overrideWarning by remember { mutableStateOf(false) }

    // RDN Reconcile modal
    var showReconcile by remember { mutableStateOf(false) }
    var actualRdnStr by remember { mutableStateOf("") }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Text("Alokasi & Pre-Trade Decision Gate", style = MaterialTheme.typography.titleLarge)
        }

        // 5.1 Simulator Setoran Baru (Inflow Rebalancer)
        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Simulator Setoran Baru (Inflow Rebalancer)", style = MaterialTheme.typography.titleMedium)
                    OutlinedTextField(
                        value = depositStr,
                        onValueChange = { depositStr = it },
                        label = { Text("Nominal Setoran Baru (Rp)") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text("Cash Buffer Target: ${bufferPct.toInt()}%")
                    Slider(value = bufferPct, onValueChange = { bufferPct = it }, valueRange = 10f..20f)
                    Button(
                        onClick = {
                            depositStr.toDoubleOrNull()?.let { vm.simulateDeposit(it, bufferPct.toDouble()) }
                        },
                        enabled = !offline
                    ) { Text("Hitung Alokasi") }

                    allocation?.let { sim ->
                        HorizontalDivider()
                        Text("Cash Buffer: ${formatIdr(sim.reservedCashBufferIdr)} • Dana Investasi: ${formatIdr(sim.investableIdr)}")
                        sim.recommendations.forEach { rec ->
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("${rec.ticker}: ${rec.recommendedLots} lot (${formatIdr(rec.estCostIdr)})")
                                TextButton(onClick = {
                                    action = "BUY"
                                    ticker = rec.ticker
                                    priceStr = rec.priceUsedIdr.toLong().toString()
                                    lotsStr = rec.recommendedLots.toString()
                                    reason = "REBALANCE_INFLOW"
                                }) { Text("Kirim ke Gate") }
                            }
                        }
                    }
                }
            }
        }

        // 5.2 Pre-Trade Decision Gate (3 Steps)
        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Pre-Trade Decision Gate", style = MaterialTheme.typography.titleMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = action == "BUY", onClick = { action = "BUY" }, label = { Text("BUY") })
                        FilterChip(selected = action == "SELL", onClick = {
                            action = "SELL"
                            reason = "PROFIT_TAKE_MAX_1_3"
                        }, label = { Text("SELL") })
                    }
                    OutlinedTextField(ticker, { ticker = it.uppercase() }, label = { Text("Ticker") }, modifier = Modifier.fillMaxWidth())
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(priceStr, { priceStr = it }, label = { Text("Harga (Rp)") }, modifier = Modifier.weight(1f))
                        OutlinedTextField(lotsStr, { lotsStr = it }, label = { Text("Lot") }, modifier = Modifier.weight(1f))
                    }
                    OutlinedTextField(reason, { reason = it }, label = { Text("Kategori Alasan") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(notes, { notes = it }, label = { Text("Catatan / Alasan Tertulis") }, modifier = Modifier.fillMaxWidth())

                    Button(
                        onClick = {
                            val req = TradeRequest(
                                ticker = ticker.trim(),
                                action = action,
                                price = priceStr.toDoubleOrNull() ?: 0.0,
                                lots = lotsStr.toLongOrNull() ?: 0L,
                                reasonCategory = reason,
                                notes = notes,
                                overrideWarning = overrideWarning
                            )
                            vm.evaluateTrade(req)
                        },
                        enabled = !offline
                    ) { Text("Lanjut Evaluasi") }

                    tradeEval?.let { ev ->
                        HorizontalDivider()
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            StatusPill(ev.guardrail.severity)
                            Text("Skor Keputusan: ${ev.guardrail.decisionScore}/100 • Tesis: ${ev.thesisStatus}")
                        }
                        ev.guardrail.warnings.forEach { w ->
                            Text(
                                w,
                                color = if (ev.guardrail.severity == "BLOCKED") StatusRose else StatusAmber,
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        ev.guardrail.suggestedMaxSellLots?.let { cap ->
                            OutlinedButton(onClick = { lotsStr = cap.toString() }) {
                                Text("Sesuaikan ke 1/3 Posisi ($cap lot)")
                            }
                        }
                        if (ev.guardrail.requiresOverride) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(checked = overrideWarning, onCheckedChange = { overrideWarning = it })
                                Text("Saya sadar ini menyimpang dari strategi (min. 15 karakter catatan)")
                            }
                        }
                        val canSave = !offline && !isSubmitting && (!ev.guardrail.requiresOverride || (overrideWarning && notes.trim().length >= 15))
                        Button(
                            onClick = {
                                val req = TradeRequest(
                                    ticker = ticker.trim(),
                                    action = action,
                                    price = priceStr.toDoubleOrNull() ?: 0.0,
                                    lots = lotsStr.toLongOrNull() ?: 0L,
                                    reasonCategory = reason,
                                    notes = notes,
                                    overrideWarning = overrideWarning
                                )
                                vm.submitTrade(req) {
                                    notes = ""
                                    overrideWarning = false
                                }
                            },
                            enabled = canSave
                        ) {
                            Text(if (isSubmitting) "Menyimpan..." else "Simpan ke Ledger")
                        }
                    }
                }
            }
        }

        // 5.3 Rekonsiliasi Saldo RDN
        item {
            OutlinedButton(
                onClick = { showReconcile = true },
                enabled = !offline,
                modifier = Modifier.fillMaxWidth()
            ) { Text("Rekonsiliasi Saldo RDN (ADJUSTMENT)") }
        }
    }

    if (showReconcile) {
        AlertDialog(
            onDismissRequest = { showReconcile = false },
            title = { Text("Rekonsiliasi Saldo RDN") },
            text = {
                OutlinedTextField(
                    value = actualRdnStr,
                    onValueChange = { actualRdnStr = it },
                    label = { Text("Saldo RDN Aktual di Sekuritas (Rp)") }
                )
            },
            confirmButton = {
                Button(onClick = {
                    actualRdnStr.toDoubleOrNull()?.let { vm.reconcileRdn(it, "Rekonsiliasi RDN bulanan") }
                    showReconcile = false
                }) { Text("Catat ADJUSTMENT") }
            },
            dismissButton = { TextButton(onClick = { showReconcile = false }) { Text("Batal") } }
        )
    }
}
