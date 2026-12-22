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
import androidx.compose.ui.unit.dp
import dev.fiyya.stockengine.data.repository.UiDataState
import dev.fiyya.stockengine.ui.MainViewModel
import dev.fiyya.stockengine.ui.components.*
import dev.fiyya.stockengine.ui.theme.StatusEmerald
import dev.fiyya.stockengine.ui.theme.StatusRose

/**
 * First-class Tab 2: Kalender Dividen & Jadwal Korporasi
 */
@Composable
fun DividendCalendarScreen(vm: MainViewModel) {
    val state by vm.calendar.collectAsState()
    var filter by remember { mutableStateOf("DIVIDEND") }
    val filters = listOf("DIVIDEND" to "Dividen", "ALL" to "Semua", "EARNINGS" to "Rilis LK", "RUPS" to "RUPS", "MACRO_MSCI" to "Makro")

    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            filters.forEach { (code, label) ->
                FilterChip(
                    selected = filter == code,
                    onClick = {
                        filter = code
                        vm.loadCalendar(if (code == "ALL") null else code)
                    },
                    label = { Text(label, maxLines = 1, softWrap = false) }
                )
            }
        }
        when (val s = state) {
            is UiDataState.Loading -> SkeletonBlock(100)
            is UiDataState.OfflineEmpty -> ErrorRetryCard(s.message, onRetry = { vm.loadCalendar(filter) })
            is UiDataState.Error -> ErrorRetryCard(s.message, onRetry = { vm.loadCalendar(filter) })
            is UiDataState.Unauthorized -> SkeletonBlock(100)
            is UiDataState.Online, is UiDataState.OfflineStale -> {
                val itemsList = s.dataOrNull()?.items.orEmpty()
                LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(itemsList) { ev ->
                        CockpitCard {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(
                                    checked = ev.isCompleted,
                                    onCheckedChange = { checked ->
                                        vm.toggleEventCompleted(ev.id, checked, if (filter == "ALL") null else filter)
                                    },
                                    enabled = !s.isOffline
                                )
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Text(ev.eventDate, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        val hLabel = if (ev.daysUntil >= 0) "H-${ev.daysUntil}" else "Selesai"
                                        StatusPill(hLabel, if (ev.daysUntil in 0..14) StatusEmerald else statusColor("WATCH"))
                                    }
                                    Text(ev.title, style = MaterialTheme.typography.bodyMedium)
                                    ev.estDividendPayoutIdr?.let { est ->
                                        Surface(
                                            color = StatusEmerald.copy(alpha = 0.12f),
                                            shape = RoundedCornerShape(8.dp)
                                        ) {
                                            Text(
                                                "Estimasi Diterima (${ev.ownedLots} lot): ${formatIdr(est)}",
                                                color = StatusEmerald,
                                                style = MaterialTheme.typography.labelMedium,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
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
    }
}

/**
 * Tab 4: Lainnya (Simulator, Audit, Diagnostics, Pengaturan)
 */
@Composable
fun MoreScreen(
    vm: MainViewModel,
    initialSubSection: Int = 0,
    onOpenTradeGate: (String?) -> Unit
) {
    var section by remember(initialSubSection) { mutableIntStateOf(initialSubSection) }
    val tabs = listOf("Simulator", "Audit", "Diagnostics", "Pengaturan")

    Column(Modifier.fillMaxSize()) {
        ScrollableTabRow(
            selectedTabIndex = section,
            edgePadding = 16.dp,
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            tabs.forEachIndexed { i, title ->
                Tab(
                    selected = section == i,
                    onClick = { section = i },
                    text = { Text(title, maxLines = 1, softWrap = false) }
                )
            }
        }
        when (section) {
            0 -> TradeScreen(vm = vm, initialTicker = null)
            1 -> AuditSubScreen(vm)
            2 -> DiagnosticsSubScreen(vm)
            3 -> SettingsSubScreen(vm)
        }
    }
}

@Composable
private fun AuditSubScreen(vm: MainViewModel) {
    val state by vm.audit.collectAsState()
    val a = state.dataOrNull()?.summary

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            CockpitCard {
                Text("Perbandingan Skor Disiplin (2026 vs 2027)", style = MaterialTheme.typography.titleMedium)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    MetricCell("Baseline Beli 2026", "${a?.baseline2026BuyScore ?: 78}/100", Modifier.weight(1f))
                    MetricCell("Baseline Jual 2026", "${a?.baseline2026SellScore ?: 51}/100", Modifier.weight(1f), valueColor = StatusRose)
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    MetricCell("Rata-rata Beli 2027", formatOptNum(a?.currentAvgBuyScore), Modifier.weight(1f), valueColor = StatusEmerald)
                    MetricCell("Rata-rata Jual 2027", formatOptNum(a?.currentAvgSellScore), Modifier.weight(1f))
                }
                Text(
                    "Target 2027: Skor Jual ≥ ${a?.target2027SellScore ?: 75}/100 • Total Transaksi: ${a?.totalBuyTrades ?: 0} Beli, ${a?.totalSellTrades ?: 0} Jual • Override: ${a?.overrideCount ?: 0}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun DiagnosticsSubScreen(vm: MainViewModel) {
    val state by vm.health.collectAsState()
    val h = state.dataOrNull()

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            CockpitCard {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Status Mesin Server", style = MaterialTheme.typography.titleMedium)
                    StatusPill(h?.syncMode ?: "OFFLINE")
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    MetricCell("SQLite", "${h?.sqlite?.journalMode?.uppercase() ?: "—"} (${h?.sqlite?.tableCount ?: 0} tabel)", Modifier.weight(1f))
                    MetricCell("Sidecar idx", h?.sidecar?.version ?: "—", Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { vm.loadHealth() }, shape = RoundedCornerShape(10.dp), modifier = Modifier.weight(1f)) {
                        Text("Refresh", maxLines = 1)
                    }
                    Button(
                        onClick = { vm.triggerManualSync("ALL") },
                        enabled = !state.isOffline,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.weight(1f)
                    ) { Text("Sync Manual", maxLines = 1) }
                }
            }
        }
        h?.recentSyncLogs?.let { logs ->
            items(logs) { log ->
                CockpitCard {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("${log.tier} • ${log.ticker ?: "-"}", style = MaterialTheme.typography.titleSmall)
                        StatusPill("${log.status} (${log.exitCode ?: "-"})")
                    }
                    if (log.message.isNotBlank()) {
                        Text(log.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsSubScreen(vm: MainViewModel) {
    val username by vm.signedInUsername.collectAsState()
    val dark by vm.darkTheme.collectAsState()
    var url by remember { mutableStateOf(vm.config.baseUrl) }
    var pingResult by remember { mutableStateOf<Pair<Boolean, String>?>(null) }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            CockpitCard {
                Text("Akun & Sesi", style = MaterialTheme.typography.titleMedium)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column {
                        Text(username ?: "fiyya", style = MaterialTheme.typography.titleSmall)
                        Text("Sesi JWT terenkripsi di Android Keystore", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    StatusPill("AKTIF", StatusEmerald)
                }
                OutlinedButton(
                    onClick = { vm.signOut("Anda telah keluar.") },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Keluar (Sign Out)") }
            }
        }
        item {
            CockpitCard {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column {
                        Text("Mode Gelap", style = MaterialTheme.typography.titleSmall)
                        Text("Tampilan gelap nyaman di malam hari", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(checked = dark, onCheckedChange = { vm.setDarkTheme(it) })
                }
            }
        }
        item {
            CockpitCard {
                Text("Koneksi Server VPS", style = MaterialTheme.typography.titleMedium)
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text("URL Server") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { vm.updateServerUrl(url) },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.weight(1f)
                    ) { Text("Simpan") }
                    OutlinedButton(
                        onClick = { vm.pingServer(url) { ok, msg -> pingResult = ok to msg } },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.weight(1f)
                    ) { Text("Cek Server") }
                }
                pingResult?.let { (ok, msg) ->
                    Text(msg, color = if (ok) StatusEmerald else StatusRose, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}
