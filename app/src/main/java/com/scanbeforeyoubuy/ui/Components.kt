package com.scanbeforeyoubuy.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.scanbeforeyoubuy.domain.NOT_FINANCIAL_ADVICE
import com.scanbeforeyoubuy.domain.Severity
import com.scanbeforeyoubuy.domain.Verdict
import com.scanbeforeyoubuy.ui.theme.Amber
import com.scanbeforeyoubuy.ui.theme.InkCard
import com.scanbeforeyoubuy.ui.theme.Line
import com.scanbeforeyoubuy.ui.theme.Muted
import com.scanbeforeyoubuy.ui.theme.Phosphor
import com.scanbeforeyoubuy.ui.theme.Signal
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

internal fun verdictColor(verdict: Verdict) = when (verdict) {
    Verdict.Green -> Phosphor
    Verdict.Yellow -> Amber
    Verdict.Red -> Signal
}

internal fun severityColor(severity: Severity) = when (severity) {
    Severity.Ok -> Phosphor
    Severity.Caution -> Amber
    Severity.Danger -> Signal
    Severity.Info -> Muted
}

internal fun severityLabel(severity: Severity) = when (severity) {
    Severity.Ok -> "OK"
    Severity.Caution -> "CHECK"
    Severity.Danger -> "HIGH"
    Severity.Info -> "NOTE"
}

internal fun formatScanTime(epochMs: Long): String {
    val formatter = DateTimeFormatter.ofPattern("MMM d, HH:mm", Locale.US)
    return formatter.format(Instant.ofEpochMilli(epochMs).atZone(ZoneId.systemDefault()))
}

@Composable
internal fun Eyebrow(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        modifier = modifier,
        style = MaterialTheme.typography.labelMedium,
        color = Phosphor,
    )
}

@Composable
internal fun AdviceFooter(modifier: Modifier = Modifier) {
    Text(
        text = NOT_FINANCIAL_ADVICE,
        modifier = modifier,
        style = MaterialTheme.typography.bodySmall,
        color = Muted,
    )
}

@Composable
internal fun SurfaceCard(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(InkCard)
            .border(1.dp, Line, RoundedCornerShape(18.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        content()
    }
}

@Composable
internal fun MonoText(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        modifier = modifier,
        style = MaterialTheme.typography.bodyMedium,
        fontFamily = FontFamily.Monospace,
        color = MaterialTheme.colorScheme.onSurface,
    )
}

@Composable
internal fun KeyValue(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top,
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = Muted)
        Text(
            value,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}
