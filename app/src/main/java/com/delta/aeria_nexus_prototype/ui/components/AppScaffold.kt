package com.delta.aeria_nexus_prototype.ui.components

import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.delta.aeria_nexus_prototype.R
import com.delta.aeria_nexus_prototype.data.AppContainer
import com.delta.aeria_nexus_prototype.data.BodycamState
import com.delta.aeria_nexus_prototype.data.EnlaceAutenticado
import com.delta.aeria_nexus_prototype.data.EstadoCanal
import com.delta.aeria_nexus_prototype.data.GafasState
import com.delta.aeria_nexus_prototype.ui.theme.AmarilloAviso
import com.delta.aeria_nexus_prototype.ui.theme.AzulClaro
import com.delta.aeria_nexus_prototype.ui.theme.FondoBase
import com.delta.aeria_nexus_prototype.ui.theme.RojoSuave
import com.delta.aeria_nexus_prototype.ui.theme.Superficie
import com.delta.aeria_nexus_prototype.ui.theme.TextoSecundario
import com.delta.aeria_nexus_prototype.ui.theme.TextoTerciario
import com.delta.aeria_nexus_prototype.ui.theme.VerdeOk
import androidx.annotation.StringRes
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.delay

/** Pestanas principales de la barra de navegacion inferior. */
enum class MainTab(@StringRes val label: Int, val icon: ImageVector) {
    OPERATIONS(R.string.ops, Icons.Filled.Bolt),
    MAP(R.string.map, Icons.Filled.Map),
    INCIDENTS(R.string.incidents_2, Icons.Filled.Description),
    PROFILE(R.string.profile_2, Icons.Filled.Person),
}

/**
 * Estructura comun de pantalla: barra de estado superior (reloj, conexion,
 * dispositivos, indicador de grabacion) y navegacion inferior opcional.
 *
 * Los iconos de la bodycam y las gafas **son ademas el acceso a sus mandos**: los
 * botones que habia en Operations se quitaron y su sitio es la barra, que esta en
 * todas las pantallas. Van como opcionales y no obligatorios porque hay pantallas
 * que no tienen navegacion a la que llamar (las de dentro de un incidente, o los
 * propios mandos): ahi el icono sigue siendo solo indicador, como antes.
 */
@Composable
fun AppScaffold(
    currentTab: MainTab?,
    onTabSelected: (MainTab) -> Unit,
    isRecording: Boolean = false,
    showNav: Boolean = true,
    onOpenBodycam: (() -> Unit)? = null,
    onOpenLens: (() -> Unit)? = null,
    content: @Composable (PaddingValues) -> Unit,
) {
    Scaffold(
        containerColor = FondoBase,
        topBar = {
            StatusBar(
                isRecording = isRecording,
                onOpenBodycam = onOpenBodycam,
                onOpenLens = onOpenLens,
            )
        },
        bottomBar = {
            if (showNav) {
                BottomNavBar(currentTab = currentTab, onTabSelected = onTabSelected)
            }
        },
        content = content,
    )
}

@Composable
private fun StatusBar(
    isRecording: Boolean,
    onOpenBodycam: (() -> Unit)?,
    onOpenLens: (() -> Unit)?,
) {
    // Reloj en vivo. El bucle se cancela solo al salir de composicion.
    var horaActual by remember { mutableStateOf(LocalTime.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            horaActual = LocalTime.now()
            delay(1_000)
        }
    }

    // La barra de estado es global (no pertenece a ninguna pantalla), por eso
    // observa el repositorio directamente en lugar de pasar por un ViewModel.
    val bodycamState by AppContainer.bodycamRepository.state.collectAsStateWithLifecycle()
    val enlaceBodycam by AppContainer.bodycamRepository.enlaceAutenticado.collectAsStateWithLifecycle()
    val bodycamEnCuarentena by AppContainer.bodycamRepository.camaraEnCuarentena.collectAsStateWithLifecycle()
    val gafasState by AppContainer.gafasRepository.state.collectAsStateWithLifecycle()
    val estadoCanal by AppContainer.agoraRepository.estadoCanal.collectAsStateWithLifecycle()

    // Releer al componer la barra tapa los dos huecos que tiene observar el
    // enlace de las gafas: el permiso de Bluetooth puede concederse despues del
    // arranque, y con la app en segundo plano Android aplaza los avisos a los
    // procesos en cache (verificado el 2026-09-07: una reconexion no llego hasta
    // volver a la app). La bodycam no lo sufre porque su servicio en primer plano
    // mantiene el proceso despierto; las gafas no tienen ninguno, a proposito.
    LaunchedEffect(Unit) { AppContainer.gafasRepository.refrescar() }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(Superficie)
            .statusBarsPadding()
            .height(40.dp)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = horaActual.format(HORA_CON_SEGUNDOS),
            color = TextoSecundario,
            fontSize = 11.sp,
            fontFamily = FontFamily.Monospace,
        )
        Spacer(Modifier.width(12.dp))
        val (colorCanal, textoCanal) = indicadorDelCanal(estadoCanal)
        IndicatorDot(color = colorCanal, label = textoCanal)
        Spacer(Modifier.weight(1f))
        // Falcon Camera (bodycam): indicador del enlace y, donde se pueda navegar,
        // tambien la entrada a su mando a distancia.
        DeviceIndicator(
            icon = Icons.Filled.Videocam,
            description = stringResource(R.string.falcon_camera_bodycam),
            tint = bodycamStateColor(bodycamState, enlaceBodycam),
            onClick = onOpenBodycam,
        )
        // El estado nunca va solo en color: un enlace conectado y otro conectado
        // pero sin acreditar se verian igual, y la diferencia importa mas que la
        // conexion. Cuando todo esta en orden no se escribe nada; el aviso solo
        // aparece cuando hay algo que decir.
        avisoDelEnlace(bodycamState, enlaceBodycam, bodycamEnCuarentena)?.let { aviso ->
            Spacer(Modifier.width(6.dp))
            Text(
                text = aviso.texto,
                color = aviso.color,
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.5.sp,
            )
        }
        Spacer(Modifier.width(12.dp))
        // Falcon Lens (gafas BleeqUp): indicador del enlace que trae el sistema.
        // Las gafas se conectan solas al telefono; el mando a distancia (grabar,
        // foto) va por otro enlace y vive en la pantalla FALCON LENS.
        // El set de Material de Compose no trae gafas: el icono es el vector
        // eyeglasses_2 de Material Symbols importado en drawable.
        DeviceIndicator(
            icon = ImageVector.vectorResource(R.drawable.icon_eyeglasses),
            description = stringResource(R.string.falconone_glasses),
            tint = gafasStateColor(gafasState),
            onClick = onOpenLens,
        )
        if (isRecording) {
            Spacer(Modifier.width(12.dp))
            IndicatorDot(color = RojoSuave, label = stringResource(R.string.rec))
        }
    }
}

/**
 * Color del icono de la bodycam.
 *
 * Estar conectado y ser de fiar son dos cosas distintas (workflow 31): un enlace
 * abierto con una camara que no ha podido acreditarse es PEOR que no tener
 * camara, porque el agente cree que la tiene. Por eso el verde se reserva para el
 * enlace autenticado.
 */
private fun bodycamStateColor(state: BodycamState, enlace: EnlaceAutenticado): Color = when {
    state != BodycamState.CONNECTED -> when (state) {
        BodycamState.CONNECTING -> AmarilloAviso
        BodycamState.ERROR -> RojoSuave
        else -> TextoTerciario
    }
    enlace == EnlaceAutenticado.SI -> VerdeOk
    enlace == EnlaceAutenticado.RECHAZADO -> RojoSuave
    else -> AmarilloAviso
}

/**
 * Color del icono de las gafas.
 *
 * Aqui no hay verde condicionado como en la bodycam: las gafas no se acreditan
 * ante el telefono ni reciben ordenes suyas, asi que lo unico que se puede
 * afirmar (y lo unico que el agente necesita saber) es si las lleva enlazadas.
 */
private fun gafasStateColor(state: GafasState): Color = when (state) {
    GafasState.CONNECTED -> VerdeOk
    GafasState.CONNECTING -> AmarilloAviso
    GafasState.DISCONNECTED -> TextoTerciario
}

/**
 * ONLINE solo cuando el telefono esta dentro del canal: es lo que decide si su PTT
 * y su SOS llegan a alguien. Tener red no basta.
 */
@Composable
private fun indicadorDelCanal(estado: EstadoCanal): Pair<Color, String> = when (estado) {
    EstadoCanal.CONECTADO -> VerdeOk to stringResource(R.string.online)
    EstadoCanal.CONECTANDO -> AmarilloAviso to stringResource(R.string.connecting_2)
    EstadoCanal.RECONECTANDO -> AmarilloAviso to stringResource(R.string.reconnecting)
    EstadoCanal.DESCONECTADO -> RojoSuave to stringResource(R.string.offline)
}

/** Lo que se escribe junto al icono, o null si no hay nada que advertir. */
private data class AvisoDeEnlace(val texto: String, val color: Color)

@Composable
private fun avisoDelEnlace(state: BodycamState, enlace: EnlaceAutenticado, enCuarentena: Boolean): AvisoDeEnlace? {
    if (state != BodycamState.CONNECTED) return null
    // Por encima de todo: AeriaOne no deja usar esta camara.
    if (enCuarentena) return AvisoDeEnlace(stringResource(R.string.quarantined), RojoSuave)
    return when (enlace) {
        // Lo normal no se anuncia: si cada enlace correcto pusiera una etiqueta,
        // el agente dejaria de leerlas y la que importa pasaria desapercibida.
        EnlaceAutenticado.SI -> null
        EnlaceAutenticado.COMPROBANDO -> AvisoDeEnlace(stringResource(R.string.checking_2), AmarilloAviso)
        EnlaceAutenticado.RECHAZADO -> AvisoDeEnlace(stringResource(R.string.not_trusted), RojoSuave)
        else -> AvisoDeEnlace(stringResource(R.string.unverified), AmarilloAviso)
    }
}

@Composable
private fun DeviceIndicator(
    icon: ImageVector,
    description: String,
    tint: Color,
    onClick: (() -> Unit)?,
) {
    // Sin onClick es solo indicador y no debe parecer pulsable. Con el, el area
    // tactil se agranda por fuera del icono: 20.dp es la mitad del minimo que se
    // puede acertar con un guante, y esta barra se usa en la calle.
    val zonaTactil = if (onClick != null) {
        Modifier
            .clip(CircleShape)
            .clickable(onClick = onClick)
            .padding(6.dp)
    } else {
        Modifier
    }
    Icon(
        icon,
        contentDescription = description,
        tint = tint,
        modifier = zonaTactil.then(Modifier.size(20.dp)),
    )
}

@Composable
private fun IndicatorDot(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .size(6.dp)
                .background(color, CircleShape),
        )
        Spacer(Modifier.width(5.dp))
        Text(
            text = label,
            color = color,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace,
        )
    }
}

@Composable
private fun BottomNavBar(currentTab: MainTab?, onTabSelected: (MainTab) -> Unit) {
    NavigationBar(containerColor = Superficie) {
        MainTab.entries.forEach { tab ->
            NavigationBarItem(
                selected = tab == currentTab,
                onClick = { onTabSelected(tab) },
                icon = { Icon(tab.icon, contentDescription = stringResource(tab.label)) },
                label = {
                    Text(
                        text = stringResource(tab.label).uppercase(),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.sp,
                    )
                },
                colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = AzulClaro,
                    selectedTextColor = AzulClaro,
                    unselectedIconColor = TextoTerciario,
                    unselectedTextColor = TextoTerciario,
                    indicatorColor = Superficie,
                ),
            )
        }
    }
}

private val HORA_CON_SEGUNDOS: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm:ss")
