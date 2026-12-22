package dev.fiyya.stockengine.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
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

    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        CockpitCard {
            Text("Preset Screener Multi-Sektor", style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = activePreset == "BLUECHIP_FORTRESS",
                    onClick = { reload("BLUECHIP_FORTRESS", sectorGapOnly) },
                    label = { Text("Bluechip Solid", maxLines = 1) }
                )
                FilterChip(
                    selected = activePreset == "2027_DIVIDEND_AFFORDABLE",
                    onClick = { reload("2027_DIVIDEND_AFFORDABLE", sectorGapOnly) },
                    label = { Text("2027 Affordable", maxLines = 1) }
                )
            }
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Hanya Isi Celah Sektor", style = MaterialTheme.typography.bodyMedium)
                Switch(checked = sectorGapOnly, onCheckedChange = { reload(activePreset, it) })
            }
        }

        when (val s = state) {
            is UiDataState.Loading -> SkeletonBlock(120)
            is UiDataState.OfflineEmpty -> ErrorRetryCard(s.message, onRetry = { reload(activePreset, sectorGapOnly) })
            is UiDataState.Error -> ErrorRetryCard(s.message, onRetry = { reload(activePreset, sectorGapOnly) })
            is UiDataState.Unauthorized -> SkeletonBlock(120)
            is UiDataState.Online, is UiDataState.OfflineStale -> {
                val data = s.dataOrNull()!!
                val offline = s.isOffline
                if (data.missingSectorClusters.isNotEmpty()) {
                    Text(
                        "Celah sektor kosong: ${data.missingSectorClusters.joinToString(", ")}",
                        style = MaterialTheme.typography.labelMedium,
                        color = StatusEmerald
                    )
                }
                LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(data.items) { item ->
                        CockpitCard(onClick = { onOpenDetail(item.emiten.ticker) }) {
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        "${item.emiten.ticker}  •  ${item.price?.let { formatIdr(it) } ?: "—"}",
                                        style = MaterialTheme.typography.titleMedium
                                    )
                                    Text(
                                        "${item.emiten.name} (${item.emiten.macroCluster2027})",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                StatusPill("${item.buyScore.totalScore}/100")
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                MetricCell("PER", formatOptNum(item.financial.per, "x"), Modifier.weight(1f))
                                MetricCell("PBV", formatOptNum(item.financial.pbv, "x"), Modifier.weight(1f))
                                MetricCell("ROE", formatOptNum(item.financial.roe, "%"), Modifier.weight(1f))
                                MetricCell("Div", formatOptNum(item.financial.divYield, "%"), Modifier.weight(1f), valueColor = StatusEmerald)
                            }
                            val extra = if (item.emiten.isBank) {
                                "NPL ${formatOptNum(item.financial.npl, "%")} • CAR ${formatOptNum(item.financial.car, "%")}"
                            } else {
                                "DER ${formatOptNum(item.financial.der, "x")} • Div Streak ${item.continuity?.divStreakYears ?: 0} th"
                            }
                            Text(extra, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = { vm.addWatchlist(item.emiten.ticker) },
                                    enabled = !offline,
                                    shape = RoundedCornerShape(10.dp)
                                ) { Text("+ Watchlist", maxLines = 1) }
                                TextButton(onClick = { onOpenDetail(item.emiten.ticker) }) { Text("Detail") }
                            }
                        }
                    }
                }
            }
        }
    }
}
