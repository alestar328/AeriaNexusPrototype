package com.delta.aeria_nexus_prototype.feature.bodycam

import com.delta.aeria_nexus_prototype.R
import androidx.compose.ui.res.stringResource
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.delta.aeria_nexus_prototype.data.BodycamRepository
import com.delta.aeria_nexus_prototype.data.BodycamState
import com.delta.aeria_nexus_prototype.data.DispositivoCercano
import com.delta.aeria_nexus_prototype.data.EstadoDelLogin
import com.delta.aeria_nexus_prototype.data.LoginDeBodycam
import com.delta.aeria_nexus_prototype.ui.components.AppScaffold
import com.delta.aeria_nexus_prototype.ui.components.CardSurface
import com.delta.aeria_nexus_prototype.ui.components.DeviceActionButton
import com.delta.aeria_nexus_prototype.ui.theme.AmarilloAviso
import com.delta.aeria_nexus_prototype.ui.theme.AzulClaro
import com.delta.aeria_nexus_prototype.ui.theme.AzulOscuroPanel
import com.delta.aeria_nexus_prototype.ui.theme.AzulPrimario
import com.delta.aeria_nexus_prototype.ui.theme.RojoCritico
import com.delta.aeria_nexus_prototype.ui.theme.Superficie
import com.delta.aeria_nexus_prototype.ui.theme.TextoSecundario
import com.delta.aeria_nexus_prototype.ui.theme.TextoTerciario
import com.delta.aeria_nexus_prototype.ui.theme.VerdeOk

/**
 * Controlador remoto de la bodycam. Livestream (con semantica de SOS: alerta
 * a todas las unidades), foto y grabacion local, mas conexion Bluetooth.
 */
@Composable
fun BodycamControllerScreen(
    viewModel: BodycamControllerViewModel,
    onOpenLivestream: () -> Unit,
    onOpenViewfinder: () -> Unit,
    onOpenRecordingMonitor: () -> Unit,
    onOpenUploads: () -> Unit,
    onBack: () -> Unit,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    // El visor se abre solo cuando la bodycam confirmo el stream pedido aqui.
    LaunchedEffect(uiState.openViewer) {
        if (uiState.openViewer) {
            viewModel.onViewerOpened()
            onOpenLivestream()
        }
    }

    var faltaPermiso by rememberSaveable { mutableStateOf(false) }

    // Los permisos Bluetooth son de runtime desde Android 12; se piden al tocar
    // CONNECT y, si se conceden, se conecta en el mismo gesto.
    val bluetoothPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { resultados ->
        val concedidos = resultados.values.all { it }
        faltaPermiso = !concedidos
        if (concedidos) viewModel.connect()
    }

    val permisosBusquedaLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { resultados ->
        val concedidos = resultados.values.all { it }
        faltaPermiso = !concedidos
        if (concedidos) viewModel.abrirSelector()
    }

    if (faltaPermiso) PermisoBodycamDialog(onDismiss = { faltaPermiso = false })

    // Login de la W1 (transport.md §4.5): el PIN antes de conectar y el codigo de su pantalla.
    uiState.pinPara?.let {
        PinParaLaBodycamDialog(
            error = uiState.errorDePin,
            onConfirmar = viewModel::confirmarPin,
            onCancelar = viewModel::cancelarPin,
        )
    }
    val login = uiState.login
    val esperandoCodigo = login is EstadoDelLogin.CodigoEnPantalla || login == EstadoDelLogin.Comprobando
    if (esperandoCodigo && uiState.pinPara == null &&
        !(login is EstadoDelLogin.CodigoEnPantalla && login.necesitaPin && !uiState.pinDado)
    ) {
        CodigoDeLaBodycamDialog(
            codigoIncorrecto = (login as? EstadoDelLogin.CodigoEnPantalla)?.codigoIncorrecto == true,
            comprobando = login == EstadoDelLogin.Comprobando,
            puedeSaltar = !LoginDeBodycam.EXIGIDO,
            onEnviar = viewModel::enviarCodigo,
            onSaltar = viewModel::saltarLogin,
        )
    }

    if (uiState.mostrarSelector) {
        SelectorBodycamDialog(
            buscando = uiState.buscando,
            cercanas = uiState.cercanas,
            onElegir = viewModel::elegirBodycam,
            onBuscarOtraVez = viewModel::buscar,
            onDismiss = viewModel::cerrarSelector,
        )
    }

    BodycamControllerContent(
        uiState = uiState,
        onBack = onBack,
        onBuscarBodycam = {
            if (viewModel.tienePermisosDeBusqueda()) {
                viewModel.abrirSelector()
            } else {
                permisosBusquedaLauncher.launch(viewModel.permisosDeBusqueda())
            }
        },
        onConnect = {
            if (!viewModel.hasBluetoothPermission() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                bluetoothPermissionLauncher.launch(BodycamRepository.BLUETOOTH_RUNTIME_PERMISSIONS)
            } else {
                viewModel.connect()
            }
        },
        onDisconnect = viewModel::disconnect,
        onToggleLivestream = viewModel::toggleLivestream,
        onTogglePhoto = viewModel::takePhoto,
        onToggleRecording = viewModel::toggleRecording,
        onOpenLivestream = onOpenLivestream,
        onOpenViewfinder = onOpenViewfinder,
        onOpenRecordingMonitor = onOpenRecordingMonitor,
        onOpenUploads = onOpenUploads,
        onRepetirLogin = viewModel::repetirLogin,
        modifier = Modifier,
    )

}

// Sin login por algo que el agente puede arreglar: se le ofrece repetirlo.
private val MOTIVOS_PARA_REPETIR_LOGIN =
    setOf("session_expired", "expired", "too_many", "skipped", "login_required", "logout")

@Composable
private fun BodycamControllerContent(
    uiState: BodycamControllerUiState,
    onBack: () -> Unit,
    onBuscarBodycam: () -> Unit,
    onConnect: () -> Unit,
    onDisconnect: () -> Unit,
    onToggleLivestream: () -> Unit,
    onTogglePhoto: () -> Unit,
    onToggleRecording: () -> Unit,
    onOpenLivestream: () -> Unit,
    onOpenViewfinder: () -> Unit,
    onOpenRecordingMonitor: () -> Unit,
    onOpenUploads: () -> Unit,
    onRepetirLogin: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val conectada = uiState.connectionState == BodycamState.CONNECTED

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ControllerHeader(onBack = onBack)
        StatusCard(uiState = uiState)

        if (uiState.commandFeedback != null) {
            FeedbackBanner(text = uiState.commandFeedback)
        }

        // La W1 sigue grabando sin login; aqui se avisa para repetirlo (§4.5).
        val sinLogin = uiState.login as? EstadoDelLogin.SinLogin
        if (conectada && sinLogin != null && sinLogin.motivo in MOTIVOS_PARA_REPETIR_LOGIN) {
            SecondaryPanelButton(
                text = if (sinLogin.motivo == "session_expired") "BODYCAM LOGIN EXPIRED · LOG IN" else "BODYCAM NOT LOGGED IN · LOG IN",
                icon = Icons.Filled.Lock,
                onClick = onRepetirLogin,
            )
        }

        Spacer(Modifier.weight(1f))

        if (conectada) {
            // La camara de la bodycam es exclusiva: se ofrece ver la fuente
            // que este activa (livestream o grabacion) y, si ninguna lo esta,
            // el visor para la foto a distancia.
            when {
                uiState.isStreaming -> SecondaryPanelButton(
                    text = stringResource(R.string.view_live_feed),
                    icon = Icons.Filled.Videocam,
                    onClick = onOpenLivestream,
                )
                uiState.isRecording -> SecondaryPanelButton(
                    text = stringResource(R.string.view_recording),
                    icon = Icons.Filled.CenterFocusStrong,
                    onClick = onOpenRecordingMonitor,
                )
                else -> SecondaryPanelButton(
                    text = stringResource(R.string.remote_viewfinder),
                    icon = Icons.Filled.CenterFocusStrong,
                    onClick = onOpenViewfinder,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                DeviceActionButton(
                    label = stringResource(R.string.photo),
                    sublabel = "Saved on bodycam",
                    icon = Icons.Filled.CameraAlt,
                    accentColor = AzulClaro,
                    onClick = onTogglePhoto,
                    modifier = Modifier.weight(1f),
                )
                DeviceActionButton(
                    label = if (uiState.isRecording) stringResource(R.string.stop_rec) else stringResource(R.string.record),
                    sublabel = if (uiState.isRecording) stringResource(R.string.recording) else stringResource(R.string.local_only_no_sos),
                    icon = Icons.Filled.Videocam,
                    accentColor = if (uiState.isRecording) RojoCritico else VerdeOk,
                    onClick = onToggleRecording,
                    modifier = Modifier.weight(1f),
                )
            }
            // Va antes del livestream y del desconectar: es consulta, no una
            // accion sobre la camara, y desde aqui se cancela lo que este subiendo.
            SecondaryPanelButton(
                text = stringResource(R.string.uploads),
                icon = Icons.Filled.CloudUpload,
                onClick = onOpenUploads,
            )
            LivestreamButton(isStreaming = uiState.isStreaming, onClick = onToggleLivestream)
            DisconnectButton(onClick = onDisconnect)
        } else {
            ConnectPanel(
                state = uiState.connectionState,
                bodycamElegida = uiState.bodycamElegida,
                onBuscar = onBuscarBodycam,
                onConnect = onConnect,
                onCancel = onDisconnect,
            )
        }
    }
}

@Composable
private fun ControllerHeader(onBack: () -> Unit) {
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
        Column {
            Text(
                text = stringResource(R.string.bodycam),
                color = Color.White,
                fontSize = 24.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = 2.sp,
            )
            Text(
                text = stringResource(R.string.falcon_camera_w1_remote_control),
                color = TextoTerciario,
                fontSize = 12.sp,
            )
        }
    }
}

@Composable
private fun StatusCard(uiState: BodycamControllerUiState) {
    val (colorEstado, textoEstado) = when (uiState.connectionState) {
        BodycamState.CONNECTED -> VerdeOk to stringResource(R.string.connected)
        BodycamState.CONNECTING -> AmarilloAviso to stringResource(R.string.connecting)
        BodycamState.ERROR -> RojoCritico to stringResource(R.string.connection_error)
        BodycamState.DISCONNECTED -> TextoTerciario to stringResource(R.string.disconnected)
    }

    CardSurface(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(10.dp)
                    .background(colorEstado, CircleShape),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = textoEstado,
                color = colorEstado,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.sp,
            )
            Spacer(Modifier.weight(1f))
            if (uiState.connectionState == BodycamState.CONNECTED) {
                Text(
                    text = stringResource(R.string.battery, uiState.batteryPercent),
                    color = if (uiState.batteryPercent <= 20) RojoCritico else TextoSecundario,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}

@Composable
private fun FeedbackBanner(text: String) {
    Text(
        text = text,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(AzulOscuroPanel)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        color = AzulClaro,
        fontSize = 14.sp,
        fontWeight = FontWeight.SemiBold,
    )
}

/**
 * Accion principal de la pantalla. Encender el livestream equivale al boton
 * fisico SOS de la bodycam: todas las unidades reciben la emergencia, por eso
 * el boton es rojo y lo dice de forma explicita.
 */
@Composable
private fun LivestreamButton(isStreaming: Boolean, onClick: () -> Unit) {
    // El parpadeo hace inconfundible que la bodycam sigue transmitiendo.
    val parpadeo by rememberInfiniteTransition(label = "streamParpadeo").animateFloat(
        initialValue = 1f,
        targetValue = 0.55f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 600),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "streamParpadeo",
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 84.dp)
            .alpha(if (isStreaming) parpadeo else 1f)
            .clip(RoundedCornerShape(16.dp))
            .background(Brush.linearGradient(listOf(RojoCritico, Color(0xFFDC2626))))
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                Icons.Filled.Sensors,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(26.dp),
            )
            Spacer(Modifier.width(10.dp))
            Text(
                text = if (isStreaming) stringResource(R.string.live_tap_to_stop) else stringResource(R.string.livestream_sos),
                color = Color.White,
                fontSize = 18.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = 1.5.sp,
            )
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = if (isStreaming) {
                stringResource(R.string.every_unit_is_receiving_this_emergency)
            } else {
                stringResource(R.string.bodycam_goes_live_and_alerts_every_unit)
            },
            color = Color.White.copy(alpha = 0.85f),
            fontSize = 12.sp,
        )
    }
}

/**
 * Boton secundario del panel: abre el visor del livestream de la bodycam o el
 * visor remoto de foto, segun el estado de la bodycam.
 */
@Composable
private fun SecondaryPanelButton(
    text: String,
    icon: ImageVector,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(AzulOscuroPanel)
            .border(1.dp, AzulPrimario.copy(alpha = 0.35f), RoundedCornerShape(16.dp))
            .clickable(onClick = onClick),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = AzulClaro,
            modifier = Modifier.size(22.dp),
        )
        Spacer(Modifier.width(10.dp))
        Text(
            text = text,
            color = AzulClaro,
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.5.sp,
        )
    }
}

@Composable
private fun DisconnectButton(onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = stringResource(R.string.disconnect_bodycam),
            color = TextoSecundario,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.sp,
        )
    }
}

/**
 * Estado sin enlace: un unico boton grande para conectar (o cancelar). Sin bodycam
 * elegida, ese boton abre la busqueda, porque no hay a quien conectar.
 */
@Composable
private fun ConnectPanel(
    state: BodycamState,
    bodycamElegida: DispositivoCercano?,
    onBuscar: () -> Unit,
    onConnect: () -> Unit,
    onCancel: () -> Unit,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        if (bodycamElegida == null) {
            Text(
                text = stringResource(R.string.no_bodycam_linked_to_this_phone_yet_turn),
                color = TextoSecundario,
                fontSize = 14.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 8.dp),
            )
            Spacer(Modifier.height(12.dp))
            BotonPanelPrincipal(texto = stringResource(R.string.find_bodycam), conectando = false, onClick = onBuscar)
            return@Column
        }

        BodycamElegidaRow(bodycamElegida = bodycamElegida, onCambiar = onBuscar)
        Spacer(Modifier.height(12.dp))
        Text(
            text = when (state) {
                BodycamState.CONNECTING -> stringResource(R.string.searching_for_the_bodycam)
                BodycamState.ERROR -> stringResource(R.string.could_not_reach_the_bodycam_check_that_i)
                else -> stringResource(R.string.connect_to_the_bodycam_to_control_livest)
            },
            color = TextoSecundario,
            fontSize = 14.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 8.dp),
        )
        Spacer(Modifier.height(12.dp))
        val conectando = state == BodycamState.CONNECTING
        BotonPanelPrincipal(
            texto = if (conectando) stringResource(R.string.cancel) else stringResource(R.string.connect_bodycam),
            conectando = conectando,
            onClick = if (conectando) onCancel else onConnect,
        )
    }
}

/**
 * Bodycam guardada en este telefono. Cambiarla es la salida cuando la conexion no
 * llega nunca: casi siempre es que se eligio otro aparato.
 */
@Composable
private fun BodycamElegidaRow(bodycamElegida: DispositivoCercano, onCambiar: () -> Unit) {
    CardSurface(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = bodycamElegida.nombre,
                    color = Color.White,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(text = bodycamElegida.mac, color = TextoTerciario, fontSize = 14.sp)
            }
            TextButton(onClick = onCambiar, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(text = stringResource(R.string.change), color = AzulClaro, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
            }
        }
    }
}

@Composable
private fun BotonPanelPrincipal(texto: String, conectando: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 72.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(if (conectando) Superficie else AzulPrimario)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = texto,
            color = Color.White,
            fontSize = 17.sp,
            fontWeight = FontWeight.Black,
            letterSpacing = 2.sp,
        )
    }
}
