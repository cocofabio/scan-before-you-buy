package com.scanbeforeyoubuy.ui.settings

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.scanbeforeyoubuy.data.HistoryRepository
import com.scanbeforeyoubuy.data.SettingsRepository
import com.scanbeforeyoubuy.domain.normalizeHttpsUrl
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

internal class SettingsViewModel(
    private val settings: SettingsRepository,
    private val history: HistoryRepository,
) : ViewModel() {
    var rpcUrl by mutableStateOf("")
        private set
    var proxyUrl by mutableStateOf("")
        private set
    var rpcError by mutableStateOf<String?>(null)
        private set
    var proxyError by mutableStateOf<String?>(null)
        private set
    var notice by mutableStateOf<String?>(null)
        private set

    init {
        viewModelScope.launch {
            val current = settings.current()
            rpcUrl = current.rpcUrl
            proxyUrl = current.proxyBaseUrl
        }
    }

    fun onRpcChange(value: String) {
        rpcUrl = value
        rpcError = null
    }

    fun onProxyChange(value: String) {
        proxyUrl = value
        proxyError = null
    }

    fun saveRpc() {
        val parsed = normalizeHttpsUrl(rpcUrl)
        val url = parsed.getOrElse {
            rpcError = it.message
            return
        }
        viewModelScope.launch {
            settings.setRpcUrl(url)
            rpcUrl = url
            notice = "RPC endpoint saved."
        }
    }

    fun saveProxy() {
        val parsed = normalizeHttpsUrl(proxyUrl)
        val url = parsed.getOrElse {
            proxyError = it.message
            return
        }
        viewModelScope.launch {
            settings.setProxyUrl(url)
            proxyUrl = url
            notice = "Proxy URL saved."
        }
    }

    fun restoreDefaults() {
        viewModelScope.launch {
            settings.restoreDefaults()
            val current = settings.settings.first()
            rpcUrl = current.rpcUrl
            proxyUrl = current.proxyBaseUrl
            notice = "Restored the built-in RPC and proxy URLs."
        }
    }

    fun clearHistory() {
        viewModelScope.launch {
            history.clear()
            notice = "Scan history cleared."
        }
    }
}
