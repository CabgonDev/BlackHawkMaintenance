package com.cabgon.blackhawk.ui.compose

import android.util.TypedValue
import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.progressSemantics
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.drawable.toBitmap
import com.cabgon.blackhawk.R

@Composable
internal fun AboutCard(
    uiState: AboutCardUiState,
    hostId: Int,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = modifier.fillMaxWidth().padding(top = 14.dp).testTag("about-card-$hostId"),
        shape = RoundedCornerShape(22.dp),
        color = colors.surface,
        border = BorderStroke(1.dp, colors.outlineVariant)
    ) {
        Column(Modifier.padding(18.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    painter = aboutIconPainter(uiState.iconKey),
                    contentDescription = null,
                    tint = colors.primary,
                    modifier = Modifier.size(38.dp)
                        .background(colors.surfaceVariant, RoundedCornerShape(18.dp))
                        .padding(9.dp)
                )
                Text(
                    text = uiState.title,
                    modifier = Modifier.weight(1f).testTag("about-title-$hostId").semantics { heading() },
                    style = MaterialTheme.typography.titleLarge.withCardMetrics(),
                    fontWeight = FontWeight.Bold,
                    color = colors.onSurface
                )
            }
            uiState.note?.let { note ->
                Spacer(Modifier.height(12.dp))
                Text(
                    text = note,
                    modifier = Modifier.fillMaxWidth().testTag("about-note-$hostId"),
                    style = MaterialTheme.typography.bodyMedium.withCardMetrics(),
                    color = colors.onSurfaceVariant
                )
            }
            if (uiState.rows.isNotEmpty()) {
                Spacer(Modifier.height(4.dp))
                AboutInfoRows(uiState.rows, Modifier.testTag("about-rows-$hostId"))
            }
            uiState.progress?.let { fraction ->
                Spacer(Modifier.height(14.dp))
                AboutCardProgress(fraction, Modifier.testTag("about-progress-$hostId"))
            }
        }
    }
}

// The original title and note use Android's font scale, which is linear before API 34.
// Convert the theme sizes through the platform before applying the shared TextView rounding.
@Composable
private fun TextStyle.withCardMetrics(): TextStyle {
    val metrics = LocalResources.current.displayMetrics
    val density = LocalDensity.current
    fun platformSize(size: TextUnit) = with(density) {
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, size.value, metrics).toSp()
    }
    return copy(fontSize = platformSize(fontSize), lineHeight = platformSize(lineHeight))
        .withXmlMetrics(
            density,
            tracking = if (letterSpacing.isSp) (letterSpacing.value / fontSize.value).em else letterSpacing
        )
}

@Composable
private fun AboutCardProgress(fraction: Float, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Canvas(
        modifier.fillMaxWidth().height(4.dp)
            .progressSemantics(fraction)
            .semantics { hideFromAccessibility() }
    ) {
        val radius = CornerRadius(2.dp.roundToPx().toFloat())
        fun segment(start: Float, end: Float, color: Color) {
            if (end <= start) return
            val left = if (layoutDirection == LayoutDirection.Rtl) size.width - end else start
            drawRoundRect(color, Offset(left, 0f), Size(end - start, size.height), radius)
        }

        // Measure to the visible edge, since a round stroke cap would extend past the fraction.
        val end = size.width * fraction
        if (fraction < 1f) {
            val trackStart = if (fraction == 0f) 0f else end + 4.dp.roundToPx()
            segment(trackStart, size.width, colors.outlineVariant)
            segment((size.width - size.height).coerceAtLeast(0f), size.width, colors.primary)
        }
        segment(0f, end, colors.primary)
    }
}

@Composable
private fun aboutIconPainter(iconKey: AboutCardIconKey): Painter = when (iconKey) {
    AboutCardIconKey.ACCOUNT -> frameworkIconPainter(android.R.drawable.ic_menu_myplaces)
    AboutCardIconKey.GENERALITIES -> painterResource(R.drawable.ic_generalities)
    AboutCardIconKey.FREQUENCIES -> painterResource(R.drawable.ic_radiofreq)
    AboutCardIconKey.PACKAGES -> frameworkIconPainter(android.R.drawable.ic_menu_save)
    AboutCardIconKey.MANUALS -> painterResource(R.drawable.ic_manual)
}

@Composable
private fun frameworkIconPainter(@DrawableRes icon: Int): Painter {
    // Device overlays can supply framework menu icons as non-vector XML drawables.
    val resources = LocalResources.current
    val theme = LocalContext.current.theme
    return remember(resources, theme, LocalConfiguration.current, icon) {
        val drawable = requireNotNull(ResourcesCompat.getDrawable(resources, icon, theme))
        val bitmap = drawable.toBitmap(
            width = drawable.intrinsicWidth.coerceAtLeast(1),
            height = drawable.intrinsicHeight.coerceAtLeast(1)
        )
        BitmapPainter(bitmap.asImageBitmap())
    }
}
