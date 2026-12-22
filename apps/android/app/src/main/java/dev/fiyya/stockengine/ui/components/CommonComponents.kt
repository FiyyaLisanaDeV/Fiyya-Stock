package dev.fiyya.stockengine.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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

fun formatOptNum(value: Double?, suffix: String = ""): String {
    if (value == null || !value.isFinite()) return "— (Perlu Verifikasi)"
    return String.format(Locale.US, "%.2f%s", value, suffix)
}

fun formatEpoch(epochMs: Long): String {
    val sdf = SimpleDateFormat("dd MMM HH:mm", Locale("id", "ID"))
    return sdf.format(Date(epochMs))
}

fun statusColor(status: String): Color = when (status.uppercase()) {
    "ON_THESIS", "STRONG", "LIVE", "ALIGNED", "RISK_ON" -> StatusEmerald
    "WATCH", "STALE", "GOOD", "WEAK", "NEUTRAL", "WARNING", "MOCK" -> StatusAmber
    "BROKEN", "SPECULATIVE", "BLOCKED", "RISK_OFF", "OFFLINE" -> StatusRose
    "NON_FUNDAMENTAL_DRAWDOWN", "INDIGO" -> StatusIndigo
    else -> StatusAmber
}

@Composable
fun StatusPill(label: String, color: Color = statusColor(label), modifier: Modifier = Modifier) {
    Surface(
        color = color.copy(alpha = 0.16f),
        shape = RoundedCornerShape(999.dp),
        modifier = modifier
    ) {
        Text(
            text = label,
            color = color,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

@Composable
fun SkeletonBlock(heightDp: Int = 88) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(heightDp.dp)
            .background(
                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                RoundedCornerShape(12.dp)
            )
    )
}

@Composable
fun StaleOfflineBanner(fetchedAtEpochMs: Long) {
    Surface(
        color = StatusAmber.copy(alpha = 0.18f),
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "STALE • Mode Offline (data ${formatEpoch(fetchedAtEpochMs)}). Aksi tulis dinonaktifkan.",
                color = StatusAmber,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium
            )
        }
    }
}

@Composable
fun ErrorRetryCard(message: String, onRetry: () -> Unit, buttonLabel: String = "Coba Lagi") {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(text = message, style = MaterialTheme.typography.bodyMedium)
            Spacer(modifier = Modifier.height(10.dp))
            Button(onClick = onRetry) { Text(buttonLabel) }
        }
    }
}
