package com.cabgon.blackhawk.ui.compose

import androidx.compose.runtime.Immutable

@Immutable
internal data class AboutScreenUiState(
    val versionText: String,
    val buildText: String,
    val cards: List<AboutCardUiState> = emptyList(),
    val statusMessage: String? = null,
    val statusIsLive: Boolean = false,
    val isRefreshing: Boolean = false
)
