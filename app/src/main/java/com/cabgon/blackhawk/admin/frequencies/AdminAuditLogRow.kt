package com.cabgon.blackhawk.admin.frequencies

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cabgon.blackhawk.R
import com.cabgon.blackhawk.ui.compose.BhmTheme

@Composable
internal fun AdminAuditLogRow(
    uiState: AdminAuditLogRowUiState,
    onDetails: () -> Unit,
    onRollback: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val xmlTextColor = colorResource(R.color.admin_audit_text)
    val titleStyle = TextStyle(
        fontSize = 15.sp,
        lineHeight = 15.sp,
        platformStyle = PlatformTextStyle(includeFontPadding = true),
        fontWeight = FontWeight.Bold,
    )
    val subtitleStyle = TextStyle(
        fontSize = 13.sp,
        lineHeight = 13.sp,
        platformStyle = PlatformTextStyle(includeFontPadding = true),
    )
    val pathStyle = TextStyle(
        fontSize = 12.sp,
        lineHeight = if ('\n' in uiState.path) 14.sp else 12.sp,
        platformStyle = PlatformTextStyle(includeFontPadding = true),
    )

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(12.dp)
            .testTag("admin-audit-log-row"),
    ) {
        Text(
            text = uiState.title,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("admin-audit-title"),
            color = xmlTextColor,
            style = titleStyle,
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = uiState.subtitle,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("admin-audit-subtitle"),
            color = xmlTextColor,
            style = subtitleStyle,
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = uiState.path,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("admin-audit-path"),
            color = xmlTextColor,
            style = pathStyle,
        )
        Spacer(modifier = Modifier.height(8.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .offset { IntOffset(x = 1, y = 2) },
        ) {
            TextButton(
                onClick = onDetails,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("admin-audit-details"),
            ) {
                Text(text = uiState.detailsLabel, color = MaterialTheme.colorScheme.primary)
            }
            if (uiState.showRollback) {
                Spacer(modifier = Modifier.width(10.dp))
                TextButton(
                    onClick = onRollback,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("admin-audit-rollback"),
                ) {
                    Text(text = uiState.rollbackLabel, color = MaterialTheme.colorScheme.primary)
                }
            }
        }
    }
}

@Preview(showBackground = true, widthDp = 360)
@Composable
private fun AdminAuditLogRowPreview() {
    BhmTheme {
        AdminAuditLogRow(
            uiState = AdminAuditLogRowUiState(
                title = "publish_frequencies · v12",
                subtitle = "2026-12-21 09:30 · sha=abcdef12… · bytes=24576",
                path = "frequencies/stable.json",
                detailsLabel = "Detalle",
                rollbackLabel = "Rollback",
                showRollback = true,
            ),
            onDetails = {},
            onRollback = {},
        )
    }
}

@Preview(showBackground = true, widthDp = 360)
@Composable
private fun AdminAuditLogRowWithoutRollbackPreview() {
    BhmTheme {
        AdminAuditLogRow(
            uiState = AdminAuditLogRowUiState(
                title = "publish_frequencies · v11",
                subtitle = "2026-12-20 16:10 · sha=01234567… · bytes=2048",
                path = "frequencies/stable.json",
                detailsLabel = "Detalle",
                rollbackLabel = "Rollback",
                showRollback = false,
            ),
            onDetails = {},
            onRollback = {},
        )
    }
}
