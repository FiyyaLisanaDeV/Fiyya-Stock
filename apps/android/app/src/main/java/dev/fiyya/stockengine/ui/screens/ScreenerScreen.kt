package dev.fiyya.stockengine.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.fiyya.stockengine.data.repository.UiDataState
import dev.fiyya.stockengine.ui.MainViewModel
import dev.fiyya.stockengine.ui.components.*
import dev.fiyya.stockengine.ui.theme.StatusEmerald

@Composable
fun ScreenerScreen(
    vm: MainViewModel,
    onOpenDetail: (String) -> Unit
) {
    val state by vm.screener.collectAsState()
    var activePreset by remember { mutableStateOf("BLUECHIP_FORTRESS") }
    var sectorGapOnly by remember { mutableStateOf(false) }

    fun reload(preset: String, gapOnly: Boolean) {
        activePreset = preset
        sectorGapOnly = gapOnly
        vm.loadScreener(preset = preset, sectorGapOnly = gapOnly)
    }

    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Screener Multi-Sektor", style = MaterialTheme.typography.titleLarge)

        // Two 1-tap Presets: Bluechip Fundamental Solid & 2027 Dividend-Value Affordable
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = activePreset == "BLUECHIP_FORTRESS",
                onClick = { reload("BLUECHIP_FORTRESS", sectorGapOnly) },
                label = { Text("Bluechip Solid") }
            )
            FilterChip(
                selected = activePreset == "2027_DIVIDEND_AFFORDABLE",
                onClick = { reload("2027_DIVIDEND_AFFORDABLE", sectorGapOnly) },
                label = { Text("2027 Affordable") }
            )
        }

        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Hanya Isi Celah Sektor", style = MaterialTheme.typography.bodyMedium)
            Switch(
                checked = sectorGapOnly,
                onCheckedChange = { reload(activePreset, it) }
            )
        }

        when (val s = state) {
            is UiDataState.Loading -> SkeletonBlock(120)
            is UiDataState.OfflineEmpty -> ErrorRetryCard(s.message, onRetry = { reload(activePreset, sectorGapOnly) })
            is UiDataState.Error -> ErrorRetryCard(s.message, onRetry = { reload(activePreset, sectorGapOnly) })
            is UiDataState.Unauthorized -> ErrorRetryCard("401 Unauthorized", onRetry = { reload(activePreset, sectorGapOnly) })
            is UiDataState.Online, is UiDataState.OfflineStale -> {
                val data = s.dataOrNull()!!
                val offline = s.isOffline
                if (data.missingSectorClusters.isNotEmpty()) {
                    Text(
                        "Celah sektor kosong: ${data.missingSectorClusters.joinToString(", ")}",
                        style = MaterialTheme.typography.bodySmall,
                        color = StatusEmerald
                    )
                }
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(data.items) { item ->
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(
                                    Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        "${item.emiten.ticker} • ${item.price?.let { formatIdr(it) } ?: "—"}",
                                        style = MaterialTheme.typography.titleMedium
                                    )
                                    StatusPill("Skor ${item.buyScore.totalScore}/100")
                                }
                                Text(
                                    "${item.emiten.name} (${item.emiten.macroCluster2027})",
                                    style = MaterialTheme.typography.bodySmall
                                )
                                Text(
                                    "PER ${formatOptNum(item.financial.per)} • PBV ${formatOptNum(item.financial.pbv)} • ROE ${formatOptNum(item.financial.roe, "%")} • Div ${formatOptNum(item.financial.divYield, "%")}",
                                    style = MaterialTheme.typography.bodySmall
                                )
                                val debtText = if (item.emiten.isBank) {
                                    "NPL ${formatOptNum(item.financial.npl, "%")} • CAR ${formatOptNum(item.financial.car, "%")}"
                                } else {
                                    "DER ${formatOptNum(item.financial.der, "x")} • Div Streak ${item.continuity?.divStreakYears ?: 0} th"
                                }
                                Text(debtText, style = MaterialTheme.typography.labelMedium)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(
                                        onClick = { vm.addWatchlist(item.emiten.ticker) },
                                        enabled = !offline
                                    ) { Text("+ Watchlist") }
                                    TextButton(onClick = { onOpenDetail(item.emiten.ticker) }) {
                                        Text("Detail")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
