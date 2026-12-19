package com.delta.aeria_nexus_prototype.feature.map

import com.delta.aeria_nexus_prototype.R
import androidx.compose.ui.res.stringResource
import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.LinearEasing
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
import com.delta.aeria_nexus_prototype.BuildConfig
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Battery0Bar
import androidx.compose.material.icons.filled.Battery2Bar
import androidx.compose.material.icons.filled.Battery4Bar
import androidx.compose.material.icons.filled.Battery6Bar
import androidx.compose.material.icons.filled.BatteryFull
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.SatelliteAlt
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.delta.aeria_nexus_prototype.ui.components.AppScaffold
import com.delta.aeria_nexus_prototype.ui.components.CardSurface
import com.delta.aeria_nexus_prototype.ui.theme.AzulPrimario
import com.delta.aeria_nexus_prototype.ui.theme.DoradoAgente
import com.delta.aeria_nexus_prototype.ui.theme.GrisSinSenal
import com.delta.aeria_nexus_prototype.ui.theme.RojoCritico
import com.delta.aeria_nexus_prototype.ui.theme.RojoSuave
import com.delta.aeria_nexus_prototype.ui.theme.Superficie
import com.delta.aeria_nexus_prototype.ui.theme.TextoPrincipal
import com.delta.aeria_nexus_prototype.ui.theme.TextoSecundario
import com.delta.aeria_nexus_prototype.ui.theme.TextoTerciario
import com.delta.aeria_nexus_prototype.ui.theme.VerdeOk
import com.mapbox.geojson.Point
import com.mapbox.maps.ViewAnnotationAnchor
import com.mapbox.maps.dsl.cameraOptions
import com.mapbox.maps.extension.compose.MapEffect
import com.mapbox.maps.extension.compose.MapboxMap
import com.mapbox.maps.extension.compose.annotation.ViewAnnotation
import com.mapbox.maps.extension.compose.animation.viewport.rememberMapViewportState
import com.mapbox.maps.extension.compose.style.MapStyle
import com.mapbox.maps.plugin.animation.MapAnimationOptions
import com.mapbox.maps.plugin.locationcomponent.location
import com.mapbox.maps.viewannotation.annotationAnchor
import com.mapbox.maps.viewannotation.geometry
import com.mapbox.maps.viewannotation.viewAnnotationOptions

// Estilo oscuro custom del proyecto, el mismo de la app Flutter Falcon One.
private const val MAP_STYLE_URI = "mapbox://styles/fiddlie-ed/cmc9h7ar2035801sm6361cdtc"

// Camara inicial identica al prototipo: 3D inclinada hasta el primer fix GPS.
private const val INITIAL_LNG = 0.031085
private const val INITIAL_LAT = 51.501435
private const val MAP_ZOOM = 16.0
private const val MAP_PITCH = 60.0

/**
 * Mapa tactico (fase 1): posicion propia en tiempo real con puck pulsante,
 * boton de recentrado y panel de estado (bateria, GPS, satelites).
 * La fase 2 agrega los marcadores de otros agentes via Agora.
 * [focusLatitude]/[focusLongitude] centran la camara en esa posicion al abrir
 * (p. ej. la ubicacion de un SOS) en lugar de en la posicion propia.
 * [onOpenLivestream] abre el livestream del agente en emergencia (por su uid).
 */
@Composable
fun MapScreen(
    viewModel: MapViewModel,
    onOpenLivestream: (Int) -> Unit,
    focusLatitude: Double? = null,
    focusLongitude: Double? = null,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    // Agente en SOS cuyo marcador se acaba de tocar. Se guarda el uid y no el
    // marcador para que el dialogo lea siempre el estado vivo: si el SOS termina
    // con el dialogo abierto, se cierra solo en lugar de ofrecer un directo muerto.
    var uidAgenteTocado by remember { mutableStateOf<Int?>(null) }
    var historialAbierto by remember { mutableStateOf(false) }
    val agenteTocado = uiState.remoteAgents.firstOrNull { it.uid == uidAgenteTocado }

    var hasLocationPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.ACCESS_FINE_LOCATION,
            ) == PackageManager.PERMISSION_GRANTED,
        )
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { resultados ->
        hasLocationPermission =
            resultados[Manifest.permission.ACCESS_FINE_LOCATION] == true
    }

    // El GPS arranca en cuanto hay permiso (incluida la primera composicion).
    LaunchedEffect(hasLocationPermission) {
        if (hasLocationPermission) viewModel.onLocationPermissionGranted()
    }

    val focusPoint = if (focusLatitude != null && focusLongitude != null) {
        Point.fromLngLat(focusLongitude, focusLatitude)
    } else {
        null
    }
    val viewportState = rememberMapViewportState {
        setCameraOptions {
            center(focusPoint ?: Point.fromLngLat(INITIAL_LNG, INITIAL_LAT))
            zoom(MAP_ZOOM)
            pitch(MAP_PITCH)
        }
    }

    // Vuela la camara a la posicion propia una sola vez, en el primer fix.
    // Con un foco pedido (ubicacion de un SOS) la camara ya esta ahi y el
    // primer fix GPS no debe arrastrarla a la posicion propia.
    var initialCameraDone by remember { mutableStateOf(focusPoint != null) }
    LaunchedEffect(uiState.gpsReady) {
        if (uiState.gpsReady && !initialCameraDone) {
            initialCameraDone = true
            flyToPosition(viewportState, uiState.longitude, uiState.latitude)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize(),
    ) {
        // Sin token, Mapbox lanza una excepcion al crear el mapa y cierra la app entera.
        if (BuildConfig.MAPBOX_ACCESS_TOKEN.isBlank()) {
            Text(
                text = stringResource(R.string.map_unavailable_mapbox_access_token_is_m),
                modifier = Modifier.align(Alignment.Center).padding(24.dp),
                color = TextoSecundario,
                textAlign = TextAlign.Center,
            )
        } else MapboxMap(
            modifier = Modifier.fillMaxSize(),
            mapViewportState = viewportState,
            style = { MapStyle(style = MAP_STYLE_URI) },
            // Los adornos (logo, attribution, escala, brujula) son slots de
            // Compose, no plugins del MapView: se ocultan con slots vacios.
            logo = {},
            attribution = {},
            scaleBar = {},
            compass = {},
        ) {
            MapEffect(Unit) { mapView ->
                // Puck de posicion propia con pulso, igual que en Flutter.
                mapView.location.updateSettings {
                    enabled = true
                    pulsingEnabled = true
                }
            }

            // Marcadores de los demas agentes de la red tactica (fase 2).
            // allowOverlapWithPuck es obligatorio en todas las anotaciones:
            // sin el, Mapbox OCULTA la anotacion cuando se solapa con el
            // puck de la posicion propia (un companero a pocos metros
            // desapareceria del mapa hasta hacer zoom).
            uiState.remoteAgents.forEach { agente ->
                key(agente.uid) {
                    ViewAnnotation(
                        options = viewAnnotationOptions {
                            geometry(Point.fromLngLat(agente.longitude, agente.latitude))
                            allowOverlap(true)
                            allowOverlapWithPuck(true)
                            annotationAnchor { anchor(ViewAnnotationAnchor.CENTER) }
                        },
                    ) {
                        RemoteAgentMarkerView(
                            agente = agente,
                            onClick = { uidAgenteTocado = agente.uid },
                            onDismissStale = { viewModel.dismissStaleAgent(agente.uid) },
                        )
                    }
                }
            }

            // SOS vigentes: tooltip rojo sobre la posicion de cada agente
            // en emergencia. Persiste aunque el popup se haya descartado y
            // tocarlo abre el livestream del emisor.
            uiState.activeSos.forEach { sos ->
                key("sos-${sos.uid}") {
                    ViewAnnotation(
                        options = viewAnnotationOptions {
                            geometry(Point.fromLngLat(sos.longitude, sos.latitude))
                            allowOverlap(true)
                            allowOverlapWithPuck(true)
                            annotationAnchor { anchor(ViewAnnotationAnchor.BOTTOM) }
                        },
                    ) {
                        SosTooltip(
                            sos = sos,
                            onOpenLivestream = { onOpenLivestream(sos.uid) },
                        )
                    }
                }
            }

            // Avisos de SOS con senal cortada: tooltip fijo sobre la ultima
            // posicion del emisor. Solo aparece en las demas unidades, nunca
            // en el telefono que emitio la alarma (Agora no le devuelve sus
            // propios mensajes).
            uiState.signalCuts.forEach { corte ->
                key("signal-cut-${corte.uid}") {
                    ViewAnnotation(
                        options = viewAnnotationOptions {
                            geometry(Point.fromLngLat(corte.longitude, corte.latitude))
                            allowOverlap(true)
                            allowOverlapWithPuck(true)
                            annotationAnchor { anchor(ViewAnnotationAnchor.BOTTOM) }
                        },
                    ) {
                        SignalCutTooltip(
                            corte = corte,
                            onDismiss = { viewModel.dismissSignalCut(corte.uid) },
                        )
                    }
                }
            }
        }

        if (historialAbierto) {
            SosHistoryDialog(
                items = uiState.sosHistory,
                total = uiState.sosTotal,
                fromServer = uiState.sosHistoryFromServer,
                loading = uiState.sosHistoryLoading,
                onRefresh = viewModel::refreshSosHistory,
                onDismiss = { historialAbierto = false },
            )
        }

        agenteTocado?.takeIf { !it.tieneSos }?.let { agente ->
            FichaDeAgenteDialog(ficha = agente.ficha, onDismiss = { uidAgenteTocado = null })
        }

        agenteTocado?.takeIf { it.tieneSos }?.let { agente ->
            SosLivestreamDialog(
                agente = agente,
                onOpenLivestream = { uid ->
                    uidAgenteTocado = null
                    onOpenLivestream(uid)
                },
                onDismiss = { uidAgenteTocado = null },
            )
        }

        if (!hasLocationPermission) {
            PermissionRequestCard(
                modifier = Modifier.align(Alignment.Center),
                onRequest = {
                    permissionLauncher.launch(
                        arrayOf(
                            Manifest.permission.ACCESS_FINE_LOCATION,
                            Manifest.permission.ACCESS_COARSE_LOCATION,
                        ),
                    )
                },
            )
        }

        // Banners de SOS activos: fijos en pantalla, visibles sin importar
        // donde este la camara. Tocar el banner vuela a la posicion del
        // emisor; VIEW LIVE abre su livestream directo.
        if (uiState.sosBanners.isNotEmpty()) {
            Column(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                uiState.sosBanners.forEach { sos ->
                    SosBanner(
                        sos = sos,
                        onLocate = {
                            flyToPosition(viewportState, sos.longitude, sos.latitude)
                        },
                        onOpenLivestream = { onOpenLivestream(sos.uid) },
                        onDismiss = { viewModel.dismissSosBanner(sos.sessionKey) },
                    )
                }
            }
        }

        Column(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 16.dp, bottom = 140.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SosHistoryButton(
                total = uiState.sosTotal,
                onClick = {
                    historialAbierto = true
                    viewModel.refreshSosHistory()
                },
            )
            RecenterButton(
                enabled = uiState.gpsReady,
                onClick = {
                    flyToPosition(viewportState, uiState.longitude, uiState.latitude)
                },
            )
        }

        StatusPanel(
            uiState = uiState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(horizontal = 16.dp, vertical = 16.dp),
        )
    }

}

/** Anima la camara hasta una posicion, con la misma curva que Flutter. */
private fun flyToPosition(
    viewportState: com.mapbox.maps.extension.compose.animation.viewport.MapViewportState,
    longitude: Double,
    latitude: Double,
) {
    viewportState.flyTo(
        cameraOptions {
            center(Point.fromLngLat(longitude, latitude))
            zoom(MAP_ZOOM)
            pitch(MAP_PITCH)
        },
        MapAnimationOptions.mapAnimationOptions { duration(800L) },
    )
}

@Composable
private fun PermissionRequestCard(modifier: Modifier = Modifier, onRequest: () -> Unit) {
    CardSurface(modifier = modifier.padding(horizontal = 32.dp)) {
        Column(
            modifier = Modifier.padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(
                Icons.Filled.MyLocation,
                contentDescription = null,
                tint = AzulPrimario,
                modifier = Modifier.size(32.dp),
            )
            Spacer(Modifier.height(12.dp))
            Text(
                text = stringResource(R.string.location_permission_required),
                color = TextoPrincipal,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.the_tactical_map_shares_your_position_wi),
                color = TextoSecundario,
                fontSize = 13.sp,
            )
            Spacer(Modifier.height(16.dp))
            Button(
                onClick = onRequest,
                colors = ButtonDefaults.buttonColors(containerColor = AzulPrimario),
            ) {
                Text(stringResource(R.string.grant_permission))
            }
        }
    }
}

@Composable
private fun RecenterButton(
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .background(Superficie.copy(alpha = 0.9f))
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            Icons.Filled.MyLocation,
            contentDescription = stringResource(R.string.center_on_my_location),
            tint = if (enabled) TextoPrincipal else TextoTerciario,
            modifier = Modifier.size(22.dp),
        )
    }
}

/**
 * Abre la lista de SOS registrados. El numero es cuantos ha habido en total, no
 * los que quedan por ver: la lista no se vacia nunca.
 */
@Composable
private fun SosHistoryButton(total: Int, onClick: () -> Unit) {
    Box {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .background(Superficie.copy(alpha = 0.9f))
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Filled.Warning,
                contentDescription = stringResource(R.string.sos_history_recorded, total),
                tint = RojoCritico,
                modifier = Modifier.size(22.dp),
            )
        }
        if (total > 0) {
            Text(
                text = if (total > 99) "99+" else "$total",
                color = Color.White,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = 6.dp, y = (-4).dp)
                    .background(RojoCritico, RoundedCornerShape(10.dp))
                    .border(1.5.dp, Color.White, RoundedCornerShape(10.dp))
                    .padding(horizontal = 5.dp, vertical = 1.dp),
            )
        }
    }
}

/**
 * Marcador de otro agente: punto dorado con anillo pulsante mientras emite;
 * gris y con la hora de su ultimo mensaje cuando pierde la senal. Solo se puede
 * tocar si el agente esta en SOS: abre el aviso para ver su directo.
 *
 * El marcador gris no caduca solo: si el agente se cae del canal sin salir (sin red,
 * app cerrada a la fuerza) no se borra, y como vuelve con otro uid el viejo se
 * quedaria para siempre. Por eso lleva su X.
 */
@Composable
private fun RemoteAgentMarkerView(
    agente: RemoteAgentMarker,
    onClick: () -> Unit,
    onDismissStale: () -> Unit,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            if (!agente.isStale) {
                val pulso by rememberInfiniteTransition(label = "pulsoAgente").animateFloat(
                    initialValue = 0f,
                    targetValue = 1f,
                    animationSpec = infiniteRepeatable(
                        animation = tween(durationMillis = 1_200, easing = LinearEasing),
                        repeatMode = RepeatMode.Restart,
                    ),
                    label = "pulsoAgente",
                )
                Box(
                    modifier = Modifier
                        .size(16.dp + 28.dp * pulso)
                        .background(DoradoAgente.copy(alpha = (1f - pulso) * 0.5f), CircleShape),
                )
            }
            Box(
                modifier = Modifier
                    .size(16.dp)
                    .background(if (agente.isStale) GrisSinSenal else DoradoAgente, CircleShape)
                    .border(2.dp, Color.White, CircleShape),
            )
        }
        if (agente.isStale) {
            Row(
                modifier = Modifier
                    .background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(4.dp))
                    .padding(start = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = agente.lastSeenLabel,
                    color = Color.White,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                BotonCerrar(descripcion = stringResource(R.string.remove_last_known_position), onClick = onDismissStale)
            }
        }
    }
}

/**
 * Banner de SOS activo fijo en lo alto del mapa: se ve siempre, sin importar
 * donde este la camara ni el nivel de zoom. Tocar el cuerpo vuela la camara a
 * la posicion del emisor; el boton VIEW LIVE abre su livestream directo.
 */
@Composable
private fun SosBanner(
    sos: SosMarker,
    onLocate: () -> Unit,
    onOpenLivestream: () -> Unit,
    onDismiss: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(RojoCritico)
            .clickable(onClick = onLocate)
            .padding(start = 14.dp, top = 8.dp, bottom = 8.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            Icons.Filled.Warning,
            contentDescription = null,
            tint = Color.White,
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringResource(R.string.sos_agent, sos.officer),
                color = Color.White,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = stringResource(R.string.since_tap_to_locate, sos.startedTimeLabel),
                color = Color.White.copy(alpha = 0.85f),
                fontSize = 11.sp,
            )
        }
        Spacer(Modifier.width(8.dp))
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(20.dp))
                .background(Color.White.copy(alpha = 0.22f))
                .clickable(onClick = onOpenLivestream)
                .padding(horizontal = 14.dp, vertical = 12.dp),
        ) {
            Text(
                text = stringResource(R.string.view_live),
                color = Color.White,
                fontSize = 12.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = 1.sp,
            )
        }
        BotonCerrar(descripcion = stringResource(R.string.hide_this_sos_banner), onClick = onDismiss, tint = Color.White)
    }
}

/**
 * Tooltip de SOS vigente sobre la posicion del agente en emergencia. Toda la
 * tarjeta es tocable y abre el livestream del emisor; el punto pulsante en la
 * coordenada distingue la emergencia activa de un simple companero en el mapa.
 */
@Composable
private fun SosTooltip(sos: SosMarker, onOpenLivestream: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Column(
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(Superficie.copy(alpha = 0.95f))
                .border(1.dp, RojoCritico, RoundedCornerShape(8.dp))
                .clickable(onClick = onOpenLivestream)
                .padding(horizontal = 12.dp, vertical = 8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Filled.Warning,
                    contentDescription = stringResource(R.string.sos_active_tap_to_view_the_livestream),
                    tint = RojoCritico,
                    modifier = Modifier.size(14.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.sos_agent, sos.officer),
                    color = RojoCritico,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
            Spacer(Modifier.height(2.dp))
            Text(
                text = stringResource(R.string.since_tap_to_view_live, sos.startedTimeLabel),
                color = TextoSecundario,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
        Spacer(Modifier.height(4.dp))
        // Punto pulsante sobre la posicion del emisor; el anchor BOTTOM de la
        // anotacion apoya este extremo justo en la coordenada.
        Box(modifier = Modifier.size(32.dp), contentAlignment = Alignment.Center) {
            val pulso by rememberInfiniteTransition(label = "pulsoSos").animateFloat(
                initialValue = 0f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(
                    animation = tween(durationMillis = 1_000, easing = LinearEasing),
                    repeatMode = RepeatMode.Restart,
                ),
                label = "pulsoSos",
            )
            Box(
                modifier = Modifier
                    .size(12.dp + 20.dp * pulso)
                    .background(RojoCritico.copy(alpha = (1f - pulso) * 0.6f), CircleShape),
            )
            Box(
                modifier = Modifier
                    .size(12.dp)
                    .background(RojoCritico, CircleShape)
                    .border(2.dp, Color.White, CircleShape),
            )
        }
    }
}

/**
 * Tooltip fijo en el mapa cuando un agente en emergencia corto la senal:
 * identifica al agente y la hora exacta del corte, con un punto rojo sobre su
 * ultima posicion conocida. Solo se descarta con la X: un toque accidental
 * sobre la tarjeta no debe borrar un aviso critico.
 */
@Composable
private fun SignalCutTooltip(corte: SignalCutMarker, onDismiss: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(Superficie.copy(alpha = 0.95f))
                .border(1.dp, RojoSuave, RoundedCornerShape(8.dp))
                .padding(start = 12.dp, top = 6.dp, bottom = 6.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Filled.Warning,
                        contentDescription = stringResource(R.string.sos_with_signal_cut),
                        tint = RojoSuave,
                        modifier = Modifier.size(14.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.agent, corte.officer),
                        color = TextoPrincipal,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    text = stringResource(R.string.signal_cut_3, corte.cutTimeLabel),
                    color = RojoSuave,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Spacer(Modifier.width(8.dp))
            BotonCerrar(descripcion = stringResource(R.string.dismiss_signal_cut_alert), onClick = onDismiss)
        }
        Spacer(Modifier.height(4.dp))
        // Punto sobre la ultima posicion conocida del emisor; el anchor BOTTOM
        // de la anotacion apoya este extremo justo en la coordenada.
        Box(
            modifier = Modifier
                .size(12.dp)
                .background(RojoSuave, CircleShape)
                .border(2.dp, Color.White, CircleShape),
        )
    }
}

/** X de cerrar de los avisos del mapa; el mismo tamano de toque en todos. */
@Composable
private fun BotonCerrar(descripcion: String, onClick: () -> Unit, tint: Color = TextoSecundario) {
    Box(
        modifier = Modifier
            .size(36.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            Icons.Filled.Close,
            contentDescription = descripcion,
            tint = tint,
            modifier = Modifier.size(16.dp),
        )
    }
}

@Composable
private fun StatusPanel(uiState: MapUiState, modifier: Modifier = Modifier) {
    CardSurface(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Bateria del telefono, en rojo por debajo del 15 por ciento.
            StatusItem(
                icon = batteryIcon(uiState.batteryPercent),
                text = "${uiState.batteryPercent}%",
                tint = if (uiState.batteryPercent <= 15) RojoSuave else TextoPrincipal,
            )
            /**StatusItem(
                icon = Icons.Filled.SatelliteAlt,
                text = "${uiState.satellites}",
                tint = TextoPrincipal,
            )**/
            // Agentes en el canal; verde cuando la red tactica esta conectada.
            StatusItem(
                icon = Icons.Filled.Groups,
                text = "${uiState.connectedUsers}",
                tint = if (uiState.connectedUsers > 0) VerdeOk else TextoTerciario,
            )
            if (uiState.gpsReady) {
                Text(
                    text = "%.5f, %.5f".format(uiState.latitude, uiState.longitude),
                    color = VerdeOk,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                )
            } else {
                Text(
                    text = stringResource(R.string.waiting_for_gps),
                    color = TextoTerciario,
                    fontSize = 12.sp,
                )
            }
        }
    }
}

@Composable
private fun StatusItem(icon: ImageVector, text: String, tint: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(
            text = text,
            color = tint,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

/** Glifo de bateria acorde al porcentaje real, como en la app Flutter. */
private fun batteryIcon(percent: Int): ImageVector = when {
    percent >= 95 -> Icons.Filled.BatteryFull
    percent >= 65 -> Icons.Filled.Battery6Bar
    percent >= 35 -> Icons.Filled.Battery4Bar
    percent >= 10 -> Icons.Filled.Battery2Bar
    else -> Icons.Filled.Battery0Bar
}
