package com.cabgon.blackhawk.ui.compose

import android.content.res.Configuration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.cabgon.blackhawk.R

@Preview(name = "Compacto", widthDp = 320, showBackground = true)
@Preview(name = "Sistema oscuro y letra ampliada", widthDp = 320, fontScale = 2f,
    uiMode = Configuration.UI_MODE_NIGHT_YES, showBackground = true)
@Composable
private fun BhmThemePreview() {
    BhmThemeSample(onClick = {})
}

@Composable
internal fun BhmThemeSample(onClick: () -> Unit) {
    BhmTheme {
        val colors = MaterialTheme.colorScheme
        Surface(color = colors.surfaceContainer) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.frecuencias), style = MaterialTheme.typography.titleLarge)
                Surface(color = colors.primaryContainer, contentColor = colors.onPrimaryContainer) {
                    Text(stringResource(R.string.about_distinct_airports), Modifier.padding(12.dp))
                }
                Button(onClick = onClick) { Text(stringResource(android.R.string.ok)) }
            }
        }
    }
}
