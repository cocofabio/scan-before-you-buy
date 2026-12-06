package com.scanbeforeyoubuy.di

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.scanbeforeyoubuy.data.CoinGeckoClient
import com.scanbeforeyoubuy.data.HistoryRepository
import com.scanbeforeyoubuy.data.SettingsRepository
import com.scanbeforeyoubuy.data.SolanaRpcClient
import com.scanbeforeyoubuy.data.WalletSigner
import com.scanbeforeyoubuy.data.openScanDatabase
import com.scanbeforeyoubuy.domain.TokenScanner
import com.scanbeforeyoubuy.ui.history.HistoryViewModel
import com.scanbeforeyoubuy.ui.home.HomeViewModel
import com.scanbeforeyoubuy.ui.report.ReportViewModel
import com.scanbeforeyoubuy.ui.search.SearchViewModel
import com.scanbeforeyoubuy.ui.settings.SettingsViewModel
import com.scanbeforeyoubuy.ui.wallet.WalletViewModel
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

internal class AppGraph(
    context: Context,
    publicRpcUrl: String,
    defaultProxyUrl: String,
    identityUri: String,
    iconUri: String,
    siwsDomain: String,
) {
    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .callTimeout(25, TimeUnit.SECONDS)
        .build()

    val settings = SettingsRepository(
        context = context,
        publicRpcUrl = publicRpcUrl,
        defaultProxyUrl = defaultProxyUrl,
    )
    val history = HistoryRepository(openScanDatabase(context).scans())
    val market = CoinGeckoClient(
        http = http,
        baseUrl = { settings.current().proxyBaseUrl },
    )
    val scanner = TokenScanner(
        rpc = SolanaRpcClient(
            http = http,
            endpoint = { settings.current().rpcUrl },
        ),
        market = market,
    )
    val wallet = WalletSigner(
        settings = settings,
        identityUri = identityUri,
        iconUri = iconUri,
        siwsDomain = siwsDomain,
    )

    val homeFactory = factory { HomeViewModel(history) }
    val historyFactory = factory { HistoryViewModel(history) }
    val searchFactory = factory { SearchViewModel(market) }
    val settingsFactory = factory { SettingsViewModel(settings, history) }
    val walletFactory = factory { WalletViewModel(wallet, settings) }
    val reportFactory = factory { ReportViewModel(scanner, history, settings) }

    private fun <T : ViewModel> factory(create: () -> T): ViewModelProvider.Factory {
        return object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <VM : ViewModel> create(modelClass: Class<VM>): VM = create() as VM
        }
    }
}
