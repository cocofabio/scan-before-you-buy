package com.scanbeforeyoubuy.ui.report

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.scanbeforeyoubuy.data.HistoryRepository
import com.scanbeforeyoubuy.data.SettingsRepository
import com.scanbeforeyoubuy.domain.RiskReport
import com.scanbeforeyoubuy.domain.ScanOutcome
import com.scanbeforeyoubuy.domain.TokenScanner
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

internal sealed class ReportState {
    data object Loading : ReportState()
    data class Ready(val report: RiskReport, val walletAddress: String?) : ReportState()
    data class Error(val message: String) : ReportState()
}

internal class ReportViewModel(
    private val scanner: TokenScanner,
    private val history: HistoryRepository,
    private val settings: SettingsRepository,
) : ViewModel() {
    var state by mutableStateOf<ReportState>(ReportState.Loading)
        private set

    private var requestKey: String? = null

    fun scanMint(mint: String, force: Boolean = false) {
        val key = "mint:$mint"
        if (!force && requestKey == key && state is ReportState.Ready) return
        requestKey = key
        state = ReportState.Loading
        viewModelScope.launch {
            val wallet = settings.walletAddress.first()
            when (val outcome = scanner.scan(mint)) {
                is ScanOutcome.Report -> {
                    history.save(outcome.report, wallet)
                    state = ReportState.Ready(outcome.report, wallet)
                }
                is ScanOutcome.Invalid -> state = ReportState.Error(outcome.message)
                is ScanOutcome.Failed -> state = ReportState.Error(outcome.message)
            }
        }
    }

    fun loadSaved(id: Long) {
        val key = "saved:$id"
        if (requestKey == key && state is ReportState.Ready) return
        requestKey = key
        state = ReportState.Loading
        viewModelScope.launch {
            val report = history.get(id)
            state = if (report == null) {
                ReportState.Error("That scan is no longer on this phone.")
            } else {
                ReportState.Ready(report, settings.walletAddress.first())
            }
        }
    }
}
