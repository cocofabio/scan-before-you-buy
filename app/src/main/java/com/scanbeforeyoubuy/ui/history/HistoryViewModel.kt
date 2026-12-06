package com.scanbeforeyoubuy.ui.history

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.scanbeforeyoubuy.data.HistoryRepository
import com.scanbeforeyoubuy.data.ScanSummary
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn

internal class HistoryViewModel(
    history: HistoryRepository,
) : ViewModel() {
    val scans: StateFlow<List<ScanSummary>> = history.observe().stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptyList(),
    )
}
