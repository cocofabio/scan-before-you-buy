package com.scanbeforeyoubuy.ui.wallet

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.scanbeforeyoubuy.data.SettingsRepository
import com.scanbeforeyoubuy.data.WalletSignInOutcome
import com.scanbeforeyoubuy.data.WalletSigner
import com.solana.mobilewalletadapter.clientlib.ActivityResultSender
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

internal class WalletViewModel(
    private val signer: WalletSigner,
    settings: SettingsRepository,
) : ViewModel() {
    val address: StateFlow<String?> = settings.walletAddress.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = null,
    )

    var busy by mutableStateOf(false)
        private set

    var message by mutableStateOf<String?>(null)
        private set

    fun signIn(sender: ActivityResultSender) {
        if (busy) return
        busy = true
        message = null
        viewModelScope.launch {
            message = when (val outcome = signer.signIn(sender)) {
                is WalletSignInOutcome.SignedIn -> null
                is WalletSignInOutcome.Failed -> outcome.message
                is WalletSignInOutcome.NoWallet -> outcome.message
            }
            busy = false
        }
    }

    fun signOut(sender: ActivityResultSender) {
        if (busy) return
        busy = true
        message = null
        viewModelScope.launch {
            signer.signOut(sender)
            busy = false
        }
    }
}
