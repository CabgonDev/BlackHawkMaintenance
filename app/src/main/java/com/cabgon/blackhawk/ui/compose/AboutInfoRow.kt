package com.cabgon.blackhawk.ui.compose

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import kotlin.math.roundToInt

internal fun TextStyle.withXmlMetrics(
    density: Density,
    tracking: TextUnit = letterSpacing
): TextStyle = with(density) {
    val fontSizePx = fontSize.toPx().roundToInt().toFloat()
    val lineHeightPx = lineHeight.toPx().roundToInt()
    copy(
        fontSize = fontSizePx.toSp(),
        lineHeight = (lineHeightPx / fontSizePx).em,
        letterSpacing = tracking,
        platformStyle = PlatformTextStyle(includeFontPadding = true),
        lineHeightStyle = LineHeightStyle(
            alignment = LineHeightStyle.Alignment.Bottom,
            trim = LineHeightStyle.Trim.Both
        ),
        lineBreak = LineBreak.Paragraph
    )
}

@Composable
internal fun aboutBodyMediumStyle(): TextStyle =
    MaterialTheme.typography.bodyMedium.withXmlMetrics(LocalDensity.current, 0.01785714.em)

@Composable
internal fun AboutInfoRow(
    uiState: AboutInfoRowUiState,
    showDivider: Boolean,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    Column(modifier.fillMaxWidth()) {
        if (showDivider) {
            Spacer(Modifier.height(12.dp))
            Spacer(
                Modifier.fillMaxWidth()
                    .height(1.dp)
                    .background(MaterialTheme.colorScheme.outlineVariant)
            )
        }
        Spacer(Modifier.height(12.dp))
        Text(
            text = uiState.label,
            modifier = Modifier.fillMaxWidth(),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = aboutBodyMediumStyle()
        )
        Spacer(Modifier.height(3.dp))
        Text(
            text = uiState.value,
            modifier = Modifier.fillMaxWidth(),
            color = MaterialTheme.colorScheme.onSurface,
            style = MaterialTheme.typography.titleSmall.withXmlMetrics(
                density = density,
                tracking = 0.00714286.em
            )
        )
    }
}

@Composable
internal fun AboutInfoRows(
    rows: List<AboutInfoRowUiState>,
    modifier: Modifier = Modifier
) {
    Column(modifier.fillMaxWidth()) {
        rows.forEachIndexed { index, row ->
            AboutInfoRow(
                uiState = row,
                showDivider = index > 0,
                modifier = Modifier.testTag("about-row-$index")
            )
        }
    }
}
