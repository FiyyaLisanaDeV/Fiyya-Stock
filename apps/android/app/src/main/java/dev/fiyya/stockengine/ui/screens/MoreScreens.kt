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
import kotlinx.coroutines.launch

@Composable
fun MoreScreen(
    vm: MainViewModel,
    initialSubSection: Int = 0
) {
    var section by remember(initialSubSection) { mutableIntStateOf(initialSubSection) }
    val tabs = listOf("Kalender", "Audit", "Diagnostics", "Pengaturan")

    Column(Modifier.fillMaxSize()) {
        TabRow(selectedTabIndex = section) {
            tabs.forEachIndexed { i, title ->
                Tab(selected = section == i, onClick = { section = i }, text = { Text(title) })
            }
        }
        when (section) {
            0 -> DividendCalendarSubScreen(vm)
            1 -> AuditSubScreen(vm)
            2 -> DiagnosticsSubScreen(vm)
            3 -> SettingsSubScreen(vm)
        }
    }
}

@Composable
private fun DividendCalendarSubScreen(vm: MainViewModel) {
    val state by vm.calendar.collectAsState()
    var filter by remember { mutableStateOf("DIVIDEND") }
    val filters = listOf("DIVIDEND" to "Dividen", "ALL" to "Semua", "EARNINGS" to "Rilis LK", "RUPS" to "RUPS", "MACRO_MSCI" to "Makro")

    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Monitoring Kalender Dividen & Event", style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            filters.forEach { (code, label) ->
                FilterChip(
                    selected = filter == code,
                    onClick = {
                        filter = code
                        vm.loadCalendar(if (code == "ALL") null else code)
                    },
                    label = { Text(label) }
                )
            }
        }
        when (val s = state) {
            is UiDataState.Loading -> SkeletonBlock(100)
            is UiDataState.OfflineEmpty -> ErrorRetryCard(s.message, onRetry = { vm.loadCalendar(filter) })
            is UiDataState.Error -> ErrorRetryCard(s.message, onRetry = { vm.loadCalendar(filter) })
            is UiDataState.Unauthorized -> ErrorRetryCard("401 Unauthorized", onRetry = { vm.loadCalendar(filter) })
            is UiDataState.Online, is UiDataState.OfflineStale -> {
                val itemsList = s.dataOrNull()?.items.orEmpty()
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(itemsList) { ev ->
                        Card(Modifier.fillMaxWidth()) {
                            Row(
                                Modifier.fillMaxWidth().padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = ev.isCompleted,
                                    onCheckedChange = { checked ->
                                        vm.toggleEventCompleted(ev.id, checked, if (filter == "ALL") null else filter)
                                    },
                                    enabled = !s.isOffline
                                )
                                Column(Modifier.weight(1f)) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Text(ev.eventDate, style = MaterialTheme.typography.labelMedium)
                                        val hLabel = if (ev.daysUntil >= 0) "H-${ev.daysUntil}" else "Lewat"
                                        StatusPill(hLabel)
                                    }
                                    Text(ev.title, style = MaterialTheme.typography.bodyMedium)
                                    ev.estDividendPayoutIdr?.let { est ->
                                        Text(
                                            "Estimasi Diterima (${ev.ownedLots} lot): ${formatIdr(est)}",
                                            color = StatusEmerald,
                                            style = MaterialTheme.typography.bodySmall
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

@Composable
private fun AuditSubScreen(vm: MainViewModel) {
    val state by vm.audit.collectAsState()
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Audit Skor Perilaku (2026 vs 2027)", style = MaterialTheme.typography.titleMedium)
        val a = state.dataOrNull()?.summary
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Baseline 2026 — Beli: ${a?.baseline2026BuyScore ?: 78}/100 | Jual: ${a?.baseline2026SellScore ?: 51}/100")
                Text("Target 2027 — Skor Jual >= ${a?.target2027SellScore ?: 75}/100", color = StatusEmerald)
                Text("Rata-rata 2027 — Beli: ${formatOptNum(a?.currentAvgBuyScore)} | Jual: ${formatOptNum(a?.currentAvgSellScore)}")
                Text("Total Transaksi: ${a?.totalBuyTrades ?: 0} Beli, ${a?.totalSellTrades ?: 0} Jual • Override: ${a?.overrideCount ?: 0}")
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
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Diagnostics & Anti-Halusinasi", style = MaterialTheme.typography.titleMedium)
                StatusPill(h?.syncMode ?: "OFFLINE")
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { vm.loadHealth() }) { Text("Refresh Health") }
                Button(
                    onClick = { vm.triggerManualSync("ALL") },
                    enabled = !state.isOffline
                ) { Text("Sync Manual") }
            }
        }
        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("SQLite: ${h?.sqlite?.journalMode?.uppercase() ?: "—"} (${h?.sqlite?.tableCount ?: 0} tabel)")
                    Text("Sidecar idx: ${h?.sidecar?.version ?: "tidak terdeteksi"} (mock=${h?.sidecar?.mockMode ?: false})")
                    Text("Last Sync: ${h?.lastSyncAt ?: "belum ada"} (exit=${h?.lastExitCode ?: "—"})")
                }
            }
        }
        h?.recentSyncLogs?.let { logs ->
            items(logs) { log ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(10.dp)) {
                        Text("${log.tier} • ${log.ticker ?: "-"} • ${log.status} (exit ${log.exitCode ?: "-"})")
                        if (log.message.isNotBlank()) Text(log.message, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsSubScreen(vm: MainViewModel) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    val signedInEmail by vm.signedInEmail.collectAsState()

    var url by remember { mutableStateOf(vm.config.baseUrl) }
    var googleClientId by remember { mutableStateOf(vm.config.googleWebClientId) }
    var token by remember { mutableStateOf(vm.config.bearerToken) }
    var dark by remember { mutableStateOf(vm.config.darkTheme) }
    var testResult by remember { mutableStateOf<String?>(null) }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Text("Pengaturan Server & Google SSO", style = MaterialTheme.typography.titleMedium)
        }
        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Login Google SSO (Single-User)", style = MaterialTheme.typography.titleSmall)
                    if (signedInEmail != null) {
                        StatusPill("Masuk sebagai $signedInEmail", StatusEmerald)
                        OutlinedButton(onClick = {
                            vm.signOut()
                            token = ""
                            testResult = "Sesi Google SSO dihapus."
                        }) { Text("Keluar (Sign Out)") }
                    } else {
                        OutlinedTextField(
                            value = googleClientId,
                            onValueChange = { googleClientId = it },
                            label = { Text("Google Web Client ID (.apps.googleusercontent.com)") },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Button(
                            onClick = {
                                if (googleClientId.isBlank()) {
                                    testResult = "Isi Google Web Client ID terlebih dahulu."
                                    return@Button
                                }
                                scope.launch {
                                    runCatching {
                                        val credManager = androidx.credentials.CredentialManager.create(context)
                                        val googleIdOption = com.google.android.libraries.identity.googleid.GetGoogleIdOption.Builder()
                                            .setFilterByAuthorizedAccounts(false)
                                            .setServerClientId(googleClientId.trim())
                                            .build()
                                        val request = androidx.credentials.GetCredentialRequest.Builder()
                                            .addCredentialOption(googleIdOption)
                                            .build()
                                        val result = credManager.getCredential(context, request)
                                        val googleCred = com.google.android.libraries.identity.googleid.GoogleIdTokenCredential.createFrom(result.credential.data)
                                        vm.loginWithGoogleIdToken(url, googleClientId, googleCred.idToken) { msg ->
                                            testResult = msg
                                            token = vm.config.bearerToken
                                        }
                                    }.onFailure { e ->
                                        testResult = "Google Sign-In dibatalkan/gagal: ${e.localizedMessage}"
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Masuk dengan Google") }
                    }
                }
            }
        }
        item {
            OutlinedTextField(url, { url = it }, label = { Text("URL Server VPS") }, modifier = Modifier.fillMaxWidth())
        }
        item {
            OutlinedTextField(token, { token = it }, label = { Text("Bearer Token / Session JWT (Keystore)") }, modifier = Modifier.fillMaxWidth())
        }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Mode Gelap (Dark Theme)")
                Switch(checked = dark, onCheckedChange = { dark = it })
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { vm.saveSettings(url, token, dark, googleClientId) }) { Text("Simpan") }
                OutlinedButton(onClick = {
                    vm.testConnection(url, token) { testResult = it }
                }) { Text("Tes Koneksi") }
            }
        }
        testResult?.let { msg ->
            item {
                Card(Modifier.fillMaxWidth()) {
                    Text(msg, modifier = Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}
