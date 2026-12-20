package com.cabgon.blackhawk.ui.compose

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp

private val version = AboutInfoRowUiState("Versión OTA", "42")
private val longText = AboutInfoRowUiState(
    label = "Estado de la actualización del catálogo local",
    value = "Versión OTA 42 pendiente de verificar o reparar"
)

@Preview(name = "Primera fila", widthDp = 320, locale = "es-rMX")
@Composable
private fun AboutInfoRowPreview() {
    AboutInfoRowsSample(listOf(version))
}

@Preview(name = "Filas compactas con repetición", widthDp = 320, locale = "es-rMX")
@Composable
private fun AboutInfoRowsCompactPreview() {
    AboutInfoRowsSample(listOf(version, AboutInfoRowUiState("Frecuencias disponibles", "6"), version))
}

@Preview(name = "Texto largo", widthDp = 320, locale = "es-rMX")
@Composable
private fun AboutInfoRowLongTextPreview() {
    AboutInfoRowsSample(listOf(longText))
}

@Preview(
    name = "Sistema oscuro y letra al 200 %",
    widthDp = 320,
    locale = "es-rMX",
    fontScale = 2f,
    uiMode = Configuration.UI_MODE_NIGHT_YES
)
@Composable
private fun AboutInfoRowsNightPreview() {
    AboutInfoRowsSample(listOf(version, longText))
}

@Composable
private fun AboutInfoRowsSample(rows: List<AboutInfoRowUiState>) {
    BhmTheme {
        AboutInfoRows(
            rows = rows,
            modifier = Modifier.background(MaterialTheme.colorScheme.surface).padding(horizontal = 34.dp)
        )
    }
}
