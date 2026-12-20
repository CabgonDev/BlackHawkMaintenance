package com.cabgon.blackhawk.ui.compose

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.cabgon.blackhawk.R

@Preview(name = "Solo nota", widthDp = 320, locale = "es-rMX", showBackground = true)
@Composable
private fun AboutAccountCardPreview() {
    AboutCardSample(
        AboutCardUiState(
            title = stringResource(R.string.about_account),
            icon = android.R.drawable.ic_menu_myplaces,
            note = stringResource(R.string.about_profile_unavailable)
        )
    )
}

@Preview(name = "Paquete activo", widthDp = 320, locale = "es-rMX", showBackground = true)
@Preview(
    name = "Sistema oscuro y letra al 200 %",
    widthDp = 320,
    locale = "es-rMX",
    showBackground = true,
    fontScale = 2f,
    uiMode = Configuration.UI_MODE_NIGHT_YES
)
@Composable
private fun AboutPackageCardPreview() {
    AboutCardSample(
        AboutCardUiState(
            title = "SIKORSKY",
            icon = R.drawable.ic_manual,
            note = stringResource(R.string.about_selected_package),
            rows = listOf(
                AboutInfoRowUiState(
                    stringResource(R.string.about_catalog),
                    stringResource(R.string.about_release_repair, 42)
                ),
                AboutInfoRowUiState(
                    stringResource(R.string.about_manuals_label),
                    stringResource(R.string.about_manuals_count, 5, 10)
                )
            ),
            available = 5,
            total = 10
        )
    )
}

@Composable
private fun AboutCardSample(state: AboutCardUiState) {
    BhmTheme {
        AboutCard(
            uiState = state,
            hostId = 1,
            modifier = Modifier.background(MaterialTheme.colorScheme.surfaceContainer)
                .padding(horizontal = 16.dp, vertical = 8.dp)
        )
    }
}
