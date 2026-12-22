package dev.fiyya.stockengine

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.PieChart
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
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
    // 4 Clear Primary Tabs: 0=Portofolio, 1=Kalender, 2=Screener, 3=Lainnya
    var selectedTab by remember { mutableIntStateOf(0) }
    var detailTicker by remember { mutableStateOf<String?>(null) }
    var tradeOverlayTicker by remember { mutableStateOf<String?>(null) }
    var showTradeOverlay by remember { mutableStateOf(false) }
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

    val inOverlay = detailTicker != null || showTradeOverlay
    val topTitle = when {
        showTradeOverlay -> "Catat Transaksi"
        detailTicker != null -> detailTicker ?: "Detail Emiten"
        selectedTab == 0 -> "Portofolio"
        selectedTab == 1 -> "Kalender Dividen"
        selectedTab == 2 -> "Screener"
        else -> "Lainnya"
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
                navigationIcon = {
                    if (inOverlay) {
                        IconButton(onClick = {
                            if (showTradeOverlay) showTradeOverlay = false else detailTicker = null
                        }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Kembali")
                        }
                    }
                },
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(topTitle, style = MaterialTheme.typography.titleLarge, maxLines = 1)
                        if (!inOverlay && selectedTab == 0) {
                            Spacer(Modifier.width(8.dp))
                            StatusPill(syncChipLabel)
                        }
                    }
                },
                actions = {
                    IconButton(onClick = { vm.refreshAll() }) {
                        Icon(Icons.Default.Refresh, contentDescription = "Muat Ulang")
                    }
                }
            )
        },
        bottomBar = {
            if (!inOverlay) {
                NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                    NavigationBarItem(
                        selected = selectedTab == 0,
                        onClick = { selectedTab = 0 },
                        icon = { Icon(Icons.Default.PieChart, contentDescription = "Portofolio") },
                        label = { Text("Portofolio", maxLines = 1) }
                    )
                    NavigationBarItem(
                        selected = selectedTab == 1,
                        onClick = {
                            selectedTab = 1
                            vm.loadCalendar("DIVIDEND")
                        },
                        icon = { Icon(Icons.Default.CalendarMonth, contentDescription = "Kalender") },
                        label = { Text("Kalender", maxLines = 1) }
                    )
                    NavigationBarItem(
                        selected = selectedTab == 2,
                        onClick = { selectedTab = 2 },
                        icon = { Icon(Icons.Default.FilterList, contentDescription = "Screener") },
                        label = { Text("Screener", maxLines = 1) }
                    )
                    NavigationBarItem(
                        selected = selectedTab == 3,
                        onClick = { selectedTab = 3 },
                        icon = { Icon(Icons.Default.MoreHoriz, contentDescription = "Lainnya") },
                        label = { Text("Lainnya", maxLines = 1) }
                    )
                }
            }
        }
    ) { padding ->
        Box(Modifier.padding(padding)) {
            when {
                showTradeOverlay -> TradeScreen(vm = vm, initialTicker = tradeOverlayTicker)
                detailTicker != null -> EmitenDetailScreen(
                    ticker = detailTicker!!,
                    vm = vm,
                    onTradeTicker = { t ->
                        tradeOverlayTicker = t
                        showTradeOverlay = true
                    }
                )
                selectedTab == 0 -> HomeScreen(
                    vm = vm,
                    onOpenEmiten = { t -> detailTicker = t },
                    onOpenTradeGate = { t ->
                        tradeOverlayTicker = t
                        showTradeOverlay = true
                    },
                    onOpenSimulator = {
                        moreSubSection = 0
                        selectedTab = 3
                    },
                    onOpenDividendCalendar = {
                        selectedTab = 1
                        vm.loadCalendar("DIVIDEND")
                    }
                )
                selectedTab == 1 -> DividendCalendarScreen(vm = vm)
                selectedTab == 2 -> ScreenerScreen(
                    vm = vm,
                    onOpenDetail = { t -> detailTicker = t }
                )
                else -> MoreScreen(
                    vm = vm,
                    initialSubSection = moreSubSection,
                    onOpenTradeGate = { t ->
                        tradeOverlayTicker = t
                        showTradeOverlay = true
                    }
                )
            }
        }
    }
}
