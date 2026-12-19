package com.delta.aeria_nexus_prototype.feature.gafas

import androidx.compose.ui.res.stringResource
import android.Manifest
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.delta.aeria_nexus_prototype.R
import com.delta.aeria_nexus_prototype.data.EstadoDescarga
import com.delta.aeria_nexus_prototype.data.GafasControlState
import com.delta.aeria_nexus_prototype.data.GafasState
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
 * Controlador remoto de las gafas BleeqUp Ranger: grabacion y foto por BLE.
 *
 * A diferencia de la bodycam, aqui no hay livestream ni SOS: las gafas graban en
 * su propia tarjeta y no entran al canal de Agora. El video se trae despues por
 * su punto de acceso WiFi, y solo con la grabacion parada.
 */
@Composable
fun GafasControlScreen(
    viewModel: GafasControlViewModel,
    onBack: () -> Unit,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    // El canal de mando es BLE: sin BLUETOOTH_CONNECT no se abre ningun GATT.
    val bluetoothPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { concedido -> if (concedido) viewModel.alConcederBluetooth() }

    // Se conecta al entrar y no con un boton: quien abre esta pantalla ya ha
    // dicho lo que quiere, y pedirle otro toque solo retrasa la grabacion.
    LaunchedEffect(Unit) {
        if (viewModel.tienePermisoBluetooth()) {
            viewModel.alEntrar()
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            bluetoothPermissionLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT)
        }
    }

    GafasControlContent(
        uiState = uiState,
        onBack = onBack,
        onReintentar = { if (uiState.gafasElegidas == null) viewModel.abrirSelector() else viewModel.conectar() },
        onDesconectar = viewModel::desconectar,
        onAlternarGrabacion = viewModel::alternarGrabacion,
        onHacerFoto = viewModel::hacerFoto,
        onTraerVideos = viewModel::traerVideos,
        onCambiarGafas = viewModel::abrirSelector,
        modifier = Modifier,
    )

    if (uiState.selectorAbierto) {
        val context = LocalContext.current
        SelectorGafasDialog(
            candidatas = uiState.candidatas,
            onElegir = viewModel::elegir,
            onAbrirAjustesBluetooth = {
                context.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
            },
            onReleer = viewModel::releerCandidatas,
            onDismiss = viewModel::cerrarSelector,
        )
    }
}

@Composable
private fun GafasControlContent(
    uiState: GafasControlUiState,
    onBack: () -> Unit,
    onReintentar: () -> Unit,
    onDesconectar: () -> Unit,
    onAlternarGrabacion: () -> Unit,
    onHacerFoto: () -> Unit,
    onTraerVideos: () -> Unit,
    onCambiarGafas: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Cabecera(onBack = onBack)
        TarjetaDeEstado(uiState = uiState, onCambiarGafas = onCambiarGafas)

        if (uiState.aviso != null) {
            BandaDeAviso(texto = uiState.aviso)
        }

        if (uiState.pendientes > 0 || uiState.descarga !is EstadoDescarga.Parada) {
            TarjetaDePendientes(
                pendientes = uiState.pendientes,
                descarga = uiState.descarga,
                puedeTraer = uiState.control == GafasControlState.LISTO && !uiState.grabando,
                onTraerVideos = onTraerVideos,
            )
        }

        Spacer(Modifier.weight(1f))

        if (uiState.control == GafasControlState.LISTO) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                DeviceActionButton(
                    label = stringResource(R.string.photo),
                    sublabel = "Saved on the FalconOne",
                    icon = Icons.Filled.CameraAlt,
                    accentColor = AzulClaro,
                    onClick = onHacerFoto,
                    modifier = Modifier.weight(1f),
                )
                DeviceActionButton(
                    label = if (uiState.grabando) stringResource(R.string.stop) else stringResource(R.string.record),
                    sublabel = if (uiState.grabando) {
                        stringResource(R.string.no_downloads_while_recording)
                    } else {
                        stringResource(R.string.local_only_no_alert)
                    },
                    icon = Icons.Filled.Videocam,
                    accentColor = if (uiState.grabando) RojoCritico else VerdeOk,
                    onClick = onAlternarGrabacion,
                    modifier = Modifier.weight(1f),
                )
            }
            BotonDesconectar(onClick = onDesconectar)
        } else {
            PanelSinMando(uiState = uiState, onReintentar = onReintentar)
        }
    }
}

/**
 * Lo unico que la app le pide al oficial en todo el turno.
 *
 * El video no viaja solo: se queda en la tarjeta de las gafas y hay que encender
 * su WiFi para traerlo. Por eso esta tarjeta solo aparece cuando hay algo
 * pendiente de verdad — el resto del tiempo la pantalla es un indicador y no
 * estorba.
 */
@Composable
private fun TarjetaDePendientes(
    pendientes: Int,
    descarga: EstadoDescarga,
    puedeTraer: Boolean,
    onTraerVideos: () -> Unit,
) {
    CardSurface {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = if (pendientes == 1) stringResource(R.string.t_1_video_to_retrieve) else stringResource(R.string.videos_to_retrieve, pendientes),
                color = AmarilloAviso,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = textoDeDescarga(descarga, puedeTraer),
                color = TextoSecundario,
                fontSize = 13.sp,
            )
            if (pendientes > 0 && descarga !is EstadoDescarga.Trayendo) {
                DeviceActionButton(
                    label = stringResource(R.string.retrieve_to_phone),
                    sublabel = "Turns on the FalconOne Wi-Fi",
                    icon = Icons.Filled.CloudDownload,
                    accentColor = if (puedeTraer) AzulPrimario else TextoTerciario,
                    onClick = { if (puedeTraer) onTraerVideos() },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun textoDeDescarga(descarga: EstadoDescarga, puedeTraer: Boolean): String = when (descarga) {
    is EstadoDescarga.Parada ->
        if (puedeTraer) {
            stringResource(R.string.they_are_on_the_falconone_card_encrypted)
        } else {
            stringResource(R.string.please_wait_cannot_retrieve_while_record)
        }

    is EstadoDescarga.EncendiendoWifi -> stringResource(R.string.turning_on_the_falconone_wi_fi)
    is EstadoDescarga.Uniendose -> stringResource(R.string.joining_the_falconone_wi_fi)
    is EstadoDescarga.Trayendo ->
        stringResource(R.string.retrieving_of, descarga.hecho + 1, descarga.total, descarga.nombre)

    is EstadoDescarga.Terminada -> if (descarga.fallados == 0) {
        stringResource(R.string.done_in_the_vault_uncategorized, descarga.traidos)
    } else {
        stringResource(R.string.in_the_vault_not_retrieved_try_again, descarga.traidos, descarga.fallados)
    }

    is EstadoDescarga.Fallo -> descarga.motivo
}

@Composable
private fun Cabecera(onBack: () -> Unit) {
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
                text = stringResource(R.string.falcon_one),
                color = Color.White,
                fontSize = 24.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = 2.sp,
            )
        }
    }
}

/**
 * Los dos enlaces con las gafas se pintan por separado a proposito: el de audio
 * puede estar puesto y el de mando no, y el agente tiene que poder distinguir
 * "no las llevo encima" de "las llevo pero no me obedecen".
 */
@Composable
private fun TarjetaDeEstado(uiState: GafasControlUiState, onCambiarGafas: () -> Unit) {
    val (colorMando, textoMando) = when (uiState.control) {
        GafasControlState.LISTO -> VerdeOk to stringResource(R.string.control_ready)
        GafasControlState.CONECTANDO -> AmarilloAviso to stringResource(R.string.connecting)
        GafasControlState.ERROR -> RojoCritico to stringResource(R.string.no_control)
        GafasControlState.DESCONECTADO -> TextoTerciario to stringResource(R.string.disconnected)
    }

    CardSurface(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(10.dp)
                        .background(colorMando, CircleShape),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = textoMando,
                    color = colorMando,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.sp,
                )
                Spacer(Modifier.weight(1f))
                Icon(
                    imageVector = ImageVector.vectorResource(R.drawable.icon_eyeglasses),
                    contentDescription = stringResource(R.string.falconone_bluetooth_link),
                    tint = if (uiState.enlace == GafasState.CONNECTED) VerdeOk else TextoTerciario,
                    modifier = Modifier.size(18.dp),
                )
            }
            // Que gafas son, y como cambiarlas: un APK sirve para cualquier par.
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = uiState.gafasElegidas?.nombre ?: stringResource(R.string.no_glasses_chosen),
                    modifier = Modifier.weight(1f),
                    color = if (uiState.gafasElegidas != null) TextoSecundario else AmarilloAviso,
                    fontSize = 14.sp,
                )
                Box(
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onCambiarGafas)
                        .padding(horizontal = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = if (uiState.gafasElegidas != null) stringResource(R.string.change) else stringResource(R.string.choose),
                        color = AzulClaro,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.sp,
                    )
                }
            }
            if (uiState.resolucion != null || uiState.espacioLibre != null) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = listOfNotNull(
                        uiState.resolucion?.let { stringResource(R.string.video, it) },
                        uiState.espacioLibre?.let { stringResource(R.string.free, it) },
                    ).joinToString("  ·  "),
                    color = TextoSecundario,
                    fontSize = 13.sp,
                )
            }
            if (uiState.grabando) {
                Spacer(Modifier.height(8.dp))
                // El SDK no sabe decir si las gafas estan grabando: esto es la
                // ultima orden dada, y el boton fisico de las gafas la puede
                // haber cambiado sin que la app se entere. Se dice, no se oculta.
                Text(
                    text = stringResource(R.string.recording_the_phone_also_tracks_the_glas),
                    color = AmarilloAviso,
                    fontSize = 12.sp,
                )
            }
        }
    }
}

@Composable
private fun BandaDeAviso(texto: String) {
    Text(
        text = texto,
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

/** Sin canal de mando no hay nada que tocar: solo se explica y se reintenta. */
@Composable
private fun PanelSinMando(uiState: GafasControlUiState, onReintentar: () -> Unit) {
    val conectando = uiState.control == GafasControlState.CONECTANDO
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = when {
                conectando -> stringResource(R.string.opening_the_control_channel_with_the_fal)
                uiState.gafasElegidas == null ->
                    stringResource(R.string.choose_your_falconone_glasses_they_must)
                uiState.enlace != GafasState.CONNECTED ->
                    stringResource(R.string.the_falconone_glasses_are_not_linked_to)
                uiState.control == GafasControlState.ERROR ->
                    stringResource(R.string.the_falconone_glasses_are_linked_but_not)
                else -> stringResource(R.string.connect_to_record_and_take_photos_from_t)
            },
            color = TextoSecundario,
            fontSize = 14.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 8.dp),
        )
        Spacer(Modifier.height(12.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 72.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(if (conectando) Superficie else AzulPrimario)
                .border(1.dp, AzulPrimario.copy(alpha = 0.35f), RoundedCornerShape(16.dp))
                .clickable(enabled = !conectando, onClick = onReintentar),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = if (conectando) stringResource(R.string.connecting) else stringResource(R.string.connect_falconone),
                color = Color.White,
                fontSize = 17.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = 2.sp,
            )
        }
    }
}

@Composable
private fun BotonDesconectar(onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = stringResource(R.string.release_control),
            color = TextoSecundario,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.sp,
        )
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF080B12)
@Composable
private fun GafasControlGrabandoPreview() {
    GafasControlContent(
        uiState = GafasControlUiState(
            enlace = GafasState.CONNECTED,
            control = GafasControlState.LISTO,
            grabando = true,
            resolucion = "1920x1080",
            espacioLibre = "21.4 GB",
        ),
        onBack = {},
        onReintentar = {},
        onDesconectar = {},
        onAlternarGrabacion = {},
        onHacerFoto = {},
        onTraerVideos = {},
        onCambiarGafas = {},
    )
}
