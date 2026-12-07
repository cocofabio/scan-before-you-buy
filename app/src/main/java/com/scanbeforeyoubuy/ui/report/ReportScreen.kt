package com.scanbeforeyoubuy.ui.report

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.scanbeforeyoubuy.domain.Finding
import com.scanbeforeyoubuy.domain.RiskReport
import com.scanbeforeyoubuy.domain.Severity
import com.scanbeforeyoubuy.domain.Verdict
import com.scanbeforeyoubuy.domain.httpsOrNull
import com.scanbeforeyoubuy.domain.shortenAddress
import com.scanbeforeyoubuy.domain.showsCoinGeckoMarketData
import com.scanbeforeyoubuy.ui.AdviceFooter
import com.scanbeforeyoubuy.ui.CoinGeckoCredit
import com.scanbeforeyoubuy.ui.Eyebrow
import com.scanbeforeyoubuy.ui.KeyValue
import com.scanbeforeyoubuy.ui.MonoText
import com.scanbeforeyoubuy.ui.SurfaceCard
import com.scanbeforeyoubuy.ui.preview.sampleReport
import com.scanbeforeyoubuy.ui.severityColor
import com.scanbeforeyoubuy.ui.severityLabel
import com.scanbeforeyoubuy.ui.theme.Ink
import com.scanbeforeyoubuy.ui.theme.Muted
import com.scanbeforeyoubuy.ui.theme.Phosphor
import com.scanbeforeyoubuy.ui.theme.ScanTheme
import com.scanbeforeyoubuy.ui.verdictColor

@Composable
internal fun ReportScreen(
    state: ReportState,
    onBack: () -> Unit,
    onRetry: () -> Unit,
) {
    Scaffold(containerColor = MaterialTheme.colorScheme.background) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            TextButton(onClick = onBack) { Text("Back") }
            when (state) {
                ReportState.Loading -> {
                    CircularProgressIndicator(color = Phosphor)
                    Text("Reading the mint and the market proxy…", color = Muted)
                }
                is ReportState.Error -> {
                    Text("Could not finish the check", style = MaterialTheme.typography.titleLarge)
                    Text(state.message, style = MaterialTheme.typography.bodyLarge)
                    Button(
                        onClick = onRetry,
                        colors = ButtonDefaults.buttonColors(containerColor = Phosphor, contentColor = Ink),
                    ) { Text("Try again") }
                }
                is ReportState.Ready -> ReportBody(state.report, state.walletAddress)
            }
        }
    }
}

@Composable
private fun ReportBody(report: RiskReport, walletAddress: String?) {
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    var copied by remember { mutableStateOf(false) }
    val color = verdictColor(report.verdict)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(color.copy(alpha = 0.14f))
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Eyebrow(report.verdict.name.uppercase())
        Text(report.headline, style = MaterialTheme.typography.displaySmall, color = color)
        Text(report.summary, style = MaterialTheme.typography.bodyLarge)
    }
    if (walletAddress != null) {
        Text(
            "Scanned by ${shortenAddress(walletAddress)}",
            style = MaterialTheme.typography.bodyMedium,
            color = Muted,
        )
    }
    SurfaceCard {
        val market = report.market
        if (market != null) {
            Text(market.name, style = MaterialTheme.typography.titleLarge)
            Text(market.symbol, color = Phosphor, style = MaterialTheme.typography.labelLarge)
        } else {
            Text("Token mint", style = MaterialTheme.typography.titleLarge)
        }
        MonoText(report.mintAddress)
        TextButton(onClick = {
            clipboard.setText(AnnotatedString(report.mintAddress))
            copied = true
        }) {
            Text(if (copied) "Copied" else "Copy mint")
        }
        KeyValue("Supply", report.supplyUi)
        KeyValue("Decimals", report.decimals.toString())
        KeyValue(
            "Top 10",
            report.top10ShareBps?.let { share ->
                if (share % 100 == 0) "${share / 100}%" else String.format(java.util.Locale.US, "%.1f%%", share / 100.0)
            } ?: "Unknown",
        )
    }
    if (showsCoinGeckoMarketData(report)) {
        CoinGeckoCredit()
    }
    Text("Findings", style = MaterialTheme.typography.titleMedium)
    report.findings.forEach { finding ->
        FindingRow(finding)
    }
    val links = report.market?.links.orEmpty().mapNotNull { httpsOrNull(it) }
    if (links.isNotEmpty()) {
        Text("Links", style = MaterialTheme.typography.titleMedium)
        links.forEach { link ->
            TextButton(onClick = {
                runCatching {
                    context.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(link)))
                }
            }) {
                Text(link, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
    AdviceFooter(modifier = Modifier.padding(bottom = 24.dp))
}

@Composable
private fun FindingRow(finding: Finding) {
    val color = severityColor(finding.severity)
    SurfaceCard {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                severityLabel(finding.severity),
                color = color,
                style = MaterialTheme.typography.labelLarge,
            )
            Text(finding.title, style = MaterialTheme.typography.titleMedium)
        }
        Text(finding.detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
    }
}

@Preview(showBackground = true, widthDp = 390, heightDp = 1400)
@Composable
private fun ReportPreview() {
    ScanTheme {
        ReportScreen(
            state = ReportState.Ready(sampleReport(), walletAddress = "EPjFWdd5AufqSSqeM2qN1xzybapC8G4wEGGkZwyTDt1v"),
            onBack = {},
            onRetry = {},
        )
    }
}
