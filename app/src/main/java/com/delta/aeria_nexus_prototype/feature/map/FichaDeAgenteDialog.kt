package com.delta.aeria_nexus_prototype.feature.map

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.delta.aeria_nexus_prototype.data.FichaDeAgente
import com.delta.aeria_nexus_prototype.ui.theme.TextoSecundario

/**
 * Quien es el agente del marcador tocado: nombre, placa y rango, de GET officers/on-duty.
 * Sin ficha (Nexus aun no lo ha contado o no hay red) se dice asi, sin inventar nada.
 */
@Composable
fun FichaDeAgenteDialog(ficha: FichaDeAgente?, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(ficha?.nombre ?: "Unknown officer", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (ficha == null) {
                    Text("No details from Nexus yet.", color = TextoSecundario)
                } else {
                    Text("Badge: ${ficha.placa.ifBlank { "—" }}")
                    Text("Rank: ${ficha.rango.ifBlank { "—" }}")
                    if (ficha.unidad.isNotBlank()) Text("Unit: ${ficha.unidad}", color = TextoSecundario)
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("CLOSE") }
        },
    )
}

/** Una linea para el aviso de SOS: «Rank Name · Badge». */
internal fun lineaDeLaFicha(ficha: FichaDeAgente): String =
    listOf(listOf(ficha.rango, ficha.nombre).filter { it.isNotBlank() }.joinToString(" "), ficha.placa)
        .filter { it.isNotBlank() }
        .joinToString(" · ")

@Preview
@Composable
private fun FichaDeAgenteDialogPreview() {
    FichaDeAgenteDialog(FichaDeAgente("Juan Dela Cruz", "PCpl", "12345", "Station 1", 123, null), onDismiss = {})
}
