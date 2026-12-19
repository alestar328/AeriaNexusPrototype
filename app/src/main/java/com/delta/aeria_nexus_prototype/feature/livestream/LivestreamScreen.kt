package com.delta.aeria_nexus_prototype.feature.livestream

import com.delta.aeria_nexus_prototype.R
import androidx.compose.ui.res.stringResource
import android.Manifest
import android.view.TextureView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.delta.aeria_nexus_prototype.data.model.AgentIdCard
import com.delta.aeria_nexus_prototype.ui.components.PttToggleButton
import com.delta.aeria_nexus_prototype.ui.theme.RojoCritico
import com.delta.aeria_nexus_prototype.ui.theme.TextoSecundario
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Pantalla de livestream del SOS, a pantalla completa sobre fondo negro.
 * Emisor: previsualiza su propia camara mientras se publica al canal, puede
 * cerrar su micro o dejar de oir a los demas, y cancelar el SOS. Receptor: ve en
 * vivo la camara del emisor, puede silenciarla en su telefono, le contesta con
 * el PTT conmutador y ve un aviso de "Signal cut" si este corta la senal.
 */
@Composable
fun LivestreamScreen(
    viewModel: LivestreamViewModel,
    onClose: () -> Unit,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val pttActivo by viewModel.pttActivo.collectAsStateWithLifecycle()
    val pttPisadoPor by viewModel.pttPisadoPor.collectAsStateWithLifecycle()
    val directoSilenciado by viewModel.directoSilenciado.collectAsStateWithLifecycle()
    val microCerrado by viewModel.microCerrado.collectAsStateWithLifecycle()
    val entranteSilenciado by viewModel.entranteSilenciado.collectAsStateWithLifecycle()

    // Sin microfono se pide al pulsar. Al concederlo NO se abre solo: abrir el
    // micro tiene que ser siempre un gesto del agente, no el efecto de un dialogo.
    val pttPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { }

    // Si el emisor cancela su SOS desde otra pantalla, esta ya no tiene sentido.
    LaunchedEffect(uiState.sosActive) {
        if (viewModel.isBroadcaster && !uiState.sosActive) onClose()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
    ) {
        AndroidView(
            factory = { contexto ->
                TextureView(contexto).also { viewModel.attachVideo(it) }
            },
            modifier = Modifier.fillMaxSize(),
        )

        TopBar(isBroadcaster = viewModel.isBroadcaster, onClose = onClose) {
            if (!viewModel.isBroadcaster) {
                BotonSilenciarDirecto(
                    silenciado = directoSilenciado,
                    onClick = viewModel::alternarSilencioDirecto,
                )
            }
        }

        viewModel.agent?.let { agente ->
            AgentInfoCard(
                agent = agente,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    // La tarjeta sube para no tapar los controles de abajo.
                    .padding(start = 16.dp, bottom = if (viewModel.isBroadcaster) 196.dp else 128.dp),
            )
        }

        val posicionControles = Modifier
            .align(Alignment.BottomCenter)
            .padding(horizontal = 16.dp, vertical = 32.dp)
        if (viewModel.isBroadcaster) {
            ControlesDelEmisor(
                microCerrado = microCerrado,
                entranteSilenciado = entranteSilenciado,
                onAlternarMicro = viewModel::alternarMicro,
                onAlternarEntrante = viewModel::alternarSilencioEntrante,
                onCancelarSos = viewModel::cancelSos,
                modifier = posicionControles,
            )
        } else {
            PttToggleButton(
                activo = pttActivo,
                pisadoPor = pttPisadoPor,
                onClick = {
                    if (pttActivo || viewModel.tienePermisoMicrofono()) {
                        viewModel.alternarPtt()
                    } else {
                        pttPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    }
                },
                fondoEnReposo = Color.Black.copy(alpha = 0.6f),
                modifier = posicionControles,
            )
        }

        if (uiState.signalCutAtMillis != null) {
            SignalCutNotice(
                cutAtMillis = uiState.signalCutAtMillis ?: 0L,
                latitude = uiState.signalCutLatitude,
                longitude = uiState.signalCutLongitude,
                onClose = onClose,
                modifier = Modifier.align(Alignment.Center),
            )
        }
    }
}

@Composable
private fun TopBar(
    isBroadcaster: Boolean,
    onClose: () -> Unit,
    accionDerecha: @Composable () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.5f))
                .clickable(onClick = onClose),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = stringResource(R.string.back),
                tint = Color.White,
            )
        }
        Spacer(Modifier.width(12.dp))
        LiveBadge(text = if (isBroadcaster) stringResource(R.string.sos_broadcasting) else stringResource(R.string.live_emergency))
        Spacer(Modifier.weight(1f))
        accionDerecha()
    }
}

/** Distintivo rojo parpadeante: deja claro que la transmision esta en vivo. */
@Composable
private fun LiveBadge(text: String) {
    val parpadeo by rememberInfiniteTransition(label = "liveParpadeo").animateFloat(
        initialValue = 1f,
        targetValue = 0.45f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 700),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "liveParpadeo",
    )
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(20.dp))
            .background(Color.Black.copy(alpha = 0.5f))
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .alpha(parpadeo)
                .background(RojoCritico, CircleShape),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = text,
            color = Color.White,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.sp,
        )
    }
}

/**
 * Ficha del agente que se ve en el video: nombre, placa, rango y tipo de
 * sangre, este ultimo critico si hay que asistirlo herido.
 */
@Composable
private fun AgentInfoCard(agent: AgentIdCard, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(Color.Black.copy(alpha = 0.6f))
            .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        Text(
            text = "${agent.firstName} ${agent.lastName}".trim().uppercase(),
            color = Color.White,
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.sp,
        )
        Spacer(Modifier.height(6.dp))
        // Lo que AeriaOne no da (el grupo sanguineo, hoy) no se pinta vacio.
        listOf(stringResource(R.string.badge) to agent.badgeNumber, stringResource(R.string.rank) to agent.rank, stringResource(R.string.blood_type) to agent.bloodType)
            .filter { (_, valor) -> valor.isNotBlank() }
            .forEach { (etiqueta, valor) -> AgentDataRow(label = etiqueta, value = valor) }
    }
}

@Composable
private fun AgentDataRow(label: String, value: String) {
    Row {
        Text(text = "$label:", color = TextoSecundario, fontSize = 13.sp)
        Spacer(Modifier.width(6.dp))
        Text(
            text = value,
            color = Color.White,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
private fun SignalCutNotice(
    cutAtMillis: Long,
    latitude: Double?,
    longitude: Double?,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val hora = Instant.ofEpochMilli(cutAtMillis)
        .atZone(ZoneId.systemDefault())
        .format(DateTimeFormatter.ofPattern("HH:mm:ss"))
    val posicion = if (latitude != null && longitude != null) {
        "%.5f, %.5f".format(latitude, longitude)
    } else {
        stringResource(R.string.unknown)
    }

    Column(
        modifier = modifier
            .padding(horizontal = 32.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(Color.Black.copy(alpha = 0.85f))
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = stringResource(R.string.signal_cut),
            color = RojoCritico,
            fontSize = 20.sp,
            fontWeight = FontWeight.Black,
            letterSpacing = 2.sp,
        )
        Spacer(Modifier.height(10.dp))
        Text(
            text = stringResource(R.string.the_agent_cut_the_signal_at_last_locatio, hora, posicion),
            color = TextoSecundario,
            fontSize = 14.sp,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(18.dp))
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(12.dp))
                .background(Color.White.copy(alpha = 0.12f))
                .clickable(onClick = onClose)
                .padding(horizontal = 28.dp, vertical = 10.dp),
        ) {
            Text(stringResource(R.string.close), color = Color.White, fontWeight = FontWeight.Bold)
        }
    }
}
