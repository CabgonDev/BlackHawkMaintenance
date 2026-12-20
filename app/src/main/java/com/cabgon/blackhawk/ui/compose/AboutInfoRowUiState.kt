package com.cabgon.blackhawk.ui.compose

import androidx.compose.runtime.Immutable

@Immutable
internal data class AboutInfoRowUiState(
    val label: String,
    val value: String
)
