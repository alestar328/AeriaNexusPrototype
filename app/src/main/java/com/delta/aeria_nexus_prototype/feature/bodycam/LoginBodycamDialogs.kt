package com.delta.aeria_nexus_prototype.feature.bodycam

import com.delta.aeria_nexus_prototype.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.delta.aeria_nexus_prototype.ui.theme.AzulClaro
import com.delta.aeria_nexus_prototype.ui.theme.RojoCritico
import com.delta.aeria_nexus_prototype.ui.theme.Superficie
import com.delta.aeria_nexus_prototype.ui.theme.TextoPrincipal
import com.delta.aeria_nexus_prototype.ui.theme.TextoSecundario

/**
 * PIN del agente antes de conectar la bodycam (transport.md §4.5). Es el mismo PIN de la
 * app, con su limite de intentos; no sale del telefono.
 */
@Composable
fun PinParaLaBodycamDialog(
    error: String?,
    onConfirmar: (String) -> Unit,
    onCancelar: () -> Unit,
) {
    var pin by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onCancelar,
        containerColor = Superficie,
        title = { Titulo(stringResource(R.string.bodycam_login)) },
        text = {
            Column {
                Explicacion(stringResource(R.string.enter_your_pin_to_use_the_bodycam))
                OutlinedTextField(
                    value = pin,
                    onValueChange = { nuevo -> pin = nuevo.filter(Char::isDigit).take(12) },
                    label = { Text(stringResource(R.string.pin)) },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                )
                if (error != null) MensajeDeError(error)
            }
        },
        confirmButton = {
            Boton(stringResource(R.string.continue_texto), AzulClaro, enabled = pin.isNotEmpty()) {
                onConfirmar(pin)
                pin = ""
            }
        },
        dismissButton = { Boton(stringResource(R.string.cancel), TextoSecundario, onClick = onCancelar) },
    )
}

/** El codigo de 6 digitos que la W1 ensena en su pantalla. Nunca viaja de la W1 al telefono. */
@Composable
fun CodigoDeLaBodycamDialog(
    codigoIncorrecto: Boolean,
    comprobando: Boolean,
    puedeSaltar: Boolean,
    onEnviar: (String) -> Unit,
    onSaltar: () -> Unit,
) {
    var codigo by remember { mutableStateOf("") }
    AlertDialog(
        // Tocar fuera no lo cierra: sin el codigo (o sin saltarlo) la camara no se ata.
        onDismissRequest = {},
        containerColor = Superficie,
        title = { Titulo(stringResource(R.string.code_on_the_bodycam)) },
        text = {
            Column {
                Explicacion(stringResource(R.string.type_the_6_digit_code_shown_on_the_bodyc))
                OutlinedTextField(
                    value = codigo,
                    onValueChange = { nuevo -> codigo = nuevo.filter(Char::isDigit).take(6) },
                    label = { Text(stringResource(R.string.code)) },
                    singleLine = true,
                    enabled = !comprobando,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                )
                if (codigoIncorrecto) MensajeDeError(stringResource(R.string.wrong_code_check_the_bodycam_screen_and))
            }
        },
        confirmButton = {
            Boton(if (comprobando) stringResource(R.string.checking) else stringResource(R.string.log_in), AzulClaro, enabled = codigo.length == 6 && !comprobando) {
                onEnviar(codigo)
                codigo = ""
            }
        },
        dismissButton = {
            if (puedeSaltar) Boton(stringResource(R.string.skip), TextoSecundario, onClick = onSaltar)
        },
    )
}

@Composable
private fun Titulo(texto: String) {
    Text(text = texto, color = TextoPrincipal, fontSize = 18.sp, fontWeight = FontWeight.Bold)
}

@Composable
private fun Explicacion(texto: String) {
    Text(text = texto, color = TextoSecundario, fontSize = 16.sp)
}

@Composable
private fun MensajeDeError(texto: String) {
    Text(text = texto, color = RojoCritico, fontSize = 14.sp)
}

@Composable
private fun Boton(texto: String, color: androidx.compose.ui.graphics.Color, enabled: Boolean = true, onClick: () -> Unit) {
    TextButton(onClick = onClick, enabled = enabled, modifier = Modifier.heightIn(min = 48.dp)) {
        Text(text = texto, color = if (enabled) color else TextoSecundario, fontWeight = FontWeight.Bold)
    }
}

@Preview
@Composable
private fun CodigoDeLaBodycamDialogPreview() {
    CodigoDeLaBodycamDialog(codigoIncorrecto = true, comprobando = false, puedeSaltar = true, onEnviar = {}, onSaltar = {})
}
