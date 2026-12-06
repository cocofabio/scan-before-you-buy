package com.scanbeforeyoubuy.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.scanbeforeyoubuy.domain.shortenAddress
import com.scanbeforeyoubuy.ui.theme.Ink
import com.scanbeforeyoubuy.ui.theme.Muted
import com.scanbeforeyoubuy.ui.theme.Phosphor
import com.scanbeforeyoubuy.ui.wallet.WalletViewModel

@Composable
internal fun SettingsScreen(
    viewModel: SettingsViewModel,
    wallet: WalletViewModel,
    onBack: () -> Unit,
    onHistory: () -> Unit,
    onSignIn: () -> Unit,
    onSignOut: () -> Unit,
) {
    val address by wallet.address.collectAsStateWithLifecycle()
    var confirmClear by rememberSaveable { mutableStateOf(false) }
    Scaffold(containerColor = MaterialTheme.colorScheme.background) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            TextButton(onClick = onBack) { Text("Back") }
            Text("Settings", style = MaterialTheme.typography.headlineMedium)
            Text(
                "Checks are read-only. Changing these URLs does not give this app a key or a way to move funds.",
                color = Muted,
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                if (address == null) "Wallet: not signed in" else "Scanned by ${shortenAddress(address!!)}",
                style = MaterialTheme.typography.titleMedium,
            )
            if (address == null) {
                Button(
                    onClick = onSignIn,
                    enabled = !wallet.busy,
                    colors = ButtonDefaults.buttonColors(containerColor = Phosphor, contentColor = Ink),
                ) { Text(if (wallet.busy) "Waiting…" else "Sign in") }
            } else {
                OutlinedButton(onClick = onSignOut, enabled = !wallet.busy) { Text("Sign out") }
            }
            wallet.message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            OutlinedTextField(
                value = viewModel.rpcUrl,
                onValueChange = viewModel::onRpcChange,
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Solana RPC URL") },
                supportingText = {
                    Text(
                        viewModel.rpcError
                            ?: "Default is the proxy /v1/rpc when a proxy is set, and the public mainnet endpoint otherwise. Saving here overrides that.",
                    )
                },
                isError = viewModel.rpcError != null,
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
            )
            Button(onClick = viewModel::saveRpc) { Text("Save RPC") }
            OutlinedTextField(
                value = viewModel.proxyUrl,
                onValueChange = viewModel::onProxyChange,
                modifier = Modifier.fillMaxWidth(),
                label = { Text("CoinGecko proxy URL") },
                supportingText = {
                    Text(viewModel.proxyError ?: "The app never calls CoinGecko directly and never holds the API key.")
                },
                isError = viewModel.proxyError != null,
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
            )
            Button(onClick = viewModel::saveProxy) { Text("Save proxy") }
            OutlinedButton(onClick = viewModel::restoreDefaults) { Text("Restore default URLs") }
            OutlinedButton(onClick = onHistory) { Text("Scan history") }
            if (!confirmClear) {
                TextButton(onClick = { confirmClear = true }) { Text("Clear history") }
            } else {
                Text("Clear every saved scan on this phone?")
                RowButtons(
                    onConfirm = {
                        viewModel.clearHistory()
                        confirmClear = false
                    },
                    onCancel = { confirmClear = false },
                )
            }
            viewModel.notice?.let { Text(it, color = Phosphor, style = MaterialTheme.typography.bodyMedium) }
        }
    }
}

@Composable
private fun RowButtons(onConfirm: () -> Unit, onCancel: () -> Unit) {
    androidx.compose.foundation.layout.Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = onConfirm) { Text("Clear") }
        TextButton(onClick = onCancel) { Text("Cancel") }
    }
}
