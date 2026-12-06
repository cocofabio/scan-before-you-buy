package com.scanbeforeyoubuy.ui.search

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.scanbeforeyoubuy.domain.MarketDirectory
import com.scanbeforeyoubuy.domain.SearchHit
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal class SearchViewModel(
    private val market: MarketDirectory,
) : ViewModel() {
    var query by mutableStateOf("")
        private set
    var hits by mutableStateOf<List<SearchHit>>(emptyList())
        private set
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var resolving by mutableStateOf(false)
        private set

    private var searchJob: Job? = null

    fun onQueryChange(value: String) {
        query = value.take(64)
        error = null
        searchJob?.cancel()
        if (query.trim().length < 2) {
            hits = emptyList()
            loading = false
            return
        }
        searchJob = viewModelScope.launch {
            delay(300)
            loading = true
            try {
                hits = market.search(query)
                error = if (hits.isEmpty()) "No CoinGecko coins matched." else null
            } catch (exception: Exception) {
                hits = emptyList()
                error = exception.message ?: "Search failed."
            } finally {
                loading = false
            }
        }
    }

    fun resolve(hit: SearchHit, onMint: (String) -> Unit) {
        if (resolving) return
        resolving = true
        error = null
        viewModelScope.launch {
            try {
                val mint = market.solanaMintForCoin(hit.id)
                if (mint == null) {
                    error = "${hit.name} has no Solana mint on CoinGecko."
                } else {
                    onMint(mint)
                }
            } catch (exception: Exception) {
                error = exception.message ?: "Could not load that coin."
            } finally {
                resolving = false
            }
        }
    }
}
