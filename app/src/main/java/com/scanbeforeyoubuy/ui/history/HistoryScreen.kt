package com.scanbeforeyoubuy.ui.history

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.scanbeforeyoubuy.domain.shortenAddress
import com.scanbeforeyoubuy.ui.SurfaceCard
import com.scanbeforeyoubuy.ui.formatScanTime
import com.scanbeforeyoubuy.ui.theme.Muted
import com.scanbeforeyoubuy.ui.verdictColor

@Composable
internal fun HistoryScreen(
    viewModel: HistoryViewModel,
    onBack: () -> Unit,
    onOpen: (Long) -> Unit,
) {
    val scans by viewModel.scans.collectAsStateWithLifecycle()
    Scaffold(containerColor = MaterialTheme.colorScheme.background) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            TextButton(onClick = onBack) { Text("Back") }
            Text("Scan history", style = MaterialTheme.typography.headlineMedium)
            Text(
                "Stored on this phone. Nothing is uploaded.",
                color = Muted,
                style = MaterialTheme.typography.bodyMedium,
            )
            if (scans.isEmpty()) {
                Text("No scans yet.", style = MaterialTheme.typography.bodyLarge)
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(scans, key = { it.id }) { scan ->
                        SurfaceCard(modifier = Modifier.clickable { onOpen(scan.id) }) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(scan.title, style = MaterialTheme.typography.titleMedium)
                                    Text(shortenAddress(scan.mint), color = Muted, style = MaterialTheme.typography.bodySmall)
                                }
                                Column(horizontalAlignment = Alignment.End) {
                                    Text(scan.verdict.name, color = verdictColor(scan.verdict))
                                    Text(formatScanTime(scan.scannedAtEpochMs), color = Muted, style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
