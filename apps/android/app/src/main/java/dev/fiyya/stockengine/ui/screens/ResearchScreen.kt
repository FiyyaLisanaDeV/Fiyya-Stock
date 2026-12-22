package dev.fiyya.stockengine.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.fiyya.stockengine.data.remote.*
import dev.fiyya.stockengine.data.repository.UiDataState
import dev.fiyya.stockengine.ui.MainViewModel
import dev.fiyya.stockengine.ui.components.*
import dev.fiyya.stockengine.ui.theme.*
import kotlinx.serialization.KSerializer
import java.util.Locale

private fun <T> decodeLensData(
    envelope: ResearchEnvelopeDto?,
    serializer: KSerializer<T>
): T? {
    val obj = envelope?.data ?: return null
    return runCatching { ApiClientFactory.json.decodeFromJsonElement(serializer, obj) }.getOrNull()
}

private fun formatCompactCap(cap: Double?): String {
    if (cap == null) return "n/a"
    return when {
        cap >= 1e12 -> String.format(Locale.US, "Rp %.1f T", cap / 1e12)
        cap >= 1e9 -> String.format(Locale.US, "Rp %.1f M", cap / 1e9)
        else -> formatIdr(cap)
    }
}

private fun formatOptMetric(v: Double?, suffix: String = ""): String {
    if (v == null) return "n/a"
    return "${String.format(Locale.US, "%.2f", v)}$suffix"
}

private fun verdictColor(label: String): Color {
    val u = label.uppercase()
    return when {
        u.contains("UNDERVALUED") || u.contains("STRONG") || u.contains("LOW") || u.contains("GOOD") || u.contains("POSITIVE") || u.contains("BUY") -> StatusEmerald
        u.contains("OVERVALUED") || u.contains("WEAK") || u.contains("HIGH") || u.contains("BAD") || u.contains("NEGATIVE") || u.contains("SELL") -> StatusRose
        u.contains("FAIR") || u.contains("MODERATE") || u.contains("NEUTRAL") || u.contains("HOLD") -> StatusAmber
        else -> StatusIndigo
    }
}

@Composable
fun ResearchScreen(
    ticker: String,
    vm: MainViewModel,
    onTradeTicker: (String) -> Unit
) {
    val upperTicker = remember(ticker) { ticker.trim().uppercase() }
    val lensesMap by vm.researchLenses.collectAsState()
    val localDetailState by vm.selectedDetail.collectAsState()

    var activeTab by remember(upperTicker) { mutableIntStateOf(0) }
    var activeLensSub by remember(upperTicker) { mutableStateOf("valuation") }
    var showVerifiedDialog by remember { mutableStateOf(false) }

    LaunchedEffect(upperTicker) {
        vm.loadResearchLens(upperTicker, "brief")
        vm.loadEmitenDetail(upperTicker)
    }

    LaunchedEffect(upperTicker, activeTab, activeLensSub) {
        when (activeTab) {
            1 -> vm.loadResearchLens(upperTicker, "fundamental")
            2 -> vm.loadResearchLens(upperTicker, activeLensSub)
            3 -> {
                vm.loadResearchLens(upperTicker, "sentiment")
                vm.loadResearchLens(upperTicker, "news")
            }
        }
    }

    val briefState = lensesMap["$upperTicker:brief"] ?: UiDataState.Loading
    val briefEnvelope = briefState.dataOrNull()
    val briefData = remember(briefEnvelope) { decodeLensData(briefEnvelope, ResearchBriefData.serializer()) }
    val localDetail = localDetailState.dataOrNull()

    val displayName = briefData?.name?.ifBlank { null }
        ?: briefData?.quote?.name?.ifBlank { null }
        ?: localDetail?.emiten?.name
        ?: "Emiten $upperTicker"
    val sectorLabel = listOfNotNull(
        briefData?.fundamentals?.sector?.takeIf { it.isNotBlank() },
        briefData?.fundamentals?.industry?.takeIf { it.isNotBlank() }
    ).joinToString(" • ").ifBlank { localDetail?.emiten?.sector ?: "IDX" }

    val displayPrice = briefData?.quote?.price
        ?: briefData?.fundamentals?.price
        ?: localDetail?.price
    val changeVal = briefData?.quote?.change
    val changePct = briefData?.quote?.changePct
    val inPortfolio = briefEnvelope?.inPortfolio == true || (localDetail?.position?.totalLots ?: 0L) > 0L
    val ownedLots = briefEnvelope?.ownedLots?.takeIf { it > 0 } ?: (localDetail?.position?.totalLots ?: 0L)

    val tabs = listOf("Brief", "Fundamental", "Lenses", "Berita", "Tesis & Teknikal")

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (briefState is UiDataState.OfflineStale) {
            item { StaleOfflineBanner(briefState.fetchedAtEpochMs) }
        }

        // Persistent Midori-style Ticker Header
        item {
            CockpitCard {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top
                ) {
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(upperTicker, style = MaterialTheme.typography.headlineSmall)
                            if (inPortfolio) {
                                StatusPill("Dimiliki: $ownedLots lot", StatusEmerald)
                            }
                        }
                        Spacer(Modifier.height(2.dp))
                        Text(
                            displayName,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            sectorLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            displayPrice?.let { formatIdr(it) } ?: "n/a",
                            style = MaterialTheme.typography.titleLarge
                        )
                        if (changePct != null) {
                            val pos = changePct >= 0.0
                            val arrow = if (pos) "▲" else "▼"
                            val chgColor = if (pos) StatusEmerald else StatusRose
                            val chgText = buildString {
                                append("$arrow ")
                                if (changeVal != null) append("${String.format(Locale.US, "%+.0f", changeVal)} ")
                                append("(${String.format(Locale.US, "%+.2f%%", changePct)})")
                            }
                            Text(chgText, style = MaterialTheme.typography.labelMedium, color = chgColor)
                        }
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { onTradeTicker(upperTicker) },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("+ Beli / Jual", maxLines = 1)
                    }
                    if (!inPortfolio) {
                        OutlinedButton(
                            onClick = { vm.addWatchlist(upperTicker) },
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.BookmarkAdd, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Watchlist", maxLines = 1)
                        }
                    }
                    IconButton(
                        onClick = {
                            val lensToRefresh = when (activeTab) {
                                0 -> "brief"
                                1 -> "fundamental"
                                2 -> activeLensSub
                                3 -> "news"
                                else -> "brief"
                            }
                            vm.loadResearchLens(upperTicker, lensToRefresh, forceRefresh = true)
                            if (activeTab == 3) vm.loadResearchLens(upperTicker, "sentiment", forceRefresh = true)
                            if (activeTab == 4) vm.loadEmitenDetail(upperTicker)
                        }
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = "Segarkan")
                    }
                }
            }
        }

        // Clean ScrollableTabRow (never wraps)
        item {
            ScrollableTabRow(
                selectedTabIndex = activeTab,
                edgePadding = 0.dp,
                containerColor = MaterialTheme.colorScheme.background
            ) {
                tabs.forEachIndexed { idx, title ->
                    Tab(
                        selected = activeTab == idx,
                        onClick = { activeTab = idx },
                        text = { Text(title, maxLines = 1, softWrap = false) }
                    )
                }
            }
        }

        when (activeTab) {
            0 -> item {
                BriefTabContent(
                    state = briefState,
                    brief = briefData,
                    envelope = briefEnvelope,
                    onRetry = { vm.loadResearchLens(upperTicker, "brief", forceRefresh = true) }
                )
            }
            1 -> item {
                val fundState = lensesMap["$upperTicker:fundamental"] ?: UiDataState.Loading
                val fundEnv = fundState.dataOrNull()
                val fundData = remember(fundEnv, briefData) {
                    decodeLensData(fundEnv, ResearchFundamentalsData.serializer())
                        ?: briefData?.fundamentals
                }
                FundamentalTabContent(
                    fundState = fundState,
                    fundData = fundData,
                    localDetail = localDetail,
                    onOpenVerified = { showVerifiedDialog = true },
                    onRetry = { vm.loadResearchLens(upperTicker, "fundamental", forceRefresh = true) }
                )
            }
            2 -> item {
                LensesTabContent(
                    ticker = upperTicker,
                    activeLens = activeLensSub,
                    onSelectLens = { activeLensSub = it },
                    lensState = lensesMap["$upperTicker:$activeLensSub"] ?: UiDataState.Loading,
                    onRetry = { vm.loadResearchLens(upperTicker, activeLensSub, forceRefresh = true) }
                )
            }
            3 -> item {
                NewsSentimentTabContent(
                    sentimentState = lensesMap["$upperTicker:sentiment"] ?: UiDataState.Loading,
                    newsState = lensesMap["$upperTicker:news"] ?: UiDataState.Loading,
                    onRetry = {
                        vm.loadResearchLens(upperTicker, "sentiment", forceRefresh = true)
                        vm.loadResearchLens(upperTicker, "news", forceRefresh = true)
                    }
                )
            }
            4 -> item {
                LocalThesisAndTechTabContent(
                    ticker = upperTicker,
                    detailState = localDetailState,
                    onAddWatchlist = { vm.addWatchlist(upperTicker) },
                    onRetry = { vm.loadEmitenDetail(upperTicker) }
                )
            }
        }
    }

    if (showVerifiedDialog) {
        val isBank = localDetail?.emiten?.isBank
            ?: (briefData?.fundamentals?.industry?.contains("Bank", ignoreCase = true) == true)
        VerifiedInputDialog(
            ticker = upperTicker,
            isBank = isBank,
            onDismiss = { showVerifiedDialog = false },
            onSave = { req ->
                vm.submitVerified(req)
                showVerifiedDialog = false
            }
        )
    }
}

@Composable
private fun BriefTabContent(
    state: UiDataState<ResearchEnvelopeDto>,
    brief: ResearchBriefData?,
    envelope: ResearchEnvelopeDto?,
    onRetry: () -> Unit
) {
    val uriHandler = LocalUriHandler.current
    when (state) {
        is UiDataState.Loading -> Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SkeletonBlock(120)
            SkeletonBlock(160)
            SkeletonBlock(140)
        }
        is UiDataState.Error -> ErrorRetryCard(state.message, onRetry = onRetry)
        is UiDataState.OfflineEmpty -> ErrorRetryCard(state.message, onRetry = onRetry)
        is UiDataState.Unauthorized -> SkeletonBlock(120)
        is UiDataState.Online, is UiDataState.OfflineStale -> {
            if (brief == null) {
                ErrorRetryCard(
                    envelope?.warnings?.firstOrNull() ?: "Data Brief belum tersedia untuk emiten ini.",
                    onRetry = onRetry
                )
                return
            }

            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                // 1. Verdict Card
                brief.fundamentals?.verdict?.let { v ->
                    CockpitCard {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Verdict Riset", style = MaterialTheme.typography.titleMedium)
                            val scoreStr = v.score?.let { " (${String.format(Locale.US, "%.0f", it)})" } ?: ""
                            StatusPill("${v.label.uppercase()}$scoreStr", verdictColor(v.label))
                        }
                        if (v.reasons.isNotEmpty()) {
                            v.reasons.forEach { reason ->
                                Text(
                                    "• $reason",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                // 2. Analyst Consensus Target Range Card
                brief.fundamentals?.analyst?.let { a ->
                    if (a.targetMean != null || a.recommendation != null) {
                        val currentPrice = brief.quote?.price ?: brief.fundamentals.price
                        val upsidePct = if (currentPrice != null && currentPrice > 0.0 && a.targetMean != null) {
                            ((a.targetMean - currentPrice) / currentPrice) * 100.0
                        } else null

                        CockpitCard {
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Konsensus Analis", style = MaterialTheme.typography.titleMedium)
                                a.recommendation?.let { rec ->
                                    StatusPill(rec.uppercase(), verdictColor(rec))
                                }
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                MetricCell(
                                    "Target Rata-Rata",
                                    a.targetMean?.let { formatIdr(it) } ?: "n/a",
                                    Modifier.weight(1f)
                                )
                                MetricCell(
                                    "Potensi Upside",
                                    upsidePct?.let { String.format(Locale.US, "%+.1f%%", it) } ?: "n/a",
                                    Modifier.weight(1f),
                                    valueColor = when {
                                        upsidePct == null -> MaterialTheme.colorScheme.onSurface
                                        upsidePct >= 0.0 -> StatusEmerald
                                        else -> StatusRose
                                    }
                                )
                                MetricCell(
                                    "Analis",
                                    a.analysts?.toString() ?: "n/a",
                                    Modifier.weight(0.7f)
                                )
                            }
                            if (a.targetLow != null && a.targetHigh != null && a.targetHigh > a.targetLow) {
                                TargetRangeBar(
                                    low = a.targetLow,
                                    high = a.targetHigh,
                                    mean = a.targetMean,
                                    current = currentPrice
                                )
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("Low ${formatIdr(a.targetLow)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text("High ${formatIdr(a.targetHigh)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }

                // 3. Key Metrics 2x3 Grid
                val f = brief.fundamentals
                CockpitCard {
                    Text("Ringkasan Metrik Utama", style = MaterialTheme.typography.titleMedium)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        MetricCell("PER (TTM)", formatOptMetric(f?.valuation?.peTrailing, "x"), Modifier.weight(1f))
                        MetricCell("PBV", formatOptMetric(f?.valuation?.priceToBook, "x"), Modifier.weight(1f))
                        MetricCell("ROE", formatOptMetric(f?.profitability?.roe, "%"), Modifier.weight(1f))
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        MetricCell(
                            "Div Yield",
                            formatOptMetric(f?.dividend?.yieldPct, "%"),
                            Modifier.weight(1f),
                            valueColor = StatusEmerald
                        )
                        MetricCell("DER", formatOptMetric(f?.health?.debtToEquity, "x"), Modifier.weight(1f))
                        MetricCell("Market Cap", formatCompactCap(brief.quote?.marketCap ?: f?.marketCap), Modifier.weight(1f))
                    }
                }

                // 4. Key Points
                if (brief.keyPoints.isNotEmpty()) {
                    CockpitCard {
                        Text("Poin Penting", style = MaterialTheme.typography.titleMedium)
                        brief.keyPoints.forEach { pt ->
                            Text("• $pt", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }

                // 5. Headlines preview
                val headlines = brief.news?.headlines.orEmpty().take(3)
                if (headlines.isNotEmpty()) {
                    CockpitCard {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("Berita Terbaru", style = MaterialTheme.typography.titleMedium)
                            brief.news?.sentiment?.let { sent ->
                                StatusPill(sent.uppercase(), verdictColor(sent))
                            }
                        }
                        headlines.forEachIndexed { idx, item ->
                            if (idx > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            NewsHeadlineRow(item) {
                                if (item.url.isNotBlank()) runCatching { uriHandler.openUri(item.url) }
                            }
                        }
                    }
                }

                // Provenance Footer
                if (envelope != null) {
                    val cacheTag = if (envelope.cached) "cache" else "live"
                    Text(
                        "Sumber: ${envelope.provider} ($cacheTag) • ${envelope.fetchedAt.take(19).replace('T', ' ')} UTC",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun TargetRangeBar(low: Double, high: Double, mean: Double?, current: Double?) {
    val trackColor = MaterialTheme.colorScheme.outlineVariant
    val meanColor = StatusEmerald
    val currentColor = MaterialTheme.colorScheme.primary

    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(22.dp)
    ) {
        val y = size.height / 2f
        val pad = 10f
        val span = (size.width - pad * 2).coerceAtLeast(1f)
        drawLine(
            color = trackColor,
            start = Offset(pad, y),
            end = Offset(size.width - pad, y),
            strokeWidth = 8f,
            cap = StrokeCap.Round
        )
        fun xOf(v: Double): Float {
            val ratio = ((v - low) / (high - low)).coerceIn(0.0, 1.0).toFloat()
            return pad + ratio * span
        }
        if (mean != null) {
            drawCircle(color = meanColor, radius = 8f, center = Offset(xOf(mean), y))
        }
        if (current != null) {
            drawCircle(color = currentColor, radius = 9f, center = Offset(xOf(current), y))
        }
    }
}

@Composable
private fun FundamentalTabContent(
    fundState: UiDataState<ResearchEnvelopeDto>,
    fundData: ResearchFundamentalsData?,
    localDetail: EmitenDetailResponse?,
    onOpenVerified: () -> Unit,
    onRetry: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (fundState is UiDataState.Loading && fundData == null) {
            SkeletonBlock(200)
            return
        }
        if (fundData == null) {
            ErrorRetryCard("Data fundamental belum tersedia.", onRetry = onRetry)
            return
        }

        // Action bar for Two-Layer Truth
        CockpitCard {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Two-Layer Truth", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "Data otomatis di bawah dapat diverifikasi dari LK IDX resmi.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                OutlinedButton(onClick = onOpenVerified, shape = RoundedCornerShape(10.dp)) {
                    Text("Input IDX", maxLines = 1)
                }
            }
        }

        MetricTableCard(
            title = "Valuasi",
            rows = listOf(
                "PER (Trailing)" to formatOptMetric(fundData.valuation?.peTrailing, "x"),
                "PER (Forward)" to formatOptMetric(fundData.valuation?.peForward, "x"),
                "PEG Ratio" to formatOptMetric(fundData.valuation?.peg, "x"),
                "PBV (Price/Book)" to formatOptMetric(fundData.valuation?.priceToBook, "x"),
                "Price / Sales" to formatOptMetric(fundData.valuation?.priceToSales, "x"),
                "EV / EBITDA" to formatOptMetric(fundData.valuation?.evToEbitda, "x"),
                "EV / Revenue" to formatOptMetric(fundData.valuation?.evToRevenue, "x")
            )
        )

        MetricTableCard(
            title = "Profitabilitas",
            rows = listOf(
                "ROE" to formatOptMetric(fundData.profitability?.roe, "%"),
                "ROA" to formatOptMetric(fundData.profitability?.roa, "%"),
                "Gross Margin" to formatOptMetric(fundData.profitability?.grossMargin, "%"),
                "Operating Margin" to formatOptMetric(fundData.profitability?.operatingMargin, "%"),
                "Net Profit Margin" to formatOptMetric(fundData.profitability?.netMargin, "%"),
                "EBITDA Margin" to formatOptMetric(fundData.profitability?.ebitdaMargin, "%")
            )
        )

        MetricTableCard(
            title = "Kesehatan Neraca & Dividen",
            rows = listOf(
                "Debt to Equity (DER)" to formatOptMetric(fundData.health?.debtToEquity, "x"),
                "Current Ratio" to formatOptMetric(fundData.health?.currentRatio, "x"),
                "Quick Ratio" to formatOptMetric(fundData.health?.quickRatio, "x"),
                "Dividend Yield" to formatOptMetric(fundData.dividend?.yieldPct, "%"),
                "Payout Ratio" to formatOptMetric(fundData.dividend?.payoutRatio, "%"),
                "Annual DPS" to (fundData.dividend?.annualRate?.let { formatIdr(it) } ?: "n/a")
            )
        )

        MetricTableCard(
            title = "Pertumbuhan & Per-Saham",
            rows = listOf(
                "Revenue Growth (YoY)" to formatOptMetric(fundData.growth?.revenueGrowth, "%"),
                "Earnings Growth (YoY)" to formatOptMetric(fundData.growth?.earningsGrowth, "%"),
                "Revenue CAGR 5Y" to formatOptMetric(fundData.growth?.revenueCagr5y, "%"),
                "EPS Growth 3Y" to formatOptMetric(fundData.growth?.epsGrowth3y, "%"),
                "EPS (TTM)" to (fundData.perShare?.epsTtm?.let { formatIdr(it) } ?: "n/a"),
                "Book Value / Share" to (fundData.perShare?.bookValue?.let { formatIdr(it) } ?: "n/a")
            )
        )

        if (localDetail != null && localDetail.financialHistory.isNotEmpty()) {
            CockpitCard {
                Text("Tren 5 Tahun (Local DB): Laba vs Arus Kas", style = MaterialTheme.typography.titleMedium)
                FinancialBarChart(localDetail.financialHistory)
            }
        }
    }
}

@Composable
private fun MetricTableCard(title: String, rows: List<Pair<String, String>>) {
    CockpitCard {
        Text(title, style = MaterialTheme.typography.titleMedium)
        rows.forEachIndexed { idx, (label, value) ->
            if (idx > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    value,
                    style = MaterialTheme.typography.titleSmall,
                    color = if (value == "n/a") MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}

@Composable
private fun LensesTabContent(
    ticker: String,
    activeLens: String,
    onSelectLens: (String) -> Unit,
    lensState: UiDataState<ResearchEnvelopeDto>,
    onRetry: () -> Unit
) {
    val lensOptions = listOf(
        "valuation" to "Valuation",
        "growth" to "Growth",
        "risk" to "Risk",
        "insights" to "Insights"
    )
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            lensOptions.forEach { (key, label) ->
                FilterChip(
                    selected = activeLens == key,
                    onClick = { onSelectLens(key) },
                    label = { Text(label, maxLines = 1, softWrap = false) }
                )
            }
        }

        when (lensState) {
            is UiDataState.Loading -> SkeletonBlock(180)
            is UiDataState.Error -> ErrorRetryCard(lensState.message, onRetry = onRetry)
            is UiDataState.OfflineEmpty -> ErrorRetryCard(lensState.message, onRetry = onRetry)
            is UiDataState.Unauthorized -> SkeletonBlock(120)
            is UiDataState.Online, is UiDataState.OfflineStale -> {
                val env = lensState.dataOrNull()
                when (activeLens) {
                    "valuation" -> {
                        val d = decodeLensData(env, ResearchValuationLens.serializer())
                        if (d == null) {
                            ErrorRetryCard("Data Valuation $ticker tidak tersedia.", onRetry)
                        } else {
                            ReadingSummaryCard("Skor Valuasi", d.reading)
                            MetricTableCard(
                                "Metrik Valuasi",
                                listOf(
                                    "PER Trailing" to formatOptMetric(d.peTrailing, "x"),
                                    "PER Forward" to formatOptMetric(d.peForward, "x"),
                                    "PEG" to formatOptMetric(d.peg, "x"),
                                    "PBV" to formatOptMetric(d.priceToBook, "x"),
                                    "EV / EBITDA" to formatOptMetric(d.evToEbitda, "x")
                                )
                            )
                        }
                    }
                    "growth" -> {
                        val d = decodeLensData(env, ResearchGrowthLens.serializer())
                        if (d == null) {
                            ErrorRetryCard("Data Growth $ticker tidak tersedia.", onRetry)
                        } else {
                            ReadingSummaryCard("Skor Pertumbuhan", d.reading)
                            MetricTableCard(
                                "Metrik Pertumbuhan",
                                listOf(
                                    "Revenue Growth" to formatOptMetric(d.revenueGrowthPct, "%"),
                                    "Earnings Growth" to formatOptMetric(d.earningsGrowthPct, "%"),
                                    "Revenue CAGR 5Y" to formatOptMetric(d.revenueCagr5yPct, "%"),
                                    "EPS Growth 3Y" to formatOptMetric(d.epsGrowth3yPct, "%"),
                                    "EPS (TTM)" to (d.epsTtm?.let { formatIdr(it) } ?: "n/a")
                                )
                            )
                        }
                    }
                    "risk" -> {
                        val d = decodeLensData(env, ResearchRiskLens.serializer())
                        if (d == null) {
                            ErrorRetryCard("Data Risk $ticker tidak tersedia.", onRetry)
                        } else {
                            ReadingSummaryCard("Skor Risiko Neraca", d.reading)
                            MetricTableCard(
                                "Metrik Risiko",
                                listOf(
                                    "Debt to Equity (DER)" to formatOptMetric(d.debtToEquity, "x"),
                                    "Current Ratio" to formatOptMetric(d.currentRatio, "x"),
                                    "Quick Ratio" to formatOptMetric(d.quickRatio, "x"),
                                    "Net Margin" to formatOptMetric(d.netMarginPct, "%"),
                                    "EPS (TTM)" to (d.epsTtm?.let { formatIdr(it) } ?: "n/a")
                                )
                            )
                        }
                    }
                    "insights" -> {
                        val d = decodeLensData(env, ResearchInsightsLens.serializer())
                        if (d == null) {
                            ErrorRetryCard("Data Insights $ticker tidak tersedia.", onRetry)
                        } else {
                            CockpitCard {
                                Text("Ringkasan Peer Insights", style = MaterialTheme.typography.titleMedium)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    StatusPill("Good: ${d.good}", StatusEmerald)
                                    StatusPill("Bad: ${d.bad}", StatusRose)
                                    StatusPill("Neutral: ${d.neutral}", StatusAmber)
                                }
                                if (d.peers.isNotEmpty()) {
                                    Text(
                                        "Peers: ${d.peers.joinToString(", ")}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            d.insights.forEach { ins ->
                                val col = verdictColor(ins.status)
                                CockpitCard {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            "${ins.category} • ${ins.name}",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.weight(1f)
                                        )
                                        StatusPill(ins.status.uppercase(), col)
                                    }
                                    Text(
                                        ins.shortStatement.ifBlank { ins.statement },
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                    if (ins.value != null || ins.benchmarkValue != null) {
                                        Text(
                                            "Nilai: ${formatOptMetric(ins.value)}  •  Peer Benchmark: ${formatOptMetric(ins.benchmarkValue)}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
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
private fun ReadingSummaryCard(title: String, reading: ResearchReadingData?) {
    if (reading == null) return
    CockpitCard {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            val scoreStr = reading.score?.let { " (${String.format(Locale.US, "%.0f", it)})" } ?: ""
            StatusPill("${reading.label.uppercase()}$scoreStr", verdictColor(reading.label))
        }
        reading.rules.forEach { rule ->
            Text("• $rule", style = MaterialTheme.typography.bodySmall)
        }
        reading.notes.forEach { note ->
            Text(note, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun NewsSentimentTabContent(
    sentimentState: UiDataState<ResearchEnvelopeDto>,
    newsState: UiDataState<ResearchEnvelopeDto>,
    onRetry: () -> Unit
) {
    val uriHandler = LocalUriHandler.current
    val sentData = remember(sentimentState) { decodeLensData(sentimentState.dataOrNull(), ResearchSentimentLens.serializer()) }
    val newsData = remember(newsState) { decodeLensData(newsState.dataOrNull(), ResearchNewsLens.serializer()) }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (sentimentState is UiDataState.Loading && newsState is UiDataState.Loading) {
            SkeletonBlock(120)
            SkeletonBlock(180)
            return
        }

        if (sentData != null) {
            CockpitCard {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Sentimen Berita", style = MaterialTheme.typography.titleMedium)
                    val scoreStr = sentData.score?.let { " (${String.format(Locale.US, "%+.2f", it)})" } ?: ""
                    StatusPill("${sentData.label.uppercase()}$scoreStr", verdictColor(sentData.label))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatusPill("Positif: ${sentData.positive}", StatusEmerald)
                    StatusPill("Netral: ${sentData.neutral}", StatusAmber)
                    StatusPill("Negatif: ${sentData.negative}", StatusRose)
                }
                if (sentData.topPositiveTerms.isNotEmpty()) {
                    Text(
                        "Kata positif: ${sentData.topPositiveTerms.joinToString(", ")}",
                        style = MaterialTheme.typography.labelSmall,
                        color = StatusEmerald
                    )
                }
                if (sentData.topNegativeTerms.isNotEmpty()) {
                    Text(
                        "Kata negatif: ${sentData.topNegativeTerms.joinToString(", ")}",
                        style = MaterialTheme.typography.labelSmall,
                        color = StatusRose
                    )
                }
            }
        }

        val itemsList = newsData?.items?.takeIf { it.isNotEmpty() } ?: sentData?.headlines.orEmpty()
        if (itemsList.isEmpty()) {
            if (newsState is UiDataState.Error) {
                ErrorRetryCard(newsState.message, onRetry = onRetry)
            } else {
                CockpitCard {
                    Text("Belum ada berita emiten terbaru yang cocok.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        } else {
            CockpitCard {
                Text("Berita & Headline (${itemsList.size})", style = MaterialTheme.typography.titleMedium)
                itemsList.forEachIndexed { idx, item ->
                    if (idx > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    NewsHeadlineRow(item) {
                        if (item.url.isNotBlank()) runCatching { uriHandler.openUri(item.url) }
                    }
                }
            }
        }
    }
}

@Composable
private fun NewsHeadlineRow(item: ResearchNewsItem, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(
                listOfNotNull(item.source.takeIf { it.isNotBlank() }, item.published.take(16).takeIf { it.isNotBlank() }).joinToString(" • "),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f)
            )
            if (!item.sentiment.isNullOrBlank()) {
                StatusPill(item.sentiment.uppercase(), verdictColor(item.sentiment))
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            Text(
                item.title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(6.dp))
            Icon(
                Icons.AutoMirrored.Filled.OpenInNew,
                contentDescription = "Buka berita",
                modifier = Modifier.size(16.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun LocalThesisAndTechTabContent(
    ticker: String,
    detailState: UiDataState<EmitenDetailResponse>,
    onAddWatchlist: () -> Unit,
    onRetry: () -> Unit
) {
    when (detailState) {
        is UiDataState.Loading -> SkeletonBlock(180)
        is UiDataState.Online, is UiDataState.OfflineStale -> {
            val d = detailState.dataOrNull()
            if (d == null) {
                ErrorRetryCard("Detail lokal tidak tersedia.", onRetry)
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    ThesisSubTab(d)
                    TechnicalEmaMaSubTab(d)
                    MacroSpreadSubTab(d)
                    SeasonalitySubTab(d)
                }
            }
        }
        else -> {
            CockpitCard {
                Text("Belum Ada di Database Portofolio Lokal", style = MaterialTheme.typography.titleMedium)
                Text(
                    "$ticker belum terdaftar di Watchlist/Portofolio lokal Anda. Tambahkan ke Watchlist agar server mulai melacak tesis, OHLCV 200 hari, dan EMA/MA secara otomatis.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Button(onClick = onAddWatchlist, shape = RoundedCornerShape(10.dp)) {
                    Text("+ Tambah $ticker ke Watchlist")
                }
            }
        }
    }
}
