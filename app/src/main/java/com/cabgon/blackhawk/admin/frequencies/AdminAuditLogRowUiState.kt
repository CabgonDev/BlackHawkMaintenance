package com.cabgon.blackhawk.admin.frequencies

import androidx.compose.runtime.Immutable

@Immutable
internal data class AdminAuditLogRowUiState(
    val title: String,
    val subtitle: String,
    val path: String,
    val detailsLabel: String,
    val rollbackLabel: String,
    val showRollback: Boolean,
)
