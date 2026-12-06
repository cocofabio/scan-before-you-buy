package com.scanbeforeyoubuy.ui

import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.scanbeforeyoubuy.di.AppGraph
import com.scanbeforeyoubuy.ui.history.HistoryScreen
import com.scanbeforeyoubuy.ui.history.HistoryViewModel
import com.scanbeforeyoubuy.ui.home.HomeScreen
import com.scanbeforeyoubuy.ui.home.HomeViewModel
import com.scanbeforeyoubuy.ui.qr.QrScanScreen
import com.scanbeforeyoubuy.ui.report.ReportScreen
import com.scanbeforeyoubuy.ui.report.ReportViewModel
import com.scanbeforeyoubuy.ui.search.SearchScreen
import com.scanbeforeyoubuy.ui.search.SearchViewModel
import com.scanbeforeyoubuy.ui.settings.SettingsScreen
import com.scanbeforeyoubuy.ui.settings.SettingsViewModel
import com.scanbeforeyoubuy.ui.wallet.WalletViewModel
import com.solana.mobilewalletadapter.clientlib.ActivityResultSender
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue

@Composable
internal fun ScanNav(graph: AppGraph, sender: ActivityResultSender) {
    val nav = rememberNavController()
    val activity = LocalContext.current as ComponentActivity
    val wallet: WalletViewModel = viewModel(
        viewModelStoreOwner = activity,
        factory = graph.walletFactory,
    )
    val address by wallet.address.collectAsStateWithLifecycle()
    NavHost(navController = nav, startDestination = "home") {
        composable("home") {
            val home: HomeViewModel = viewModel(factory = graph.homeFactory)
            HomeScreen(
                viewModel = home,
                walletAddress = address,
                walletBusy = wallet.busy,
                walletMessage = wallet.message,
                onSignIn = { wallet.signIn(sender) },
                onOpenSettings = { nav.navigate("settings") },
                onScanQr = { nav.navigate("qr") },
                onSearch = { nav.navigate("search") },
                onCheck = { mint -> nav.navigate("report/${Uri.encode(mint)}") },
                onOpenSaved = { id -> nav.navigate("saved/$id") },
            )
        }
        composable("qr") {
            QrScanScreen(
                onBack = { nav.popBackStack() },
                onMint = { mint ->
                    nav.navigate("report/${Uri.encode(mint)}") {
                        popUpTo("qr") { inclusive = true }
                    }
                },
            )
        }
        composable("search") {
            val search: SearchViewModel = viewModel(factory = graph.searchFactory)
            SearchScreen(
                viewModel = search,
                onBack = { nav.popBackStack() },
                onMint = { mint -> nav.navigate("report/${Uri.encode(mint)}") },
            )
        }
        composable("history") {
            val history: HistoryViewModel = viewModel(factory = graph.historyFactory)
            HistoryScreen(
                viewModel = history,
                onBack = { nav.popBackStack() },
                onOpen = { id -> nav.navigate("saved/$id") },
            )
        }
        composable("settings") {
            val settings: SettingsViewModel = viewModel(factory = graph.settingsFactory)
            SettingsScreen(
                viewModel = settings,
                wallet = wallet,
                onBack = { nav.popBackStack() },
                onHistory = { nav.navigate("history") },
                onSignIn = { wallet.signIn(sender) },
                onSignOut = { wallet.signOut(sender) },
            )
        }
        composable(
            route = "report/{mint}",
            arguments = listOf(navArgument("mint") { type = NavType.StringType }),
        ) { entry ->
            val mint = Uri.decode(entry.arguments?.getString("mint").orEmpty())
            val report: ReportViewModel = viewModel(
                key = "mint:$mint",
                factory = graph.reportFactory,
            )
            LaunchedEffect(mint) { report.scanMint(mint) }
            ReportScreen(
                state = report.state,
                onBack = { nav.popBackStack() },
                onRetry = { report.scanMint(mint, force = true) },
            )
        }
        composable(
            route = "saved/{id}",
            arguments = listOf(navArgument("id") { type = NavType.LongType }),
        ) { entry ->
            val id = entry.arguments?.getLong("id") ?: return@composable
            val report: ReportViewModel = viewModel(
                key = "saved:$id",
                factory = graph.reportFactory,
            )
            LaunchedEffect(id) { report.loadSaved(id) }
            ReportScreen(
                state = report.state,
                onBack = { nav.popBackStack() },
                onRetry = { report.loadSaved(id) },
            )
        }
    }
}
