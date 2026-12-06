package com.scanbeforeyoubuy.data

import android.net.Uri
import com.scanbeforeyoubuy.domain.Base58
import com.scanbeforeyoubuy.domain.isSolanaAddress
import com.solana.mobilewalletadapter.clientlib.ActivityResultSender
import com.solana.mobilewalletadapter.clientlib.ConnectionIdentity
import com.solana.mobilewalletadapter.clientlib.MobileWalletAdapter
import com.solana.mobilewalletadapter.clientlib.Solana
import com.solana.mobilewalletadapter.clientlib.TransactionResult
import com.solana.mobilewalletadapter.common.signin.SignInWithSolana

internal sealed class WalletSignInOutcome {
    data class SignedIn(val address: String) : WalletSignInOutcome()
    data class Failed(val message: String) : WalletSignInOutcome()
    data class NoWallet(val message: String) : WalletSignInOutcome()
}

internal class WalletSigner(
    private val settings: SettingsRepository,
) {
    private val adapter = MobileWalletAdapter(
        connectionIdentity = ConnectionIdentity(
            identityUri = Uri.parse(IDENTITY),
            iconUri = Uri.parse("favicon.ico"),
            identityName = "Scan Before You Buy",
        ),
    ).apply {
        blockchain = Solana.Mainnet
    }

    suspend fun signIn(sender: ActivityResultSender): WalletSignInOutcome {
        val payload = SignInWithSolana.Payload(
            "scanbeforeyoubuy.app",
            "Sign in to label scans on this device. This does not approve a transaction.",
        )
        return try {
            when (val result = adapter.signIn(sender, payload)) {
                is TransactionResult.Success -> {
                    val address = Base58.encode(result.payload.publicKey)
                    if (!isSolanaAddress(address)) {
                        WalletSignInOutcome.Failed("The wallet returned an address this app could not read.")
                    } else {
                        settings.setWalletAddress(address)
                        WalletSignInOutcome.SignedIn(address)
                    }
                }
                is TransactionResult.NoWalletFound -> WalletSignInOutcome.NoWallet(
                    "No Mobile Wallet Adapter wallet is installed. On an emulator, install the Solana Mobile Fake Wallet app.",
                )
                is TransactionResult.Failure -> WalletSignInOutcome.Failed(result.message)
            }
        } catch (error: Exception) {
            WalletSignInOutcome.Failed(error.message ?: "Sign-in failed.")
        }
    }

    suspend fun signOut(sender: ActivityResultSender) {
        if (adapter.authToken != null) {
            try {
                adapter.disconnect(sender)
            } catch (_: Exception) {
                adapter.authToken = null
            }
        }
        settings.setWalletAddress(null)
    }

    private companion object {
        const val IDENTITY = "https://scanbeforeyoubuy.app"
    }
}
