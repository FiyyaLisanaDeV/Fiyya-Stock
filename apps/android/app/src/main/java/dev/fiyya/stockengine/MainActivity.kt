package dev.fiyya.stockengine

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Assessment
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Refresh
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
            val isLoggedIn by vm.isLoggedIn.collectAsState()
            StockEngineTheme(darkTheme = dark) {
                if (!isLoggedIn) {
                    LoginScreen(vm)
                } else {
                    StockEngineApp(vm)
                }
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
        else -> health.dataOrNull()?.syncMode ?: "LIVE"
    }

    val showingDetail = selectedTab == 1 && selectedTicker != null
    val topTitle = when {
        showingDetail -> selectedTicker ?: "Detail Emiten"
        selectedTab == 0 -> "Stock Engine 2027"
        selectedTab == 1 -> "Daftar Emiten"
        selectedTab == 2 -> "Screener"
        selectedTab == 3 -> "Trade & Alokasi"
        else -> "Lainnya"
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
                navigationIcon = {
                    if (showingDetail) {
                        IconButton(onClick = { selectedTicker = null }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Kembali")
                        }
                    }
                },
                title = { Text(topTitle, style = MaterialTheme.typography.titleLarge, maxLines = 1) },
                actions = {
                    IconButton(onClick = { vm.refreshAll() }) {
                        Icon(Icons.Default.Refresh, contentDescription = "Muat Ulang")
                    }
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
                FloatingActionButton(
                    onClick = {
                        tradeTicker = selectedTicker
                        selectedTab = 3
                    },
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                ) {
                    Icon(Icons.Default.Add, contentDescription = "Transaksi")
                }
            }
        },
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                NavigationBarItem(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    icon = { Icon(Icons.Default.Home, contentDescription = "Beranda") },
                    label = { Text("Beranda", maxLines = 1) }
                )
                NavigationBarItem(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    icon = { Icon(Icons.Default.Assessment, contentDescription = "Emiten") },
                    label = { Text("Emiten", maxLines = 1) }
                )
                NavigationBarItem(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    icon = { Icon(Icons.Default.Search, contentDescription = "Screener") },
                    label = { Text("Screener", maxLines = 1) }
                )
                NavigationBarItem(
                    selected = selectedTab == 3,
                    onClick = { selectedTab = 3 },
                    icon = { Icon(Icons.Default.SwapHoriz, contentDescription = "Trade") },
                    label = { Text("Trade", maxLines = 1) }
                )
                NavigationBarItem(
                    selected = selectedTab == 4,
                    onClick = { selectedTab = 4 },
                    icon = { Icon(Icons.Default.MoreHoriz, contentDescription = "Lainnya") },
                    label = { Text("Lainnya", maxLines = 1) }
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
