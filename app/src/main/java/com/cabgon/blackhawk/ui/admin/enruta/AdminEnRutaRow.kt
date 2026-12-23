package com.cabgon.blackhawk.ui.admin.enruta

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.res.ResourcesCompat
import androidx.compose.ui.res.colorResource
import com.cabgon.blackhawk.R
import com.cabgon.blackhawk.ui.compose.BhmTheme
import kotlin.math.roundToInt

@Composable
internal fun AdminEnRutaRow(
    uiState: AdminEnRutaRowUiState,
    onOpen: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val legacyTextColor = colorResource(R.color.admin_audit_text)
    val dialogFrame = remember(context) {
        runCatching {
            ResourcesCompat.getDrawable(
                context.resources,
                android.R.drawable.dialog_holo_light_frame,
                context.theme,
            )
        }.getOrNull()
    }

    Column(
        modifier = modifier.fillMaxWidth(),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .drawBehind {
                    dialogFrame?.let { frame ->
                        frame.setBounds(
                            0,
                            0,
                            size.width.roundToInt(),
                            size.height.roundToInt(),
                        )
                        drawIntoCanvas { canvas ->
                            frame.draw(canvas.nativeCanvas)
                        }
                    }
                },
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
            ) {
                Text(
                    text = uiState.title,
                    modifier = Modifier.fillMaxWidth(),
                    color = legacyTextColor,
                    style = TextStyle(
                        fontSize = 16.sp,
                        lineHeight = 19.sp,
                        fontWeight = FontWeight.Bold,
                        platformStyle = PlatformTextStyle(includeFontPadding = true),
                        lineBreak = LineBreak.Paragraph,
                        lineHeightStyle = LineHeightStyle(
                            alignment = LineHeightStyle.Alignment.Bottom,
                            trim = LineHeightStyle.Trim.Both,
                        ),
                    ),
                )
                Text(
                    text = uiState.subtitle,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    color = legacyTextColor,
                    style = TextStyle(
                        fontSize = 13.sp,
                        lineHeight = 15.33.sp,
                        platformStyle = PlatformTextStyle(includeFontPadding = true),
                        lineBreak = LineBreak.Paragraph,
                        lineHeightStyle = LineHeightStyle(
                            alignment = LineHeightStyle.Alignment.Bottom,
                            trim = LineHeightStyle.Trim.Both,
                        ),
                    ),
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 10.dp),
                ) {
                    TextButton(
                        onClick = onOpen,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp),
                    ) {
                        Text(text = uiState.openLabel)
                    }
                    if (uiState.showDelete) {
                        Spacer(modifier = Modifier.width(10.dp))
                        TextButton(
                            onClick = onDelete,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp),
                        ) {
                            Text(text = uiState.deleteLabel)
                        }
                    }
                }
            }
        }
    }
}

@Preview(showBackground = true, widthDp = 360)
@Composable
private fun AdminEnRutaRowPreview() {
    BhmTheme {
        AdminEnRutaRow(
            uiState = AdminEnRutaRowUiState(
                title = "1101 · Cat A",
                subtitle = "Ubicación: Hangar · Última edición: 2026-12-22 10:30",
                openLabel = "Abrir",
                deleteLabel = "Borrar",
                showDelete = true,
            ),
            onOpen = {},
            onDelete = {},
        )
    }
}

@Preview(showBackground = true, widthDp = 360)
@Composable
private fun AdminEnRutaRowWithoutDeletePreview() {
    BhmTheme {
        AdminEnRutaRow(
            uiState = AdminEnRutaRowUiState(
                title = "1102 · Cat —",
                subtitle = "Ubicación: — · Última edición: —",
                openLabel = "Abrir",
                deleteLabel = "Borrar",
                showDelete = false,
            ),
            onOpen = {},
            onDelete = {},
        )
    }
}
