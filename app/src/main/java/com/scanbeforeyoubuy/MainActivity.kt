package com.scanbeforeyoubuy

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.scanbeforeyoubuy.ui.ScanNav
import com.scanbeforeyoubuy.ui.theme.ScanTheme
import com.solana.mobilewalletadapter.clientlib.ActivityResultSender

internal class MainActivity : ComponentActivity() {
    private val activityResultSender = ActivityResultSender(this)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            ScanTheme {
                ScanNav(
                    graph = (application as ScanApp).graph,
                    sender = activityResultSender,
                )
            }
        }
    }
}
