package dev.fiyya.stockengine

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Assessment
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.fiyya.stockengine.ui.MainViewModel
import dev.fiyya.stockengine.ui.components.StatusPill
import dev.fiyya.stockengine.ui.screens.*
import dev.fiyya.stockengine.ui.theme.StockEngineTheme
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val vm: MainViewModel = viewModel()
            val dark by vm.darkTheme.collectAsState()
            StockEngineTheme(darkTheme = dark) {
                StockEngineApp(vm)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StockEngineApp(vm: MainViewModel) {
    var selectedTab by remember { mutableIntStateOf(0) }
    var selectedTicker by remember { mutableStateOf<String?>(null) }
    var tradeTicker by remember { mutableStateOf<String?>(null) }
    var moreSubSection by remember { mutableIntStateOf(0) }

    val health by vm.health.collectAsState()
    val toast by vm.toastMessage.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }

    // Initial load + 60s health polling while active
    LaunchedEffect(Unit) {
        vm.refreshAll()
        while (true) {
            delay(60_000)
            vm.loadHealth()
        }
    }

    LaunchedEffect(toast) {
        toast?.let {
            snackbarHostState.showSnackbar(it)
            vm.clearToast()
        }
    }

    val syncChipLabel = when {
        health.isOffline -> "OFFLINE"
        else -> health.dataOrNull()?.syncMode ?: "STALE"
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text("Stock Engine 2027") },
                actions = {
                    TextButton(onClick = {
                        moreSubSection = 2
                        selectedTab = 4
                    }) {
                        StatusPill(syncChipLabel)
                    }
                }
            )
        },
        floatingActionButton = {
            if ((selectedTab == 0 || selectedTab == 1) && !health.isOffline) {
                FloatingActionButton(onClick = {
                    tradeTicker = selectedTicker
                    selectedTab = 3
                }) {
                    Icon(Icons.Default.Add, contentDescription = "Transaksi")
                }
            }
        },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    icon = { Icon(Icons.Default.Home, contentDescription = "Beranda") },
                    label = { Text("Beranda") }
                )
                NavigationBarItem(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    icon = { Icon(Icons.Default.Assessment, contentDescription = "Emiten") },
                    label = { Text("Emiten") }
                )
                NavigationBarItem(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    icon = { Icon(Icons.Default.Search, contentDescription = "Screener") },
                    label = { Text("Screener") }
                )
                NavigationBarItem(
                    selected = selectedTab == 3,
                    onClick = { selectedTab = 3 },
                    icon = { Icon(Icons.Default.SwapHoriz, contentDescription = "Trade") },
                    label = { Text("Trade") }
                )
                NavigationBarItem(
                    selected = selectedTab == 4,
                    onClick = { selectedTab = 4 },
                    icon = { Icon(Icons.Default.MoreHoriz, contentDescription = "Lainnya") },
                    label = { Text("Lainnya") }
                )
            }
        }
    ) { padding ->
        Box(Modifier.padding(padding)) {
            when (selectedTab) {
                0 -> HomeScreen(
                    vm = vm,
                    onOpenEmiten = { t ->
                        selectedTicker = t
                        selectedTab = 1
                    },
                    onOpenTrade = { t ->
                        tradeTicker = t
                        selectedTab = 3
                    },
                    onOpenDividendCalendar = {
                        moreSubSection = 0
                        vm.loadCalendar("DIVIDEND")
                        selectedTab = 4
                    },
                    onOpenAudit = {
                        moreSubSection = 1
                        selectedTab = 4
                    },
                    onOpenSettings = {
                        moreSubSection = 3
                        selectedTab = 4
                    }
                )
                1 -> {
                    val t = selectedTicker
                    if (t == null) {
                        EmitenListScreen(vm = vm, onSelectTicker = { selectedTicker = it })
                    } else {
                        EmitenDetailScreen(
                            ticker = t,
                            vm = vm,
                            onTradeTicker = { ticker ->
                                tradeTicker = ticker
                                selectedTab = 3
                            }
                        )
                    }
                }
                2 -> ScreenerScreen(
                    vm = vm,
                    onOpenDetail = { t ->
                        selectedTicker = t
                        selectedTab = 1
                    }
                )
                3 -> TradeScreen(vm = vm, initialTicker = tradeTicker)
                4 -> MoreScreen(vm = vm, initialSubSection = moreSubSection)
            }
        }
    }
}
