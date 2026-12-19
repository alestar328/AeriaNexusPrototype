package com.delta.aeria_nexus_prototype.feature.operations

import com.delta.aeria_nexus_prototype.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.delta.aeria_nexus_prototype.data.actualizacion.ActualizacionesRepository
import com.delta.aeria_nexus_prototype.data.actualizacion.EstadoDeActualizacion
import com.delta.aeria_nexus_prototype.ui.theme.AzulClaro
import com.delta.aeria_nexus_prototype.ui.theme.RojoCritico
import com.delta.aeria_nexus_prototype.ui.theme.Superficie
import com.delta.aeria_nexus_prototype.ui.theme.TextoPrincipal
import com.delta.aeria_nexus_prototype.ui.theme.TextoSecundario

/**
 * Version nueva de la app anunciada por Nexus (app-updates.md, TOR 128). Solo aparece con la
 * app en reposo: con una grabacion, un SOS, un PTT o un directo en marcha no se ofrece.
 */
@Composable
fun AvisoDeActualizacion(actualizaciones: ActualizacionesRepository, modifier: Modifier = Modifier) {
    val anuncio by actualizaciones.anuncio.collectAsStateWithLifecycle()
    val estado by actualizaciones.estado.collectAsStateWithLifecycle()
    val ocupado by actualizaciones.ocupado.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val version = anuncio ?: return
    if (ocupado || estado == EstadoDeActualizacion.Ninguna) return

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp)
            .background(Superficie, RoundedCornerShape(12.dp))
            .padding(12.dp),
    ) {
        Text(
            text = stringResource(R.string.app_update, version.versionName) + if (version.obligatoria) stringResource(R.string.required) else "",
            color = TextoPrincipal,
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
        )
        val detalle = when (val e = estado) {
            is EstadoDeActualizacion.Descargando -> stringResource(R.string.downloading, e.porcentaje)
            EstadoDeActualizacion.Instalando -> stringResource(R.string.confirm_the_installation_on_the_android)
            EstadoDeActualizacion.FaltaPermiso -> stringResource(R.string.allow_install_unknown_apps_for_aerianexu)
            is EstadoDeActualizacion.Fallida -> stringResource(R.string.not_installed_it_will_be_offered_again, e.detalle)
            else -> version.notas.ifBlank { stringResource(R.string.the_app_restarts_after_installing) }
        }
        Text(
            text = detalle,
            color = if (estado is EstadoDeActualizacion.Fallida) RojoCritico else TextoSecundario,
            fontSize = 14.sp,
        )
        Row {
            when (estado) {
                EstadoDeActualizacion.FaltaPermiso ->
                    Boton(stringResource(R.string.open_settings)) { context.startActivity(actualizaciones.intentDelPermiso()) }
                EstadoDeActualizacion.Disponible, is EstadoDeActualizacion.Fallida ->
                    Boton(stringResource(R.string.install), onClick = actualizaciones::instalar)
                else -> Unit
            }
            Spacer(Modifier.weight(1f))
            if (!version.obligatoria && estado !is EstadoDeActualizacion.Descargando && estado != EstadoDeActualizacion.Instalando) {
                Boton(stringResource(R.string.later), color = TextoSecundario, onClick = actualizaciones::aplazar)
            }
        }
    }
}

@Composable
private fun Boton(texto: String, color: androidx.compose.ui.graphics.Color = AzulClaro, onClick: () -> Unit) {
    TextButton(onClick = onClick, modifier = Modifier.heightIn(min = 48.dp)) {
        Text(text = texto, color = color, fontWeight = FontWeight.Bold)
    }
}
