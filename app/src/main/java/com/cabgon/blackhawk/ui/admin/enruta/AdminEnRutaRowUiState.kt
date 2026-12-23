package com.cabgon.blackhawk.ui.admin.enruta

import androidx.compose.runtime.Immutable

@Immutable
internal data class AdminEnRutaRowUiState(
    val title: String,
    val subtitle: String,
    val openLabel: String,
    val deleteLabel: String,
    val showDelete: Boolean,
)
