package com.scanbeforeyoubuy.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.scanbeforeyoubuy.data.ScanSummary
import com.scanbeforeyoubuy.domain.Verdict
import com.scanbeforeyoubuy.domain.extractMint
import com.scanbeforeyoubuy.domain.shortenAddress
import com.scanbeforeyoubuy.ui.AdviceFooter
import com.scanbeforeyoubuy.ui.Eyebrow
import com.scanbeforeyoubuy.ui.SurfaceCard
import com.scanbeforeyoubuy.ui.formatScanTime
import com.scanbeforeyoubuy.ui.theme.Ink
import com.scanbeforeyoubuy.ui.theme.Muted
import com.scanbeforeyoubuy.ui.theme.Phosphor
import com.scanbeforeyoubuy.ui.theme.ScanTheme
import com.scanbeforeyoubuy.ui.verdictColor

@Composable
internal fun HomeScreen(
    viewModel: HomeViewModel,
    walletAddress: String?,
    walletBusy: Boolean,
    walletMessage: String?,
    onSignIn: () -> Unit,
    onOpenSettings: () -> Unit,
    onScanQr: () -> Unit,
    onSearch: () -> Unit,
    onCheck: (String) -> Unit,
    onOpenSaved: (Long) -> Unit,
) {
    val recent by viewModel.recent.collectAsStateWithLifecycle()
    HomeContent(
        recent = recent,
        walletAddress = walletAddress,
        walletBusy = walletBusy,
        walletMessage = walletMessage,
        onSignIn = onSignIn,
        onOpenSettings = onOpenSettings,
        onScanQr = onScanQr,
        onSearch = onSearch,
        onCheck = onCheck,
        onOpenSaved = onOpenSaved,
    )
}

@Composable
internal fun HomeContent(
    recent: List<ScanSummary>,
    walletAddress: String?,
    walletBusy: Boolean,
    walletMessage: String?,
    onSignIn: () -> Unit,
    onOpenSettings: () -> Unit,
    onScanQr: () -> Unit,
    onSearch: () -> Unit,
    onCheck: (String) -> Unit,
    onOpenSaved: (Long) -> Unit,
) {
    var input by rememberSaveable { mutableStateOf("") }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    val submit = {
        val mint = extractMint(input)
        if (mint == null) {
            error = "That is not a Solana mint address."
        } else {
            error = null
            input = mint
            onCheck(mint)
        }
    }
    Scaffold(containerColor = MaterialTheme.colorScheme.background) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Eyebrow("SOLANA · READ ONLY")
                TextButton(onClick = onOpenSettings) {
                    Text("Settings")
                }
            }
            Text(
                text = "Scan before you buy",
                style = MaterialTheme.typography.headlineMedium,
            )
            Text(
                text = "Paste a mint, scan a QR code, or pick a coin. You get a plain-English risk report. The only signature this app can ask for is an optional sign-in.",
                style = MaterialTheme.typography.bodyLarge,
                color = Muted,
            )
            WalletChip(
                address = walletAddress,
                busy = walletBusy,
                message = walletMessage,
                onSignIn = onSignIn,
            )
            OutlinedTextField(
                value = input,
                onValueChange = {
                    input = it
                    error = null
                },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Mint address") },
                placeholder = { Text("Paste a mint or a token URL") },
                singleLine = true,
                isError = error != null,
                supportingText = error?.let { message -> { Text(message) } },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { submit() }),
                shape = RoundedCornerShape(16.dp),
                colors = fieldColors(),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(
                    onClick = onScanQr,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Text("Scan QR")
                }
                Button(
                    onClick = submit,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Phosphor,
                        contentColor = Ink,
                    ),
                ) {
                    Text("Check")
                }
            }
            TextButton(onClick = onSearch) {
                Text("Search CoinGecko")
            }
            if (recent.isNotEmpty()) {
                Text("Recent scans", style = MaterialTheme.typography.titleMedium)
                recent.take(5).forEach { scan ->
                    SurfaceCard(
                        modifier = Modifier.clickable { onOpenSaved(scan.id) },
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(scan.title, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    shortenAddress(scan.mint),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Muted,
                                )
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text(
                                    scan.verdict.name,
                                    color = verdictColor(scan.verdict),
                                    style = MaterialTheme.typography.labelLarge,
                                )
                                Text(
                                    formatScanTime(scan.scannedAtEpochMs),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Muted,
                                )
                            }
                        }
                    }
                }
            }
            AdviceFooter()
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun WalletChip(
    address: String?,
    busy: Boolean,
    message: String?,
    onSignIn: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .clickable(enabled = !busy && address == null, onClick = onSignIn)
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = when {
                    busy -> "Waiting for the wallet…"
                    address != null -> "Scanned by ${shortenAddress(address)}"
                    else -> "Sign in with a wallet"
                },
                style = MaterialTheme.typography.labelLarge,
                color = if (address == null) Phosphor else MaterialTheme.colorScheme.onSurface,
            )
        }
        if (message != null) {
            Text(message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
    }
}

@Composable
private fun fieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = Phosphor,
    unfocusedBorderColor = MaterialTheme.colorScheme.outline,
    focusedLabelColor = Phosphor,
    cursorColor = Phosphor,
    focusedTextColor = MaterialTheme.colorScheme.onSurface,
    unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
)

@Preview(showBackground = true, widthDp = 390, heightDp = 844)
@Composable
private fun HomePreview() {
    ScanTheme {
        HomeContent(
            recent = listOf(
                ScanSummary(1, "EPjFWdd5AufqSSqeM2qN1xzybapC8G4wEGGkZwyTDt1v", "USDC", Verdict.Red, 1_765_000_000_000),
            ),
            walletAddress = null,
            walletBusy = false,
            walletMessage = null,
            onSignIn = {},
            onOpenSettings = {},
            onScanQr = {},
            onSearch = {},
            onCheck = {},
            onOpenSaved = {},
        )
    }
}
