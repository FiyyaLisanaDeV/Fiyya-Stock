package dev.fiyya.stockengine.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.fiyya.stockengine.data.remote.EmitenDetailResponse
import dev.fiyya.stockengine.data.remote.VerifiedInputRequest
import dev.fiyya.stockengine.data.repository.UiDataState
import dev.fiyya.stockengine.ui.MainViewModel
import dev.fiyya.stockengine.ui.components.*
import dev.fiyya.stockengine.ui.theme.StatusAmber
import dev.fiyya.stockengine.ui.theme.StatusEmerald
import dev.fiyya.stockengine.ui.theme.StatusRose
import java.util.Locale

@Composable
fun EmitenListScreen(
    vm: MainViewModel,
    onSelectTicker: (String) -> Unit
) {
    val state by vm.emitens.collectAsState()
    var query by remember { mutableStateOf("") }

    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedTextField(
            value = query,
            onValueChange = {
                query = it
                vm.loadEmitens(it.ifBlank { null })
            },
            label = { Text("Cari ticker atau nama emiten") },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            singleLine = true,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth()
        )
        when (val s = state) {
            is UiDataState.Loading -> SkeletonBlock(100)
            is UiDataState.OfflineEmpty -> ErrorRetryCard(s.message, onRetry = { vm.loadEmitens() })
            is UiDataState.Error -> ErrorRetryCard(s.message, onRetry = { vm.loadEmitens() })
            is UiDataState.Unauthorized -> SkeletonBlock(100)
            is UiDataState.Online, is UiDataState.OfflineStale -> {
                val itemsList = s.dataOrNull()?.items.orEmpty()
                LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(itemsList) { item ->
                        CockpitCard(onClick = { onSelectTicker(item.emiten.ticker) }) {
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(item.emiten.ticker, style = MaterialTheme.typography.titleMedium)
                                    Text(
                                        "${item.emiten.name} • ${item.emiten.macroCluster2027}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Column(horizontalAlignment = Alignment.End) {
                                    Text(item.price?.let { formatIdr(it) } ?: "—", style = MaterialTheme.typography.titleSmall)
                                    Spacer(Modifier.height(4.dp))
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
        is UiDataState.Loading -> Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SkeletonBlock(130)
            SkeletonBlock(200)
        }
        is UiDataState.OfflineEmpty -> Box(Modifier.padding(16.dp)) {
            ErrorRetryCard(s.message, onRetry = { vm.loadEmitenDetail(ticker) })
        }
        is UiDataState.Error -> Box(Modifier.padding(16.dp)) {
            ErrorRetryCard(s.message, onRetry = { vm.loadEmitenDetail(ticker) })
        }
        is UiDataState.Unauthorized -> Box(Modifier.padding(16.dp)) { SkeletonBlock(120) }
        is UiDataState.Online, is UiDataState.OfflineStale -> {
            val d: EmitenDetailResponse = s.dataOrNull()!!
            val offline = s.isOffline
            val subTabs = listOf("Tesis", "Keuangan", "Makro 10Y", "Seasonality", "Teknikal")

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (s is UiDataState.OfflineStale) {
                    item { StaleOfflineBanner(s.fetchedAtEpochMs) }
                }

                // Persistent Header Card
                item {
                    CockpitCard {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    "${d.emiten.ticker}  •  ${d.price?.let { formatIdr(it) } ?: "—"}",
                                    style = MaterialTheme.typography.titleLarge
                                )
                                Text(d.emiten.name, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            StatusPill(d.thesisEvaluation?.status ?: "WATCH")
                        }
                        d.buyScore?.let { bs ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                MetricCell("Buy Score", "${bs.totalScore}/100 (${bs.category})")
                                MetricCell("Div Spread", formatOptNum(bs.dividendYieldSpreadPct, "%"))
                                MetricCell("EY Spread", formatOptNum(bs.earningsYieldSpreadPct, "%"))
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = { showVerifiedSheet = true },
                                enabled = !offline,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.weight(1f)
                            ) { Text("Input idx_verified", maxLines = 1) }
                            Button(
                                onClick = { onTradeTicker(d.emiten.ticker) },
                                enabled = !offline,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.weight(1f)
                            ) { Text("+ Beli / Jual", maxLines = 1) }
                        }
                    }
                }

                // Clean ScrollableTabRow (never wraps words!)
                item {
                    ScrollableTabRow(
                        selectedTabIndex = subTab,
                        edgePadding = 0.dp,
                        containerColor = MaterialTheme.colorScheme.background
                    ) {
                        subTabs.forEachIndexed { idx, label ->
                            Tab(
                                selected = subTab == idx,
                                onClick = { subTab = idx },
                                text = { Text(label, maxLines = 1, softWrap = false) }
                            )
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
internal fun ThesisSubTab(d: EmitenDetailResponse) {
    val eval = d.thesisEvaluation
    CockpitCard {
        Text("Checklist Syarat Tambah Beli", style = MaterialTheme.typography.titleMedium)
        if (eval == null || eval.buyRuleChecks.isEmpty()) {
            Text("Belum ada aturan tesis untuk emiten ini.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            eval.buyRuleChecks.forEach { r ->
                val (symbol, col) = when (r.state) {
                    "PASS" -> "✓" to StatusEmerald
                    "FAIL" -> "✗" to StatusRose
                    else -> "?" to StatusAmber
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("$symbol  ${r.label}", color = col, style = MaterialTheme.typography.bodyMedium)
                    Text(formatOptNum(r.actual), style = MaterialTheme.typography.labelMedium)
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outline)
            Text("Batas Tinjau Ulang (Review Rules)", style = MaterialTheme.typography.titleMedium)
            eval.reviewRuleChecks.forEach { r ->
                val triggered = r.state == "PASS"
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(
                        "${if (triggered) "✗ TERPICU" else "✓ Aman"}  ${r.label}",
                        color = if (triggered) StatusRose else StatusEmerald,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(formatOptNum(r.actual), style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

@Composable
private fun FinancialsSubTab(d: EmitenDetailResponse) {
    val f = d.effectiveFinancial
    val c = d.continuity
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        CockpitCard {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Rasio Fundamental", style = MaterialTheme.typography.titleMedium)
                StatusPill("${f?.source ?: "—"} • ${f?.period ?: "—"}")
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                MetricCell("PER", formatOptNum(f?.per, "x"), Modifier.weight(1f))
                MetricCell("PBV", formatOptNum(f?.pbv, "x"), Modifier.weight(1f))
                MetricCell("ROE", formatOptNum(f?.roe, "%"), Modifier.weight(1f))
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                MetricCell("Div Yield", formatOptNum(f?.divYield, "%"), Modifier.weight(1f), valueColor = StatusEmerald)
                MetricCell("DPS", f?.dps?.let { formatIdr(it) } ?: "—", Modifier.weight(1f))
                MetricCell("Payout", formatOptNum(f?.payoutRatio, "%"), Modifier.weight(1f))
            }
            if (d.emiten.isBank) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    MetricCell("NPL", formatOptNum(f?.npl, "%"), Modifier.weight(1f))
                    MetricCell("CAR", formatOptNum(f?.car, "%"), Modifier.weight(1f))
                    MetricCell("NIM", formatOptNum(f?.nim, "%"), Modifier.weight(1f))
                }
            } else {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    MetricCell("DER", formatOptNum(f?.der, "x"), Modifier.weight(1f))
                    MetricCell("OCF/NI 3Y", formatOptNum(c?.ocfToNiAvg3y, "x"), Modifier.weight(1f))
                    MetricCell("Kontinuitas", "${c?.continuityScore ?: 0}/100", Modifier.weight(1f))
                }
            }
        }
        if (d.financialHistory.isNotEmpty()) {
            CockpitCard {
                Text("Tren 5 Tahun: Laba vs Arus Kas", style = MaterialTheme.typography.titleMedium)
                FinancialBarChart(d.financialHistory)
            }
        }
    }
}

@Composable
internal fun MacroSpreadSubTab(d: EmitenDetailResponse) {
    var simId10y by remember(d.id10yPct) { mutableFloatStateOf(d.id10yPct.toFloat()) }
    val dy = d.effectiveFinancial?.divYield
    val per = d.effectiveFinancial?.per
    val simDivSpread = dy?.let { it - simId10y }
    val simEySpread = per?.takeIf { it > 0.0 }?.let { (100.0 / it) - simId10y }

    CockpitCard {
        Text("Simulasi Sensitivitas ID10Y (Read-Only)", style = MaterialTheme.typography.titleMedium)
        Text(
            "Asumsi Yield SBN 10Y: ${String.format(Locale.US, "%.2f%%", simId10y)}",
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary
        )
        Slider(value = simId10y, onValueChange = { simId10y = it }, valueRange = 5.0f..9.5f)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            MetricCell("Dividend Spread", formatOptNum(simDivSpread, "%"), Modifier.weight(1f))
            MetricCell("Earnings Yield Spread", formatOptNum(simEySpread, "%"), Modifier.weight(1f))
        }
    }
}

@Composable
internal fun SeasonalitySubTab(d: EmitenDetailResponse) {
    val s = d.seasonality
    CockpitCard {
        Text("Seasonality Return Bulanan (Jan–Des)", style = MaterialTheme.typography.titleMedium)
        if (s == null || s.insufficientHistory) {
            StatusPill("Insufficient History (< 3 tahun)", StatusAmber)
            Text(
                "Data historis harga emiten belum mencapai 3 tahun penuh untuk menghitung pola musiman.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            SeasonalityHeatmapGrid(s.monthlyReturns)
        }
    }
}

@Composable
internal fun TechnicalEmaMaSubTab(d: EmitenDetailResponse) {
    val t = d.technicalLatest
    var preset by remember { mutableStateOf("CLEAN") }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (d.ohlcv.size >= 2) {
            CockpitCard {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Grafik Harga (90 Hari Terakhir)", style = MaterialTheme.typography.titleMedium)
                    StatusPill(t?.trendRegime ?: "INSUFFICIENT_DATA")
                }
                PriceCloseChart(d.ohlcv)
                Text(
                    "Timing masuk saja — tidak pernah mengubah status fundamental tesis.",
                    style = MaterialTheme.typography.labelSmall,
                    color = StatusAmber
                )
            }
        }
        CockpitCard {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(selected = preset == "CLEAN", onClick = { preset = "CLEAN" }, label = { Text("Clean", maxLines = 1) })
                FilterChip(selected = preset == "TACTICAL", onClick = { preset = "TACTICAL" }, label = { Text("Tactical", maxLines = 1) })
                FilterChip(selected = preset == "FULL", onClick = { preset = "FULL" }, label = { Text("Full 5–200", maxLines = 1) })
            }
            if (t == null) {
                Text("Belum ada data teknikal.", color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(name, style = MaterialTheme.typography.labelMedium)
                        if (value == null) {
                            StatusPill("Insufficient Bars", StatusAmber)
                        } else {
                            val dist = if (value > 0) ((t.closePrice - value) / value) * 100.0 else 0.0
                            Text("${formatIdr(value)} (${String.format(Locale.US, "%+.2f%%", dist)})", style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun VerifiedInputDialog(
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
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Field kosong dikirim sebagai null (bukan 0).", style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(period, { period = it }, label = { Text("Periode (mis. 2026Q3)") }, singleLine = true)
                OutlinedTextField(roe, { roe = it }, label = { Text("ROE (%)") }, singleLine = true)
                if (isBank) {
                    OutlinedTextField(npl, { npl = it }, label = { Text("NPL (%)") }, singleLine = true)
                    OutlinedTextField(car, { car = it }, label = { Text("CAR (%)") }, singleLine = true)
                } else {
                    OutlinedTextField(der, { der = it }, label = { Text("DER (x)") }, singleLine = true)
                    OutlinedTextField(fcf, { fcf = it }, label = { Text("FCF") }, singleLine = true)
                }
                OutlinedTextField(dps, { dps = it }, label = { Text("DPS Tahunan (Rp)") }, singleLine = true)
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
            }) { Text("Simpan") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Batal") } }
    )
}
