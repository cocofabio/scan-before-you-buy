package com.scanbeforeyoubuy.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.scanbeforeyoubuy.domain.defaultRpcUrl
import com.scanbeforeyoubuy.domain.normalizeHttpsUrl
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.settingsDataStore by preferencesDataStore(name = "scan_settings")

internal data class AppSettings(
    val rpcUrl: String,
    val proxyBaseUrl: String,
)

internal class SettingsRepository(
    context: Context,
    private val publicRpcUrl: String,
    private val defaultProxyUrl: String,
) {
    private val dataStore = context.applicationContext.settingsDataStore

    val settings: Flow<AppSettings> = dataStore.data.map { prefs ->
        val proxy = prefs[PROXY] ?: defaultProxyUrl
        AppSettings(
            rpcUrl = prefs[RPC] ?: defaultRpcUrl(proxy, publicRpcUrl),
            proxyBaseUrl = proxy,
        )
    }

    val walletAddress: Flow<String?> = dataStore.data.map { prefs ->
        prefs[WALLET]?.takeIf { it.isNotBlank() }
    }

    suspend fun current(): AppSettings = settings.first()

    suspend fun setRpcUrl(raw: String) {
        val url = normalizeHttpsUrl(raw).getOrThrow()
        dataStore.edit { it[RPC] = url }
    }

    suspend fun setProxyUrl(raw: String) {
        val url = normalizeHttpsUrl(raw).getOrThrow()
        dataStore.edit { it[PROXY] = url }
    }

    suspend fun setWalletAddress(address: String?) {
        dataStore.edit { prefs ->
            if (address.isNullOrBlank()) {
                prefs.remove(WALLET)
            } else {
                prefs[WALLET] = address
            }
        }
    }

    suspend fun restoreDefaults() {
        dataStore.edit {
            it.remove(RPC)
            it.remove(PROXY)
        }
    }

    private companion object {
        val RPC = stringPreferencesKey("rpc_url")
        val PROXY = stringPreferencesKey("proxy_base_url")
        val WALLET = stringPreferencesKey("wallet_address")
    }
}
