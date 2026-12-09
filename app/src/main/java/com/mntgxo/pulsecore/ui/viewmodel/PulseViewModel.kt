package com.mntgxo.pulsecore.ui.viewmodel

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel

class PulseViewModel : ViewModel() {
    var uiState by mutableStateOf(PulseUiState())
        private set
}

data class PulseUiState(
    val snackbarMessage: String? = null
)
