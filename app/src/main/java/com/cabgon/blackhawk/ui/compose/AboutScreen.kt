package com.cabgon.blackhawk.ui.compose

import android.util.TypedValue
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.em
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.cabgon.blackhawk.R

@Composable
internal fun AboutScreen(
    uiState: AboutScreenUiState,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .testTag("about-screen"),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 24.dp)
                .widthIn(max = 640.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.horizontalGradient(
                            listOf(
                                colorResource(R.color.bhm_header_start),
                                colorResource(R.color.bhm_header_end)
                            )
                        )
                    )
                    .padding(22.dp)
                    .testTag("about-header")
            ) {
                Text(
                    text = stringResource(R.string.about_title),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("about-title")
                        .semantics { heading() },
                    style = MaterialTheme.typography.headlineMedium.withHeaderMetrics(),
                    color = colorResource(R.color.bhm_header_on),
                    fontWeight = androidx.compose.ui.text.font.FontWeight.Bold
                )
                Text(
                    text = uiState.versionText,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 12.dp)
                        .testTag("about-version"),
                    style = MaterialTheme.typography.titleMedium.withHeaderMetrics(),
                    color = colorResource(R.color.bhm_header_on)
                )
                Text(
                    text = uiState.buildText,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp)
                        .testTag("about-build"),
                    style = MaterialTheme.typography.bodyMedium.withHeaderMetrics(),
                    color = colorResource(R.color.bhm_header_text_secondary)
                )
            }

            TextButton(
                onClick = onRefresh,
                enabled = !uiState.isRefreshing,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp)
                    .heightIn(min = 48.dp)
                    .wrapContentWidth(Alignment.End)
                    .testTag("about-refresh")
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_refresh_24),
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.about_refresh))
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("about-cards")
            ) {
                uiState.cards.forEachIndexed { index, card ->
                    AboutCard(
                        uiState = card,
                        hostId = index,
                        modifier = Modifier.testTag("about-card-item-$index")
                    )
                }
            }

            uiState.statusMessage?.let { message ->
                Text(
                    text = message,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 12.dp)
                        .testTag("about-status")
                        .semantics {
                            if (uiState.statusIsLive) {
                                liveRegion = LiveRegionMode.Polite
                            }
                        },
                    color = colorResource(R.color.bhm_text_secondary),
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }
    }
}

@Composable
private fun TextStyle.withHeaderMetrics(): TextStyle {
    val metrics = LocalResources.current.displayMetrics
    val density = LocalDensity.current
    fun platformSize(size: TextUnit) = with(density) {
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, size.value, metrics).toSp()
    }
    return copy(fontSize = platformSize(fontSize), lineHeight = platformSize(lineHeight))
        .withXmlMetrics(
            density,
            tracking = if (letterSpacing.isSp) {
                (letterSpacing.value / fontSize.value).em
            } else {
                letterSpacing
            }
        )
}

private val previewCards = listOf(
    AboutCardUiState(
        title = "Cuenta activa",
        iconKey = AboutCardIconKey.ACCOUNT,
        rows = listOf(
            AboutInfoRowUiState("Nombre", "Tripulación de mantenimiento"),
            AboutInfoRowUiState("Grado", "Capitán"),
            AboutInfoRowUiState("Matrícula", "BHM-042")
        )
    ),
    AboutCardUiState(
        title = "Contenido sin conexión",
        iconKey = AboutCardIconKey.MANUALS,
        note = "Paquete activo",
        rows = listOf(
            AboutInfoRowUiState("Catálogo", "Versión OTA 42 verificada"),
            AboutInfoRowUiState("Manuales disponibles", "12 de 12")
        ),
        available = 12,
        total = 12
    )
)

@Preview(showBackground = true, widthDp = 360, heightDp = 800)
@Composable
private fun AboutScreenPreview() {
    BhmTheme {
        AboutScreen(
            uiState = AboutScreenUiState(
                versionText = "Versión 6.11.11",
                buildText = "Compilación 61111",
                cards = previewCards
            ),
            onRefresh = {}
        )
    }
}

@Preview(showBackground = true, widthDp = 360, heightDp = 800)
@Composable
private fun AboutScreenLoadingPreview() {
    BhmTheme {
        AboutScreen(
            uiState = AboutScreenUiState(
                versionText = "Versión 6.11.11",
                buildText = "Compilación 61111",
                cards = previewCards.take(1),
                statusMessage = "Consultando el almacenamiento del dispositivo…",
                statusIsLive = true,
                isRefreshing = true
            ),
            onRefresh = {}
        )
    }
}
