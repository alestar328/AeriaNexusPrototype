package com.delta.aeria_nexus_prototype.feature.bodycam

import com.delta.aeria_nexus_prototype.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.delta.aeria_nexus_prototype.data.AccionDeSubida
import com.delta.aeria_nexus_prototype.data.LineasDeSubida
import com.delta.aeria_nexus_prototype.data.ListaDeSubidas
import com.delta.aeria_nexus_prototype.data.ProgresoDeSubida
import com.delta.aeria_nexus_prototype.data.OrdenDeSubida
import com.delta.aeria_nexus_prototype.data.SubidaDeEvidencia
import com.delta.aeria_nexus_prototype.ui.components.CardSurface
import com.delta.aeria_nexus_prototype.ui.theme.AmarilloAviso
import com.delta.aeria_nexus_prototype.ui.theme.AzulClaro
import com.delta.aeria_nexus_prototype.ui.theme.RojoCritico
import com.delta.aeria_nexus_prototype.ui.theme.Superficie
import com.delta.aeria_nexus_prototype.ui.theme.TextoSecundario
import com.delta.aeria_nexus_prototype.ui.theme.TextoTerciario
import com.delta.aeria_nexus_prototype.ui.theme.VerdeOk

/**
 * Subidas de evidencia de la bodycam: que ha llegado, que sigue en cola y que se
 * ha cancelado, con el boton de cancelar y el de devolver a la cola.
 *
 * Cancelar **no borra el video**: lo saca de la cola de reintentos de la unidad.
 * El dialogo de confirmacion lo dice con esas palabras a proposito — si diera a
 * entender que borra, nadie se atreveria a usarlo.
 */
@Composable
fun SubidasBodycamScreen(
    viewModel: SubidasBodycamViewModel,
    onBack: () -> Unit,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    uiState.confirmando?.let { orden ->
        DialogoDeConfirmacion(
            orden = orden,
            onConfirmar = { viewModel.confirmar(orden) },
            onCerrar = viewModel::cerrarConfirmacion,
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Cabecera(onBack = onBack, cargando = uiState.cargando, onRefrescar = viewModel::refrescar)

        uiState.feedback?.let { mensaje ->
            CardSurface(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = mensaje,
                    color = AzulClaro,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(12.dp),
                )
            }
        }

        val lista = uiState.lista
        when {
            !uiState.conectada -> Aviso(stringResource(R.string.bodycam_not_connected_connect_it_to_see))
            lista == null && uiState.cargando -> Aviso(stringResource(R.string.asking_the_camera))
            lista == null -> Aviso(stringResource(R.string.the_camera_has_not_sent_its_list_yet_tap))
            lista.subidas.isEmpty() -> Aviso(stringResource(R.string.no_evidence_on_this_camera))
            else -> FilasDeSubidas(
                lista = lista,
                onAccion = { incidente, accion -> viewModel.pedirConfirmacion(lista, incidente, accion) },
            )
        }
    }
}

@Composable
private fun FilasDeSubidas(lista: ListaDeSubidas, onAccion: (String, AccionDeSubida) -> Unit) {
    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items(lista.subidas, key = { it.id }) { subida ->
            FilaDeSubida(
                subida = subida,
                onCancelar = { onAccion(subida.id, AccionDeSubida.CANCELAR) },
                onReanudar = { onAccion(subida.id, AccionDeSubida.REANUDAR) },
            )
        }
    }
}

@Composable
private fun DialogoDeConfirmacion(orden: OrdenDeSubida, onConfirmar: () -> Unit, onCerrar: () -> Unit) {
    val esCancelar = orden.accion == AccionDeSubida.CANCELAR
    val explicacion = if (esCancelar) {
        stringResource(R.string.it_stops_uploading_and_leaves_the_retry)
    } else {
        // No se dice que no se haya enviado nada: con una unidad antigua, o tras
        // cancelar, la transcripcion puede haberse subido ya.
        stringResource(R.string.the_camera_will_upload_the_video_and_its)
    }
    AlertDialog(
        onDismissRequest = onCerrar,
        containerColor = Superficie,
        title = { Text(if (esCancelar) stringResource(R.string.cancel_upload_2) else stringResource(R.string.queue_again_2), color = Color.White) },
        text = {
            Text(
                stringResource(R.string.camera_incident, orden.camara, orden.incidente, explicacion),
                color = TextoSecundario,
                fontSize = 14.sp,
            )
        },
        confirmButton = {
            TextButton(onClick = onConfirmar) {
                Text(
                    text = if (esCancelar) stringResource(R.string.cancel_upload) else stringResource(R.string.queue_again),
                    color = if (esCancelar) RojoCritico else AzulClaro,
                    fontWeight = FontWeight.Bold,
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onCerrar) {
                Text(if (esCancelar) stringResource(R.string.keep_uploading) else stringResource(R.string.not_now), color = TextoSecundario)
            }
        },
    )
}

@Composable
private fun Cabecera(onBack: () -> Unit, cargando: Boolean, onRefrescar: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(Superficie)
                .clickable(onClick = onBack),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = stringResource(R.string.volver),
                tint = Color.White,
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringResource(R.string.uploads),
                color = Color.White,
                fontSize = 24.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = 2.sp,
            )
            Text(
                text = stringResource(R.string.evidence_waiting_to_reach_nexus),
                color = TextoTerciario,
                fontSize = 12.sp,
            )
        }
        if (cargando) {
            CircularProgressIndicator(modifier = Modifier.size(20.dp), color = AzulClaro)
        } else {
            TextButton(onClick = onRefrescar) {
                Text(stringResource(R.string.refresh), color = AzulClaro, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun Aviso(texto: String) {
    CardSurface(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = texto,
            color = TextoSecundario,
            fontSize = 13.sp,
            modifier = Modifier.padding(16.dp),
        )
    }
}

@Composable
private fun FilaDeSubida(
    subida: SubidaDeEvidencia,
    onCancelar: () -> Unit,
    onReanudar: () -> Unit,
) {
    // Tres estados y no dos: cancelado no es lo mismo que pendiente, y mezclarlos
    // haria pensar que la evidencia se perdio cuando sigue en la camara.
    val progreso = subida.progreso
    val (color, etiqueta) = when {
        subida.entregada -> VerdeOk to stringResource(R.string.delivered)
        subida.cancelada -> AmarilloAviso to stringResource(R.string.cancelled)
        progreso != null -> colorYEtiqueta(progreso)
        else -> AzulClaro to stringResource(R.string.pending)
    }

    CardSurface(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = subida.id,
                    color = Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.size(2.dp))
                Box(
                    modifier = Modifier
                        .background(color.copy(alpha = 0.15f), RoundedCornerShape(4.dp))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                ) {
                    Text(text = etiqueta, color = color, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                }
                if (progreso != null && !subida.entregada) DetalleDeProgreso(progreso, color)
            }
            when {
                // Lo entregado no ofrece nada: ya esta en Nexus y no hay vuelta atras.
                subida.entregada -> Unit
                subida.cancelada -> TextButton(onClick = onReanudar) {
                    Text(stringResource(R.string.queue_again), color = AzulClaro, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
                else -> TextButton(onClick = onCancelar) {
                    Text(stringResource(R.string.cancel), color = RojoCritico, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

// El color nunca va solo: la etiqueta dice el estado con palabras.
@Composable
private fun colorYEtiqueta(progreso: ProgresoDeSubida): Pair<Color, String> = when (progreso.estado) {
    LineasDeSubida.SUBIENDO -> AzulClaro to stringResource(R.string.uploading, progreso.porcentaje)
    LineasDeSubida.REINTENTANDO -> AmarilloAviso to stringResource(R.string.retrying)
    LineasDeSubida.EN_PAUSA -> AmarilloAviso to stringResource(R.string.paused)
    LineasDeSubida.RECHAZADA -> RojoCritico to stringResource(R.string.rejected)
    LineasDeSubida.FALLIDA -> RojoCritico to stringResource(R.string.not_uploaded)
    LineasDeSubida.PREPARANDO -> AzulClaro to stringResource(R.string.preparing_on_camera)
    LineasDeSubida.ESPERANDO_CARGA -> AmarilloAviso to stringResource(R.string.waiting_for_charge)
    else -> AzulClaro to stringResource(R.string.pending)
}

@Composable
private fun DetalleDeProgreso(progreso: ProgresoDeSubida, color: Color) {
    if (progreso.estado == LineasDeSubida.SUBIENDO) {
        Spacer(Modifier.size(6.dp))
        LinearProgressIndicator(
            progress = { progreso.porcentaje / 100f },
            modifier = Modifier.fillMaxWidth(),
            color = color,
        )
    }
    val motivo = LineasDeSubida.textoDelMotivo(progreso.estado, progreso.motivo)
    val detalle = when (progreso.estado) {
        LineasDeSubida.FALLIDA, LineasDeSubida.RECHAZADA -> stringResource(R.string.the_video_stays_on_the_camera, motivo).trimStart('.', ' ')
        else -> motivo
    }
    if (detalle.isNotEmpty()) {
        Spacer(Modifier.size(4.dp))
        Text(text = detalle, color = TextoSecundario, fontSize = 14.sp)
    }
}
