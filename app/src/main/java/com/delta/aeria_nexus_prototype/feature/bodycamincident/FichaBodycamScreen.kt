package com.delta.aeria_nexus_prototype.feature.bodycamincident

import com.delta.aeria_nexus_prototype.ui.textos.texto
import com.delta.aeria_nexus_prototype.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.delta.aeria_nexus_prototype.data.FicheroDeEvidencia
import com.delta.aeria_nexus_prototype.data.model.EvidenceClass
import com.delta.aeria_nexus_prototype.data.model.Priority
import com.delta.aeria_nexus_prototype.ui.components.CardSurface
import com.delta.aeria_nexus_prototype.ui.theme.AmarilloAviso
import com.delta.aeria_nexus_prototype.ui.theme.AzulClaro
import com.delta.aeria_nexus_prototype.ui.theme.AzulPrimario
import com.delta.aeria_nexus_prototype.ui.theme.TextoSecundario
import com.delta.aeria_nexus_prototype.ui.theme.TextoTerciario

@Composable
fun FichaBodycamScreen(viewModel: FichaBodycamViewModel, onBack: () -> Unit) {
    val estado by viewModel.uiState.collectAsStateWithLifecycle()
    FichaBodycamContent(
        estado = estado,
        acciones = AccionesDeFicha(
            onBack = onBack,
            onPrioridad = viewModel::onPrioridad,
            onUbicacion = viewModel::onUbicacion,
            onMiUbicacion = viewModel::usarMiUbicacion,
            onNarrativa = viewModel::onNarrativa,
            onTestigos = viewModel::onTestigos,
            onClasificar = viewModel::onClasificar,
            onGuardar = viewModel::guardar,
            onReintentar = viewModel::cargar,
        ),
    )
}

/** Agrupa los eventos para que el contenido se pueda previsualizar sin ViewModel. */
class AccionesDeFicha(
    val onBack: () -> Unit = {},
    val onPrioridad: (Priority) -> Unit = {},
    val onUbicacion: (String) -> Unit = {},
    val onMiUbicacion: () -> Unit = {},
    val onNarrativa: (String) -> Unit = {},
    val onTestigos: (Int) -> Unit = {},
    val onClasificar: (String, EvidenceClass) -> Unit = { _, _ -> },
    val onGuardar: () -> Unit = {},
    val onReintentar: () -> Unit = {},
)

@Composable
private fun FichaBodycamContent(estado: FichaBodycamUiState, acciones: AccionesDeFicha) {
    val editable = estado.incidente?.anotable == true
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Cabecera(estado, acciones.onBack)
        when {
            estado.cargando -> Aviso(stringResource(R.string.loading_from_nexus), TextoSecundario)
            estado.errorDeCarga -> {
                Aviso(stringResource(R.string.nexus_did_not_answer_the_video_is_safe_i), AmarilloAviso)
                OutlinedButton(onClick = acciones.onReintentar, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.try_again)) }
            }
            !editable -> Aviso(stringResource(R.string.already_submitted_it_can_no_longer_be_ch), AmarilloAviso)
        }
        estado.mensaje?.let { Aviso(it, if (estado.guardada) AzulClaro else AmarilloAviso) }
        if (!estado.cargando) Formulario(estado, acciones, editable)
    }
}

@Composable
private fun Formulario(estado: FichaBodycamUiState, acciones: AccionesDeFicha, editable: Boolean) {
    Seccion(stringResource(R.string.priority))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Priority.entries.forEach { p ->
            Opcion(p.texto(), elegida = estado.prioridad == p, activa = editable, modifier = Modifier.weight(1f)) { acciones.onPrioridad(p) }
        }
    }
    Seccion(stringResource(R.string.location_2))
    OutlinedTextField(
        value = estado.ubicacion,
        onValueChange = acciones.onUbicacion,
        enabled = editable,
        placeholder = { Text(stringResource(R.string.address_or_place)) },
        modifier = Modifier.fillMaxWidth(),
    )
    OutlinedButton(
        onClick = acciones.onMiUbicacion,
        enabled = editable && !estado.buscandoUbicacion,
        modifier = Modifier.heightIn(min = 48.dp),
    ) { Text(if (estado.buscandoUbicacion) stringResource(R.string.locating) else stringResource(R.string.use_my_location)) }
    Seccion(stringResource(R.string.narrative))
    OutlinedTextField(
        value = estado.narrativa,
        onValueChange = acciones.onNarrativa,
        enabled = editable,
        placeholder = { Text(stringResource(R.string.what_happened)) },
        minLines = 4,
        modifier = Modifier.fillMaxWidth(),
    )
    Seccion(stringResource(R.string.witnesses))
    Testigos(estado.testigos, editable, acciones.onTestigos)
    Seccion(stringResource(R.string.video_classification))
    if (estado.ficheros.isEmpty()) Text(stringResource(R.string.no_evidence_video_in_nexus_yet), color = TextoSecundario, fontSize = 14.sp)
    estado.ficheros.forEach { f ->
        FilaDeFichero(f, estado.clasificaciones[f.id], editable) { acciones.onClasificar(f.id, it) }
    }
    Button(
        onClick = acciones.onGuardar,
        enabled = estado.puedeGuardar,
        colors = ButtonDefaults.buttonColors(containerColor = AzulPrimario),
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
    ) { Text(if (estado.guardando) stringResource(R.string.saving) else stringResource(R.string.save_to_nexus), fontWeight = FontWeight.Bold) }
    if (editable && estado.ubicacion.isBlank()) {
        Text(stringResource(R.string.location_is_required_to_save), color = TextoSecundario, fontSize = 14.sp)
    }
}

@Composable
private fun Cabecera(estado: FichaBodycamUiState, onBack: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack, modifier = Modifier.heightIn(min = 48.dp)) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.volver), tint = Color.White)
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(stringResource(R.string.bodycam_incident), color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Black)
            estado.incidente?.let {
                Text(stringResource(R.string.utc, it.camara, it.incidenteDeCamara, it.creadoEn.take(16).replace('T', ' ')), color = TextoTerciario, fontSize = 14.sp)
            }
        }
    }
}

@Composable
private fun Testigos(cuantos: Int, editable: Boolean, onCambio: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedButton(onClick = { onCambio(-1) }, enabled = editable && cuantos > 0, modifier = Modifier.heightIn(min = 48.dp)) { Text("−") }
        Text("$cuantos", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        OutlinedButton(onClick = { onCambio(1) }, enabled = editable, modifier = Modifier.heightIn(min = 48.dp)) { Text("+") }
    }
}

@Composable
private fun FilaDeFichero(fichero: FicheroDeEvidencia, clase: EvidenceClass?, editable: Boolean, onElegir: (EvidenceClass) -> Unit) {
    var abierto by remember { mutableStateOf(false) }
    CardSurface(modifier = Modifier.fillMaxWidth()) {
        Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(fichero.etiqueta.ifBlank { stringResource(R.string.bodycam_video) }, color = Color.White, fontSize = 15.sp, modifier = Modifier.weight(1f))
            Box {
                TextButton(onClick = { abierto = true }, enabled = editable, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(clase?.texto() ?: stringResource(R.string.classify), color = AzulClaro, fontWeight = FontWeight.Bold)
                }
                DropdownMenu(expanded = abierto, onDismissRequest = { abierto = false }) {
                    EvidenceClass.entries.forEach { c ->
                        DropdownMenuItem(text = { Text(c.texto()) }, onClick = { abierto = false; onElegir(c) })
                    }
                }
            }
        }
    }
}

@Composable
private fun Opcion(texto: String, elegida: Boolean, activa: Boolean, modifier: Modifier, onClick: () -> Unit) {
    // La elegida lleva relleno y marca, no solo otro color.
    if (elegida) {
        Button(onClick = onClick, enabled = activa, modifier = modifier.heightIn(min = 48.dp)) { Text("✓ $texto", fontSize = 13.sp) }
    } else {
        OutlinedButton(onClick = onClick, enabled = activa, modifier = modifier.heightIn(min = 48.dp)) { Text(texto, fontSize = 13.sp) }
    }
}

@Composable
private fun Seccion(texto: String) {
    Text(texto, color = TextoTerciario, fontSize = 14.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
}

@Composable
private fun Aviso(texto: String, color: Color) {
    CardSurface(modifier = Modifier.fillMaxWidth()) {
        Text(texto, color = color, fontSize = 14.sp, modifier = Modifier.padding(12.dp))
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF080B12)
@Composable
private fun FichaBodycamPreview() {
    FichaBodycamContent(
        estado = FichaBodycamUiState(
            cargando = false,
            incidente = com.delta.aeria_nexus_prototype.data.IncidenteDeBodycam(
                "1", "2026-12-02T10:12:40Z", "", null, "", "BWC-7D6F", "INC_000056", anotable = true, anotado = false,
            ),
            ficheros = listOf(FicheroDeEvidencia("f1", "Bodycam video", null)),
        ),
        acciones = AccionesDeFicha(),
    )
}
