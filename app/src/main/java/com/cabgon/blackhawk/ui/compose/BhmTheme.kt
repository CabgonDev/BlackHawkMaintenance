package com.cabgon.blackhawk.ui.compose

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.colorResource
import com.cabgon.blackhawk.R

@Composable
internal fun BhmTheme(content: @Composable () -> Unit) {
    val colors = lightColorScheme(
        primary = colorResource(R.color.primary),
        onPrimary = colorResource(R.color.onPrimary),
        primaryContainer = colorResource(R.color.bhm_selected),
        onPrimaryContainer = colorResource(R.color.bhm_on_selected),
        secondary = colorResource(R.color.secondary),
        onSecondary = colorResource(R.color.onPrimary),
        secondaryContainer = colorResource(R.color.bhm_secondary_container),
        onSecondaryContainer = colorResource(R.color.bhm_on_secondary_container),
        background = colorResource(R.color.bhm_surface),
        onBackground = colorResource(R.color.bhm_text),
        surface = colorResource(R.color.bhm_panel),
        onSurface = colorResource(R.color.bhm_text),
        surfaceVariant = colorResource(R.color.bhm_surface_muted),
        onSurfaceVariant = colorResource(R.color.bhm_text_secondary),
        surfaceContainer = colorResource(R.color.bhm_surface),
        surfaceContainerLow = colorResource(R.color.bhm_panel_soft),
        surfaceContainerHigh = colorResource(R.color.bhm_surface_muted),
        outline = colorResource(R.color.bhm_outline),
        outlineVariant = colorResource(R.color.bhm_border)
    )
    MaterialTheme(colorScheme = colors, content = content)
}
