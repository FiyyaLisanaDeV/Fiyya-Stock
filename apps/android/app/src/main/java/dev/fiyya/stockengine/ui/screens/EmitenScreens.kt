package dev.fiyya.stockengine.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.fiyya.stockengine.data.remote.EmitenDetailResponse
import dev.fiyya.stockengine.data.remote.VerifiedInputRequest
import dev.fiyya.stockengine.data.repository.UiDataState
import dev.fiyya.stockengine.ui.MainViewModel
import dev.fiyya.stockengine.ui.components.*
import dev.fiyya.stockengine.ui.theme.StatusAmber
import dev.fiyya.stockengine.ui.theme.StatusEmerald
import dev.fiyya.stockengine.ui.theme.StatusRose

@Composable
fun EmitenListScreen(
    vm: MainViewModel,
    onSelectTicker: (String) -> Unit
) {
    val state by vm.emitens.collectAsState()
    var query by remember { mutableStateOf("") }

    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedTextField(
            value = query,
            onValueChange = {
                query = it
                vm.loadEmitens(it.ifBlank { null })
            },
            label = { Text("Cari ticker atau emiten...") },
            modifier = Modifier.fillMaxWidth()
        )
        when (val s = state) {
            is UiDataState.Loading -> SkeletonBlock(100)
            is UiDataState.OfflineEmpty -> ErrorRetryCard(s.message, onRetry = { vm.loadEmitens() })
            is UiDataState.Error -> ErrorRetryCard(s.message, onRetry = { vm.loadEmitens() })
            is UiDataState.Unauthorized -> ErrorRetryCard("401 Unauthorized", onRetry = { vm.loadEmitens() })
            is UiDataState.Online, is UiDataState.OfflineStale -> {
                val itemsList = s.dataOrNull()?.items.orEmpty()
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(itemsList) { item ->
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelectTicker(item.emiten.ticker) }
                        ) {
                            Row(
                                Modifier.fillMaxWidth().padding(14.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        "${item.emiten.ticker} • ${item.emiten.macroCluster2027}",
                                        style = MaterialTheme.typography.titleMedium
                                    )
                                    Text(item.emiten.name, style = MaterialTheme.typography.bodySmall)
                                }
                                Column(horizontalAlignment = Alignment.End) {
                                    Text(
                                        item.price?.let { formatIdr(it) } ?: "—",
                                        style = MaterialTheme.typography.titleSmall
                                    )
                                    StatusPill(item.emiten.status)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun EmitenDetailScreen(
    ticker: String,
    vm: MainViewModel,
    onTradeTicker: (String) -> Unit
) {
    LaunchedEffect(ticker) { vm.loadEmitenDetail(ticker) }
    val state by vm.selectedDetail.collectAsState()
    var subTab by remember { mutableIntStateOf(0) }
    var showVerifiedSheet by remember { mutableStateOf(false) }

    when (val s = state) {
        is UiDataState.Loading -> Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SkeletonBlock(120)
            SkeletonBlock(200)
        }
        is UiDataState.OfflineEmpty -> Box(Modifier.padding(16.dp)) {
            ErrorRetryCard(s.message, onRetry = { vm.loadEmitenDetail(ticker) })
        }
        is UiDataState.Error -> Box(Modifier.padding(16.dp)) {
            ErrorRetryCard(s.message, onRetry = { vm.loadEmitenDetail(ticker) })
        }
        is UiDataState.Unauthorized -> Box(Modifier.padding(16.dp)) {
            ErrorRetryCard("401 Unauthorized — periksa token di Pengaturan.", onRetry = { vm.loadEmitenDetail(ticker) })
        }
        is UiDataState.Online, is UiDataState.OfflineStale -> {
            val d: EmitenDetailResponse = s.dataOrNull()!!
            val offline = s.isOffline
            val subTabs = listOf("Tesis", "Keuangan", "Makro", "Seasonality", "Teknikal")

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (s is UiDataState.OfflineStale) {
                    item { StaleOfflineBanner(s.fetchedAtEpochMs) }
                }
                // Persistent Header
                item {
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    "${d.emiten.ticker} • ${d.price?.let { formatIdr(it) } ?: "—"}",
                                    style = MaterialTheme.typography.titleLarge
                                )
                                StatusPill(d.thesisEvaluation?.status ?: "WATCH")
                            }
                            Text(d.emiten.name, style = MaterialTheme.typography.bodySmall)
                            d.buyScore?.let { bs ->
                                Text(
                                    "Buy Score: ${bs.totalScore}/100 (${bs.category}) • Div Spread vs ID10Y: ${formatOptNum(bs.dividendYieldSpreadPct, "%")}",
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = { showVerifiedSheet = true },
                                    enabled = !offline
                                ) { Text("Input idx_verified") }
                                Button(
                                    onClick = { onTradeTicker(d.emiten.ticker) },
                                    enabled = !offline
                                ) { Text("+ Beli / Jual") }
                            }
                        }
                    }
                }

                // 5 Sub-Tabs
                item {
                    ScrollableTabRow(selectedTabIndex = subTab) {
                        subTabs.forEachIndexed { idx, label ->
                            Tab(selected = subTab == idx, onClick = { subTab = idx }, text = { Text(label) })
                        }
                    }
                }

                when (subTab) {
                    0 -> item { ThesisSubTab(d) }
                    1 -> item { FinancialsSubTab(d) }
                    2 -> item { MacroSpreadSubTab(d) }
                    3 -> item { SeasonalitySubTab(d) }
                    4 -> item { TechnicalEmaMaSubTab(d) }
                }
            }

            if (showVerifiedSheet) {
                VerifiedInputDialog(
                    ticker = d.emiten.ticker,
                    isBank = d.emiten.isBank,
                    onDismiss = { showVerifiedSheet = false },
                    onSave = { req ->
                        vm.submitVerified(req)
                        showVerifiedSheet = false
                    }
                )
            }
        }
    }
}

@Composable
private fun ThesisSubTab(d: EmitenDetailResponse) {
    val eval = d.thesisEvaluation
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Checklist Syarat Beli", style = MaterialTheme.typography.titleMedium)
            if (eval == null || eval.buyRuleChecks.isEmpty()) {
                Text("Belum ada aturan tesis untuk emiten ini.")
            } else {
                eval.buyRuleChecks.forEach { r ->
                    val symbol = when (r.state) {
                        "PASS" -> "✓"
                        "FAIL" -> "✗"
                        else -> "?"
                    }
                    val col = when (r.state) {
                        "PASS" -> StatusEmerald
                        "FAIL" -> StatusRose
                        else -> StatusAmber
                    }
                    Text("$symbol ${r.label} (Aktual: ${formatOptNum(r.actual)})", color = col)
                }
                Spacer(Modifier.height(6.dp))
                Text("Batas Tinjau Ulang (Review Rules)", style = MaterialTheme.typography.titleMedium)
                eval.reviewRuleChecks.forEach { r ->
                    val triggered = r.state == "PASS"
                    Text(
                        "${if (triggered) "✗ TERPICU" else "✓ Aman"}: ${r.label} (Aktual: ${formatOptNum(r.actual)})",
                        color = if (triggered) StatusRose else StatusEmerald
                    )
                }
            }
        }
    }
}

@Composable
private fun FinancialsSubTab(d: EmitenDetailResponse) {
    val f = d.effectiveFinancial
    val c = d.continuity
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Ringkasan Fundamental (${f?.source ?: "—"} • ${f?.period ?: "—"})", style = MaterialTheme.typography.titleMedium)
            Text("PER: ${formatOptNum(f?.per)} • PBV: ${formatOptNum(f?.pbv)} • ROE: ${formatOptNum(f?.roe, "%")}")
            Text("Div Yield: ${formatOptNum(f?.divYield, "%")} • DPS: ${f?.dps?.let { formatIdr(it) } ?: "—"} • Payout: ${formatOptNum(f?.payoutRatio, "%")}")
            if (d.emiten.isBank) {
                Text("NPL: ${formatOptNum(f?.npl, "%")} • CAR: ${formatOptNum(f?.car, "%")} • NIM: ${formatOptNum(f?.nim, "%")}")
            } else {
                Text("DER: ${formatOptNum(f?.der, "x")} • FCF: ${formatOptNum(f?.fcf)}")
            }
            c?.let {
                HorizontalDivider(Modifier.padding(vertical = 6.dp))
                Text("Skor Kontinuitas: ${it.continuityScore}/100", style = MaterialTheme.typography.titleSmall)
                Text("Profit Streak: ${it.profitStreakYears} th • Dividen Streak: ${it.divStreakYears} th • OCF/NI 3Y: ${formatOptNum(it.ocfToNiAvg3y, "x")}")
            }
        }
    }
}

@Composable
private fun MacroSpreadSubTab(d: EmitenDetailResponse) {
    var simId10y by remember(d.id10yPct) { mutableFloatStateOf(d.id10yPct.toFloat()) }
    val dy = d.effectiveFinancial?.divYield
    val per = d.effectiveFinancial?.per
    val simDivSpread = dy?.let { it - simId10y }
    val simEySpread = per?.takeIf { it > 0.0 }?.let { (100.0 / it) - simId10y }

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Simulasi Cepat ID10Y (Read-Only)", style = MaterialTheme.typography.titleMedium)
            Text("Asumsi ID10Y: ${String.format("%.2f%%", simId10y)}")
            Slider(value = simId10y, onValueChange = { simId10y = it }, valueRange = 5.0f..9.5f)
            Text("Dividend Yield Spread: ${formatOptNum(simDivSpread, "%")}")
            Text("Earnings Yield Spread: ${formatOptNum(simEySpread, "%")}")
        }
    }
}

@Composable
private fun SeasonalitySubTab(d: EmitenDetailResponse) {
    val s = d.seasonality
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Seasonality 10Y Heatmap", style = MaterialTheme.typography.titleMedium)
            if (s == null || s.insufficientHistory) {
                Text(
                    "Insufficient History (< 3 tahun data historis).",
                    color = StatusAmber,
                    style = MaterialTheme.typography.bodyMedium
                )
            } else {
                s.monthlyReturns.forEach { m ->
                    Text("Bulan ${m.periodIndex}: Avg ${String.format("%.2f%%", m.avgValue)} • Win Rate ${String.format("%.0f%%", m.winRate)} (${m.sampleYears} th)")
                }
            }
        }
    }
}

@Composable
private fun TechnicalEmaMaSubTab(d: EmitenDetailResponse) {
    val t = d.technicalLatest
    var preset by remember { mutableStateOf("CLEAN") }

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Teknikal Full EMA & MA", style = MaterialTheme.typography.titleMedium)
                StatusPill(t?.trendRegime ?: "INSUFFICIENT_DATA")
            }
            Text(
                "Timing masuk saja — tidak pernah mengubah status fundamental tesis.",
                style = MaterialTheme.typography.bodySmall,
                color = StatusAmber
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(selected = preset == "CLEAN", onClick = { preset = "CLEAN" }, label = { Text("Clean 20/50/200") })
                FilterChip(selected = preset == "TACTICAL", onClick = { preset = "TACTICAL" }, label = { Text("Tactical 5/10/20") })
                FilterChip(selected = preset == "FULL", onClick = { preset = "FULL" }, label = { Text("Full 5–200") })
            }
            if (t == null) {
                Text("Belum ada data teknikal.")
            } else {
                val rows = buildList {
                    if (preset == "TACTICAL" || preset == "FULL") {
                        add("MA5" to t.ma5); add("EMA5" to t.ema5)
                        add("MA10" to t.ma10); add("EMA10" to t.ema10)
                    }
                    add("MA20" to t.ma20); add("EMA20" to t.ema20)
                    if (preset == "CLEAN" || preset == "FULL") {
                        add("MA50" to t.ma50); add("EMA50" to t.ema50)
                    }
                    if (preset == "FULL") {
                        add("MA100" to t.ma100); add("EMA100" to t.ema100)
                    }
                    if (preset == "CLEAN" || preset == "FULL") {
                        add("MA200" to t.ma200); add("EMA200" to t.ema200)
                    }
                }
                rows.forEach { (name, value) ->
                    val label = if (value == null) {
                        "Insufficient Bars"
                    } else {
                        val dist = if (value > 0) ((t.closePrice - value) / value) * 100.0 else 0.0
                        "${formatIdr(value)} (${String.format("%+.2f%%", dist)})"
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(name, style = MaterialTheme.typography.bodyMedium)
                        Text(label, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
    }
}

@Composable
private fun VerifiedInputDialog(
    ticker: String,
    isBank: Boolean,
    onDismiss: () -> Unit,
    onSave: (VerifiedInputRequest) -> Unit
) {
    var period by remember { mutableStateOf("2026Q3") }
    var roe by remember { mutableStateOf("") }
    var npl by remember { mutableStateOf("") }
    var car by remember { mutableStateOf("") }
    var der by remember { mutableStateOf("") }
    var fcf by remember { mutableStateOf("") }
    var dps by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Input Terverifikasi IDX ($ticker)") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Field kosong dikirim sebagai null (bukan 0).", style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(period, { period = it }, label = { Text("Periode (mis. 2026Q3)") })
                OutlinedTextField(roe, { roe = it }, label = { Text("ROE (%)") })
                if (isBank) {
                    OutlinedTextField(npl, { npl = it }, label = { Text("NPL (%)") })
                    OutlinedTextField(car, { car = it }, label = { Text("CAR (%)") })
                } else {
                    OutlinedTextField(der, { der = it }, label = { Text("DER (x)") })
                    OutlinedTextField(fcf, { fcf = it }, label = { Text("FCF") })
                }
                OutlinedTextField(dps, { dps = it }, label = { Text("DPS Tahunan (Rp)") })
            }
        },
        confirmButton = {
            Button(onClick = {
                onSave(
                    VerifiedInputRequest(
                        ticker = ticker,
                        period = period.trim().ifEmpty { "2026Q3" },
                        periodEndDate = "2026-09-30",
                        roe = roe.toDoubleOrNull(),
                        npl = npl.toDoubleOrNull(),
                        car = car.toDoubleOrNull(),
                        der = der.toDoubleOrNull(),
                        fcf = fcf.toDoubleOrNull(),
                        dps = dps.toDoubleOrNull()
                    )
                )
            }) { Text("Simpan idx_verified") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Batal") } }
    )
}
