package com.delta.aeria_nexus_prototype.feature.bodycampin

import com.delta.aeria_nexus_prototype.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.delta.aeria_nexus_prototype.data.identity.PinDeBodycam
import com.delta.aeria_nexus_prototype.ui.components.PinDots
import com.delta.aeria_nexus_prototype.ui.components.TecladoPin
import com.delta.aeria_nexus_prototype.ui.theme.AeriaNexusPrototypeTheme
import com.delta.aeria_nexus_prototype.ui.theme.FondoBase
import com.delta.aeria_nexus_prototype.ui.theme.RojoSuave
import com.delta.aeria_nexus_prototype.ui.theme.TextoPrincipal
import com.delta.aeria_nexus_prototype.ui.theme.TextoSecundario
import com.delta.aeria_nexus_prototype.ui.theme.TextoTerciario
import com.delta.aeria_nexus_prototype.ui.theme.VerdeOk

/**
 * PIN de bodycam: mismo teclado y mismos puntos que el PIN del telefono, en dos pasos
 * (PIN y repetir PIN). El texto deja claro que son PIN distintos.
 */
@Composable
fun BodycamPinScreen(viewModel: BodycamPinViewModel, onBack: () -> Unit) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    BodycamPinContent(
        uiState = uiState,
        onDigito = viewModel::escribirDigito,
        onBorrar = viewModel::borrarDigito,
        onBack = onBack,
    )
}

@Composable
private fun BodycamPinContent(
    uiState: BodycamPinUiState,
    onDigito: (Char) -> Unit,
    onBorrar: () -> Unit,
    onBack: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(FondoBase)
            .padding(horizontal = 24.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val resultado = uiState.resultado
        if (uiState.paso == PasoPinBodycam.HECHO && resultado != null) {
            PinFijado(resultado, onBack)
            return@Column
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = stringResource(R.string.bodycam_pin),
                color = TextoTerciario,
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace,
                letterSpacing = 3.sp,
            )
            Spacer(Modifier.height(12.dp))
            Text(
                text = if (uiState.paso == PasoPinBodycam.NUEVO) stringResource(R.string.choose_bodycam_pin) else stringResource(R.string.repeat_bodycam_pin),
                color = TextoPrincipal,
                fontSize = 22.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = 1.sp,
            )
            Spacer(Modifier.height(10.dp))
            Text(
                text = stringResource(R.string.this_pin_is_for_signing_in_on_the_bodyca),
                color = TextoSecundario,
                fontSize = 15.sp,
                lineHeight = 22.sp,
                textAlign = TextAlign.Center,
            )
        }

        if (uiState.paso == PasoPinBodycam.ENVIANDO) {
            CircularProgressIndicator(modifier = Modifier.padding(bottom = 16.dp))
        }
        PinDots(
            longitud = uiState.digitos.length,
            enFallo = uiState.error != null,
            confirmado = uiState.paso == PasoPinBodycam.CONFIRMAR,
        )
        // Altura fija: el teclado no salta cuando aparece o desaparece el mensaje.
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp)
                .padding(vertical = 14.dp),
            contentAlignment = Alignment.Center,
        ) {
            uiState.error?.let {
                Text(
                    text = it,
                    color = RojoSuave,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                )
            }
        }
        TecladoPin(
            habilitado = uiState.paso != PasoPinBodycam.ENVIANDO,
            onDigito = onDigito,
            onBorrar = onBorrar,
        )
    }
}

@Composable
private fun PinFijado(resultado: PinDeBodycam, onBack: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = VerdeOk, modifier = Modifier.size(64.dp))
        Spacer(Modifier.height(16.dp))
        Text(stringResource(R.string.pin_set), color = TextoPrincipal, fontSize = 22.sp, fontWeight = FontWeight.Black)
        resultado.fijadoEn?.let {
            Spacer(Modifier.height(8.dp))
            Text(stringResource(R.string.set_on, PinDeBodycam.fechaLegible(it)), color = TextoSecundario, fontSize = 15.sp)
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.use_it_with_your_badge_number_on_the_bod),
            color = TextoSecundario,
            fontSize = 15.sp,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(24.dp))
        Button(onClick = onBack, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
            Text(stringResource(R.string.done), fontWeight = FontWeight.Bold)
        }
    }
}

@Preview
@Composable
private fun BodycamPinErrorPreview() {
    AeriaNexusPrototypeTheme {
        BodycamPinContent(
            uiState = BodycamPinUiState(error = "PIN too weak: avoid repeated digits or sequences."),
            onDigito = {},
            onBorrar = {},
            onBack = {},
        )
    }
}

@Preview
@Composable
private fun BodycamPinDonePreview() {
    AeriaNexusPrototypeTheme {
        BodycamPinContent(
            uiState = BodycamPinUiState(
                paso = PasoPinBodycam.HECHO,
                resultado = PinDeBodycam(true, "2026-12-09T13:05:00Z", null),
            ),
            onDigito = {},
            onBorrar = {},
            onBack = {},
        )
    }
}
