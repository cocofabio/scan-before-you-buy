package com.scanbeforeyoubuy

import android.app.Application
import com.scanbeforeyoubuy.di.AppGraph

internal class ScanApp : Application() {
    lateinit var graph: AppGraph
        private set

    override fun onCreate() {
        super.onCreate()
        graph = AppGraph(
            context = this,
            defaultRpcUrl = BuildConfig.DEFAULT_RPC_URL,
            defaultProxyUrl = BuildConfig.PROXY_BASE_URL,
        )
    }
}
