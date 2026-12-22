package com.cabgon.blackhawk.admin.frequencies

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cabgon.blackhawk.ui.compose.BhmTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AdminAuditLogRowComposeTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun rendersDomainTextAndDetailsCallback() {
        var detailsClicks = 0
        composeRule.setContent {
            BhmTheme {
                AdminAuditLogRow(
                    uiState = AdminAuditLogRowUiState(
                        title = "publish_frequencies · v42",
                        subtitle = "2026-12-21 10:30 · sha=abcdef12… · bytes=2048",
                        path = "stable/frequencies/v42.json",
                        detailsLabel = "Detalle",
                        rollbackLabel = "Rollback",
                        showRollback = false,
                    ),
                    onDetails = { detailsClicks++ },
                    onRollback = {},
                )
            }
        }

        composeRule.onNodeWithTag("admin-audit-title").assertTextEquals("publish_frequencies · v42")
        composeRule.onNodeWithTag("admin-audit-subtitle").assertTextEquals("2026-12-21 10:30 · sha=abcdef12… · bytes=2048")
        composeRule.onNodeWithTag("admin-audit-path").assertTextEquals("stable/frequencies/v42.json")
        composeRule.onAllNodesWithTag("admin-audit-rollback").assertCountEquals(0)
        composeRule.onNodeWithTag("admin-audit-details").performClick()
        assertEquals(1, detailsClicks)
    }

    @Test
    fun exposesRollbackAndRoutesItsCallback() {
        var rollbackClicks = 0
        composeRule.setContent {
            BhmTheme {
                AdminAuditLogRow(
                    uiState = AdminAuditLogRowUiState(
                        title = "publish_frequencies · v43",
                        subtitle = "2026-12-21 10:31 · sha=12345678… · bytes=4096",
                        path = "releases/frequencies/v43.json",
                        detailsLabel = "Detalle",
                        rollbackLabel = "Rollback",
                        showRollback = true,
                    ),
                    onDetails = {},
                    onRollback = { rollbackClicks++ },
                )
            }
        }

        composeRule.onNodeWithTag("admin-audit-rollback").performClick()
        assertEquals(1, rollbackClicks)
    }
}
