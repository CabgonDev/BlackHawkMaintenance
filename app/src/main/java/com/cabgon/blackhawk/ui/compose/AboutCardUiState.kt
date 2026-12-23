package com.cabgon.blackhawk.ui.compose

import androidx.compose.runtime.Immutable

@Immutable
internal data class AboutCardUiState(
    val title: String,
    val iconKey: AboutCardIconKey,
    val note: String? = null,
    val rows: List<AboutInfoRowUiState> = emptyList(),
    val available: Int = 0,
    val total: Int? = null
) {
    val progress: Float?
        get() = total?.takeIf { it > 0 }?.let { available.coerceIn(0, it).toFloat() / it }
}
