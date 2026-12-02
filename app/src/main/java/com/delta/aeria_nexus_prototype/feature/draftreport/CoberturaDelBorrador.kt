package com.delta.aeria_nexus_prototype.feature.draftreport

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.delta.aeria_nexus_prototype.data.CoberturaDelInforme
import com.delta.aeria_nexus_prototype.data.PiezaOmitida
import com.delta.aeria_nexus_prototype.data.RespuestaDeGenerar
import com.delta.aeria_nexus_prototype.ui.components.CardSurface
import com.delta.aeria_nexus_prototype.ui.theme.AmbarRevision
import com.delta.aeria_nexus_prototype.ui.theme.AzulPrimario
import com.delta.aeria_nexus_prototype.ui.theme.Superficie
import com.delta.aeria_nexus_prototype.ui.theme.TextoPrincipal
import com.delta.aeria_nexus_prototype.ui.theme.TextoSecundario

/** De que evidencia sale el borrador, que falta y, si hay algo nuevo, el boton de actualizarlo. */
@Composable
fun CoberturaDelBorrador(
    cobertura: CoberturaDelInforme,
    aviso: String?,
    onUpdate: () -> Unit,
) {
    CardSurface(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "Evidence items used: ${cobertura.incluidas}",
                color = TextoPrincipal,
                fontSize = 14.sp,
            )
            cobertura.omitidas.forEach { pieza ->
                LineaDeAviso("${pieza.evidenceId} (${pieza.tipo}) not analyzed: ${motivoLegible(pieza.motivo)}")
            }
            if (cobertura.avisoDeCustodia) {
                LineaDeAviso("Some evidence does not match the hash declared by its device. Tell your supervisor.")
            }
            if (cobertura.pendientes > 0) {
                LineaDeAviso("Not in this draft yet: ${cobertura.pendientes} new or updated evidence item(s).")
            }
            aviso?.let { LineaDeAviso(it) }
            if (cobertura.sePuedeGenerar) {
                Button(
                    onClick = onUpdate,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = AzulPrimario),
                ) {
                    Text("Update draft", fontSize = 14.sp)
                }
            }
        }
    }
}

@Composable
private fun LineaDeAviso(texto: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(
            Icons.Filled.Warning,
            contentDescription = null,
            tint = AmbarRevision,
            modifier = Modifier.size(18.dp),
        )
        Text(text = texto, color = TextoSecundario, fontSize = 14.sp, lineHeight = 20.sp)
    }
}

/** Solo sale si el agente cambio algo: actualizar el borrador descarta esos cambios. */
@Composable
fun ConfirmarActualizacionDialog(onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Superficie,
        title = { Text("Update the draft?") },
        text = { Text("The new draft will replace this one and your edits will be lost.") },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text("Update draft") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Keep my edits") }
        },
    )
}

private fun motivoLegible(motivo: String): String = when (motivo) {
    "unsupported_photo_format" -> "photo format not supported"
    "photo_too_large" -> "photo too large"
    "photo_not_described" -> "the photo could not be analyzed"
    "cannot_open_file" -> "the file could not be opened"
    "indexer_failed", "indexer_rejected", "indexer_upload_failed" -> "the recording could not be analyzed"
    "indexer_timeout" -> "the analysis took too long"
    else -> "nothing usable was found"
}

/** Null cuando se acepta: entonces lo que se ve es el progreso del analisis. */
fun mensajeDe(respuesta: RespuestaDeGenerar): String? = when (respuesta) {
    RespuestaDeGenerar.ACEPTADA -> null
    RespuestaDeGenerar.BLOQUEADO ->
        "This report has already been approved or submitted and can't be generated again."
    RespuestaDeGenerar.SIN_EVIDENCIA ->
        "None of the uploaded evidence can be analyzed yet. Check that the uploads have finished."
    RespuestaDeGenerar.NO_SUBIDO ->
        "AeriaOne has no evidence for this incident yet. Check that the upload has finished."
    RespuestaDeGenerar.SIN_SESION ->
        "Your AeriaOne session can't generate this report. Unlock the app again and retry."
    RespuestaDeGenerar.ERROR ->
        "The analysis could not be started. Check the connection and try again."
}

@Preview
@Composable
private fun CoberturaDelBorradorPreview() {
    CoberturaDelBorrador(
        cobertura = CoberturaDelInforme(
            incluidas = 3,
            pendientes = 1,
            omitidas = listOf(PiezaOmitida("E4", "photo", "unsupported_photo_format")),
            sePuedeGenerar = true,
            avisoDeCustodia = false,
        ),
        aviso = null,
        onUpdate = {},
    )
}
