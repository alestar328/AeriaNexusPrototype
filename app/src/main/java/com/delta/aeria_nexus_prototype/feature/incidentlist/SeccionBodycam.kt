package com.delta.aeria_nexus_prototype.feature.incidentlist

import com.delta.aeria_nexus_prototype.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.delta.aeria_nexus_prototype.data.IncidenteDeBodycam
import com.delta.aeria_nexus_prototype.ui.components.CardSurface
import com.delta.aeria_nexus_prototype.ui.theme.AmarilloAviso
import com.delta.aeria_nexus_prototype.ui.theme.AzulClaro
import com.delta.aeria_nexus_prototype.ui.theme.TextoSecundario
import com.delta.aeria_nexus_prototype.ui.theme.TextoTerciario
import com.delta.aeria_nexus_prototype.ui.theme.VerdeOk

/**
 * Incidentes que la bodycam subio sola a Nexus. Van aparte de los del telefono porque
 * viven en el servidor: sin red se ve la ultima lista y un aviso, nunca una lista vacia falsa.
 */
@Composable
internal fun SeccionBodycam(
    incidentes: List<IncidenteDeBodycam>,
    sinRespuesta: Boolean,
    onRefrescar: () -> Unit,
    onAbrir: (String) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.bodycam_in_nexus),
                color = TextoTerciario,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onRefrescar, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.refresh), color = AzulClaro, fontWeight = FontWeight.Bold)
            }
        }
        if (sinRespuesta) {
            Text(stringResource(R.string.nexus_did_not_answer_this_list_may_be_ou), color = AmarilloAviso, fontSize = 14.sp)
        } else if (incidentes.isEmpty()) {
            Text(stringResource(R.string.no_bodycam_incidents_in_nexus), color = TextoSecundario, fontSize = 14.sp)
        }
        incidentes.forEach { FilaBodycam(it, onClick = { onAbrir(it.id) }) }
    }
}

@Composable
private fun FilaBodycam(incidente: IncidenteDeBodycam, onClick: () -> Unit) {
    // Texto ademas de color: completada o por completar se lee sin distinguir colores.
    val (color, etiqueta) = when {
        incidente.anotado -> VerdeOk to stringResource(R.string.completed_by_you)
        incidente.anotable -> AmarilloAviso to stringResource(R.string.to_complete)
        else -> TextoSecundario to stringResource(R.string.submitted)
    }
    CardSurface(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(onClick = onClick)
            .semantics(mergeDescendants = true) {},
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                "${incidente.incidenteDeCamara} · ${incidente.camara}",
                color = Color.White,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
            )
            Text(
                stringResource(R.string.utc_2, incidente.creadoEn.take(16).replace('T', ' '), incidente.ubicacion.ifBlank { "No location" }),
                color = TextoSecundario,
                fontSize = 14.sp,
            )
            Box(
                modifier = Modifier
                    .padding(top = 6.dp)
                    .background(color.copy(alpha = 0.15f), RoundedCornerShape(4.dp))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            ) {
                Text(etiqueta, color = color, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF080B12)
@Composable
private fun SeccionBodycamPreview() {
    SeccionBodycam(
        incidentes = listOf(
            IncidenteDeBodycam("1", "2026-12-02T10:12:40Z", "", null, "", "BWC-7D6F", "INC_000056", anotable = true, anotado = false),
        ),
        sinRespuesta = false,
        onRefrescar = {},
        onAbrir = {},
    )
}
