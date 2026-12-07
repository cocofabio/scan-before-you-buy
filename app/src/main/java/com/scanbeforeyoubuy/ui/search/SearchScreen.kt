package com.scanbeforeyoubuy.ui.search

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.scanbeforeyoubuy.domain.SearchHit
import com.scanbeforeyoubuy.ui.CoinGeckoCredit
import com.scanbeforeyoubuy.ui.SurfaceCard
import com.scanbeforeyoubuy.ui.theme.Muted
import com.scanbeforeyoubuy.ui.theme.Phosphor

@Composable
internal fun SearchScreen(
    viewModel: SearchViewModel,
    onBack: () -> Unit,
    onMint: (String) -> Unit,
) {
    Scaffold(containerColor = MaterialTheme.colorScheme.background) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            TextButton(onClick = onBack) { Text("Back") }
            Text("Search CoinGecko", style = MaterialTheme.typography.headlineMedium)
            Text(
                "Pick a coin. The app checks it only when CoinGecko lists a Solana mint, then runs the same on-chain checks.",
                style = MaterialTheme.typography.bodyMedium,
                color = Muted,
            )
            CoinGeckoCredit()
            OutlinedTextField(
                value = viewModel.query,
                onValueChange = viewModel::onQueryChange,
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text("Name or symbol") },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { viewModel.onQueryChange(viewModel.query) }),
                shape = RoundedCornerShape(16.dp),
            )
            if (viewModel.loading || viewModel.resolving) {
                CircularProgressIndicator(color = Phosphor)
            }
            viewModel.error?.let { message ->
                Text(message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            }
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(viewModel.hits, key = { it.id }) { hit ->
                    SearchRow(hit) { viewModel.resolve(hit, onMint) }
                }
            }
        }
    }
}

@Composable
private fun SearchRow(hit: SearchHit, onClick: () -> Unit) {
    SurfaceCard(modifier = Modifier.clickable(onClick = onClick)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(hit.name, style = MaterialTheme.typography.titleMedium)
                Text(hit.symbol, color = Phosphor, style = MaterialTheme.typography.labelLarge)
            }
            hit.marketCapRank?.let { rank ->
                Text("#$rank", color = Muted, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}
