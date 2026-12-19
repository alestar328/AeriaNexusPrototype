package com.delta.aeria_nexus_prototype.feature.draftreport

import com.delta.aeria_nexus_prototype.R
import androidx.compose.ui.res.stringResource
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
                text = stringResource(R.string.evidence_items_used, cobertura.incluidas),
                color = TextoPrincipal,
                fontSize = 14.sp,
            )
            cobertura.omitidas.forEach { pieza ->
                LineaDeAviso(stringResource(R.string.not_analyzed, pieza.evidenceId, pieza.tipo, motivoLegible(pieza.motivo)))
            }
            if (cobertura.avisoDeCustodia) {
                LineaDeAviso(stringResource(R.string.some_evidence_does_not_match_the_hash_de))
            }
            if (cobertura.pendientes > 0) {
                LineaDeAviso(stringResource(R.string.not_in_this_draft_yet_new_or_updated_evi, cobertura.pendientes))
            }
            aviso?.let { LineaDeAviso(it) }
            if (cobertura.sePuedeGenerar) {
                Button(
                    onClick = onUpdate,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = AzulPrimario),
                ) {
                    Text(stringResource(R.string.update_draft), fontSize = 14.sp)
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
        title = { Text(stringResource(R.string.update_the_draft)) },
        text = { Text(stringResource(R.string.the_new_draft_will_replace_this_one_and)) },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text(stringResource(R.string.update_draft)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.keep_my_edits)) }
        },
    )
}

@Composable
private fun motivoLegible(motivo: String): String = when (motivo) {
    "unsupported_photo_format" -> "photo format not supported"
    "photo_too_large" -> "photo too large"
    "photo_not_described" -> "the photo could not be analyzed"
    "cannot_open_file" -> "the file could not be opened"
    "indexer_failed", "indexer_rejected", "indexer_upload_failed" -> "the recording could not be analyzed"
    "indexer_timeout" -> "the analysis took too long"
    else -> stringResource(R.string.nothing_usable_was_found)
}

/** Null cuando se acepta: entonces lo que se ve es el progreso del analisis. */
@Composable
fun mensajeDe(respuesta: RespuestaDeGenerar): String? = when (respuesta) {
    RespuestaDeGenerar.ACEPTADA -> null
    RespuestaDeGenerar.BLOQUEADO ->
        stringResource(R.string.this_report_has_already_been_approved_or)
    RespuestaDeGenerar.SIN_EVIDENCIA ->
        stringResource(R.string.none_of_the_uploaded_evidence_can_be_ana)
    RespuestaDeGenerar.NO_SUBIDO ->
        stringResource(R.string.aeriaone_has_no_evidence_for_this_incide)
    RespuestaDeGenerar.SIN_SESION ->
        stringResource(R.string.your_aeriaone_session_can_t_generate_thi)
    RespuestaDeGenerar.ERROR ->
        stringResource(R.string.the_analysis_could_not_be_started_check)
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
