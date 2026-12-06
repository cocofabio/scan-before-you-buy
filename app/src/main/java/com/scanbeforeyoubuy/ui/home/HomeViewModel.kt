package com.scanbeforeyoubuy.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.scanbeforeyoubuy.data.HistoryRepository
import com.scanbeforeyoubuy.data.ScanSummary
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn

internal class HomeViewModel(
    history: HistoryRepository,
) : ViewModel() {
    val recent: StateFlow<List<ScanSummary>> = history.observe().stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptyList(),
    )
}
