package dev.fiyya.stockengine.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.fiyya.stockengine.data.remote.FinancialSnapshotDto
import dev.fiyya.stockengine.data.remote.OhlcvDto
import dev.fiyya.stockengine.data.remote.SeasonalityStatDto
import dev.fiyya.stockengine.ui.theme.StatusAmber
import dev.fiyya.stockengine.ui.theme.StatusEmerald
import dev.fiyya.stockengine.ui.theme.StatusIndigo
import dev.fiyya.stockengine.ui.theme.StatusRose
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

fun formatIdr(amount: Double): String {
    val nf = NumberFormat.getNumberInstance(Locale("id", "ID"))
    nf.maximumFractionDigits = 0
    return "Rp${nf.format(amount)}"
}

fun formatCompactIdr(amount: Double): String {
    val abs = kotlin.math.abs(amount)
    val sign = if (amount < 0) "-" else ""
    return when {
        abs >= 1_000_000_000.0 -> "${sign}Rp${String.format(Locale("id", "ID"), "%.1fM", abs / 1_000_000_000.0)}"
        abs >= 1_000_000.0 -> "${sign}Rp${String.format(Locale("id", "ID"), "%.2fjt", abs / 1_000_000.0)}"
        else -> formatIdr(amount)
    }
}

fun formatOptNum(value: Double?, suffix: String = ""): String {
    if (value == null || !value.isFinite()) return "—"
    return String.format(Locale.US, "%.2f%s", value, suffix)
}

fun formatEpoch(epochMs: Long): String {
    val sdf = SimpleDateFormat("dd MMM HH:mm", Locale("id", "ID"))
    return sdf.format(Date(epochMs))
}

fun statusColor(status: String): Color = when (status.uppercase()) {
    "ON_THESIS", "STRONG", "LIVE", "ALIGNED", "RISK_ON", "CORE" -> StatusEmerald
    "WATCH", "STALE", "GOOD", "WEAK", "NEUTRAL", "WARNING", "MOCK", "WATCHLIST" -> StatusAmber
    "BROKEN", "SPECULATIVE", "BLOCKED", "RISK_OFF", "OFFLINE" -> StatusRose
    "NON_FUNDAMENTAL_DRAWDOWN", "INDIGO" -> StatusIndigo
    else -> StatusAmber
}

@Composable
fun CockpitCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val shape = RoundedCornerShape(16.dp)
    val cardMod = if (onClick != null) modifier.clickable(onClick = onClick) else modifier
    Surface(
        modifier = cardMod.fillMaxWidth(),
        shape = shape,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        tonalElevation = 0.dp
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            content = content
        )
    }
}

@Composable
fun StatusPill(label: String, color: Color = statusColor(label), modifier: Modifier = Modifier) {
    Surface(
        color = color.copy(alpha = 0.14f),
        shape = RoundedCornerShape(999.dp),
        modifier = modifier
    ) {
        Text(
            text = label,
            color = color,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
        )
    }
}

@Composable
fun MetricCell(label: String, value: String, modifier: Modifier = Modifier, valueColor: Color = MaterialTheme.colorScheme.onSurface) {
    Column(modifier = modifier) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        Spacer(Modifier.height(2.dp))
        Text(value, style = MaterialTheme.typography.titleSmall, color = valueColor, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun SkeletonBlock(heightDp: Int = 92) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(heightDp.dp)
            .background(
                MaterialTheme.colorScheme.surfaceVariant,
                RoundedCornerShape(16.dp)
            )
    )
}

@Composable
fun StaleOfflineBanner(fetchedAtEpochMs: Long) {
    Surface(
        color = StatusAmber.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, StatusAmber.copy(alpha = 0.4f)),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text = "Mode Offline • Menampilkan cache ${formatEpoch(fetchedAtEpochMs)}. Aksi tulis dinonaktifkan.",
            color = StatusAmber,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
        )
    }
}

@Composable
fun ErrorRetryCard(message: String, onRetry: () -> Unit, buttonLabel: String = "Coba Lagi") {
    CockpitCard {
        Text(text = message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
        Button(onClick = onRetry, shape = RoundedCornerShape(10.dp)) { Text(buttonLabel) }
    }
}

@Composable
fun PriceCloseChart(bars: List<OhlcvDto>, modifier: Modifier = Modifier) {
    if (bars.size < 2) return
    val recent = bars.takeLast(90)
    val minP = recent.minOf { it.low }.toFloat()
    val maxP = recent.maxOf { it.high }.toFloat()
    val span = (maxP - minP).coerceAtLeast(1f)
    val lineColor = MaterialTheme.colorScheme.primary
    val gridColor = MaterialTheme.colorScheme.outline

    Canvas(modifier = modifier.fillMaxWidth().height(160.dp)) {
        val w = size.width
        val h = size.height
        val stepX = w / (recent.size - 1).coerceAtLeast(1)

        // Subtle horizontal grid lines
        for (i in 0..3) {
            val y = h * (i / 3f)
            drawLine(gridColor, Offset(0f, y), Offset(w, y), strokeWidth = 1f)
        }

        val path = Path()
        recent.forEachIndexed { idx, bar ->
            val x = idx * stepX
            val y = h - ((bar.close.toFloat() - minP) / span) * (h * 0.88f) - h * 0.06f
            if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(path, color = lineColor, style = Stroke(width = 3.5f))
    }
}

@Composable
fun FinancialBarChart(history: List<FinancialSnapshotDto>, modifier: Modifier = Modifier) {
    val annuals = history.filter { it.periodType.equals("ANNUAL", ignoreCase = true) }
        .distinctBy { it.period }
        .sortedBy { it.periodEndDate }
        .takeLast(5)
    if (annuals.isEmpty()) return

    val maxVal = annuals.flatMap { listOfNotNull(it.netIncome, it.ocf, it.fcf) }
        .maxOfOrNull { kotlin.math.abs(it) }?.coerceAtLeast(1.0) ?: 1.0

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            StatusPill("Laba Bersih", StatusEmerald)
            StatusPill("OCF", StatusIndigo)
            StatusPill("FCF", StatusAmber)
        }
        Canvas(modifier = Modifier.fillMaxWidth().height(130.dp)) {
            val groupW = size.width / annuals.size.coerceAtLeast(1)
            val barW = (groupW * 0.22f).coerceAtLeast(6f)
            annuals.forEachIndexed { i, snap ->
                val baseX = i * groupW + groupW * 0.15f
                val vals = listOf(
                    (snap.netIncome ?: 0.0) to StatusEmerald,
                    (snap.ocf ?: 0.0) to StatusIndigo,
                    (snap.fcf ?: 0.0) to StatusAmber
                )
                vals.forEachIndexed { j, (v, color) ->
                    val ratio = (v.coerceAtLeast(0.0) / maxVal).toFloat().coerceIn(0f, 1f)
                    val bh = size.height * ratio * 0.9f
                    drawRect(
                        color = color,
                        topLeft = Offset(baseX + j * (barW + 4f), size.height - bh),
                        size = Size(barW, bh)
                    )
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceAround) {
            annuals.forEach { Text(it.period, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}

@Composable
fun SeasonalityHeatmapGrid(stats: List<SeasonalityStatDto>) {
    val months = listOf("Jan", "Feb", "Mar", "Apr", "Mei", "Jun", "Jul", "Agu", "Sep", "Okt", "Nov", "Des")
    val byMonth = stats.associateBy { it.periodIndex }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (row in 0 until 3) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (col in 0 until 4) {
                    val m = row * 4 + col + 1
                    val s = byMonth[m]
                    val bg = when {
                        s == null -> MaterialTheme.colorScheme.surfaceVariant
                        s.avgValue >= 2.0 -> StatusEmerald.copy(alpha = 0.25f)
                        s.avgValue > 0.0 -> StatusEmerald.copy(alpha = 0.12f)
                        s.avgValue <= -2.0 -> StatusRose.copy(alpha = 0.25f)
                        else -> StatusRose.copy(alpha = 0.12f)
                    }
                    Surface(
                        color = bg,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Column(
                            Modifier.padding(vertical = 8.dp, horizontal = 4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(months[m - 1], style = MaterialTheme.typography.labelSmall)
                            Text(
                                s?.let { String.format(Locale.US, "%+.1f%%", it.avgValue) } ?: "—",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }
    }
}
