package com.delta.aeria_nexus_prototype.feature.profile

import com.delta.aeria_nexus_prototype.R
import androidx.compose.ui.res.stringResource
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Pin
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.delta.aeria_nexus_prototype.data.crypto.EvidenceVault
import com.delta.aeria_nexus_prototype.ui.components.AppScaffold
import com.delta.aeria_nexus_prototype.ui.components.CardSurface
import com.delta.aeria_nexus_prototype.ui.components.SectionLabel
import com.delta.aeria_nexus_prototype.ui.theme.AzulClaro
import com.delta.aeria_nexus_prototype.ui.theme.AzulPrimario
import com.delta.aeria_nexus_prototype.ui.theme.BordeMuySutil
import com.delta.aeria_nexus_prototype.ui.theme.RojoSuave
import com.delta.aeria_nexus_prototype.ui.theme.SuperficiePresionada
import com.delta.aeria_nexus_prototype.ui.theme.TextoPrincipal
import com.delta.aeria_nexus_prototype.ui.theme.TextoTerciario
import com.delta.aeria_nexus_prototype.data.TonoSos
import com.delta.aeria_nexus_prototype.ui.theme.VerdeOk

/**
 * Lo que la pantalla de perfil sabe del agente, todo de fuentes reales: el perfil que
 * entrega AeriaOne (§5.3), el certificado del terminal y el estado de los perifericos.
 * Un campo vacio es que AeriaOne no lo tiene, y su fila no se pinta.
 */
data class FichaDelAgente(
    val nombre: String,
    val userId: String,
    val placa: String,
    val rango: String,
    val unidad: String,
    val tenant: String,
    val deviceId: String,
    val bodycamConectada: Boolean,
    val gafasConectadas: Boolean,
    val versionDeLaApp: String,
)

/** Perfil del agente: datos administrativos, dispositivos y la sesion. */
@Composable
fun ProfileScreen(
    profile: FichaDelAgente,
    onOpenVault: () -> Unit,
    onChangePin: () -> Unit,
    onBodycamPin: () -> Unit,
    onEndShift: () -> Unit,
    onOpenAuditLog: () -> Unit,
    /** Durante un SOS no se puede terminar el turno: la emergencia manda. */
    sosActivo: Boolean,
    tonoSos: TonoSos,
    onCambiarTonoSos: (TonoSos) -> Unit,
) {
    var confirmandoFinDeTurno by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column {
            Text(
                text = stringResource(R.string.aeria_nexus),
                color = TextoTerciario,
                fontSize = 10.sp,
                fontFamily = FontFamily.Monospace,
                letterSpacing = 3.sp,
            )
            Text(
                text = stringResource(R.string.profile),
                color = Color.White,
                fontSize = 20.sp,
                fontWeight = FontWeight.Black,
            )
        }

        AvatarCard(profile)

        SectionLabel(stringResource(R.string.evidence_vault_2))
        VaultRow(onOpenVault)

        SectionLabel(stringResource(R.string.officer_information))
        CardSurface {
            Column(Modifier.padding(horizontal = 16.dp)) {
                val filas = listOf(
                    stringResource(R.string.aeriaone_id) to profile.userId,
                    stringResource(R.string.agency) to profile.tenant,
                    stringResource(R.string.unit_2) to profile.unidad,
                    stringResource(R.string.rank) to profile.rango,
                ).filter { it.second.isNotBlank() }
                filas.forEachIndexed { i, (etiqueta, valor) ->
                    InfoRow(etiqueta, valor, mono = etiqueta == "AeriaOne ID", isLast = i == filas.lastIndex)
                }
            }
        }

        SectionLabel(stringResource(R.string.device_connections))
        CardSurface {
            Column(Modifier.padding(horizontal = 16.dp)) {
                InfoRow(stringResource(R.string.device_id), profile.deviceId, mono = true)
                ConnectionRow(stringResource(R.string.bodycam_3), profile.bodycamConectada)
                ConnectionRow(stringResource(R.string.falconone_2), profile.gafasConectadas)
                InfoRow(stringResource(R.string.app_version), profile.versionDeLaApp, mono = true, isLast = true)
            }
        }
        PolicyNote(
            stringResource(R.string.gps_is_enabled_by_agency_policy_evidence),
        )

        SectionLabel(stringResource(R.string.emergency))
        CardSurface {
            SelectorTonoSos(tono = tonoSos, onCambiar = onCambiarTonoSos)
        }

        // Al final y no arriba: son acciones de una vez por turno, y la de terminar
        // no debe quedar donde se pulsa buscando otra cosa.
        SectionLabel(stringResource(R.string.session_2))
        CardSurface {
            Column {
                SessionRow(
                    icon = Icons.Filled.Pin,
                    title = stringResource(R.string.change_pin),
                    subtitle = stringResource(R.string.asks_for_your_current_pin_first),
                    color = TextoPrincipal,
                    enabled = true,
                    onClick = onChangePin,
                )
                HorizontalDivider(color = BordeMuySutil)
                SessionRow(
                    icon = Icons.Filled.Videocam,
                    title = stringResource(R.string.bodycam_pin_2),
                    subtitle = stringResource(R.string.for_signing_in_on_the_bodycam_without_yo),
                    color = TextoPrincipal,
                    enabled = true,
                    onClick = onBodycamPin,
                )
                HorizontalDivider(color = BordeMuySutil)
                SessionRow(
                    icon = Icons.Filled.History,
                    title = stringResource(R.string.audit_log_2),
                    subtitle = stringResource(R.string.security_events_recorded_on_this_phone),
                    color = TextoPrincipal,
                    enabled = true,
                    onClick = onOpenAuditLog,
                )
                HorizontalDivider(color = BordeMuySutil)
                SessionRow(
                    icon = Icons.AutoMirrored.Filled.Logout,
                    title = stringResource(R.string.end_shift),
                    subtitle = if (sosActivo) {
                        stringResource(R.string.unavailable_during_an_emergency)
                    } else {
                        stringResource(R.string.locks_the_app_seals_the_vault_and_releas)
                    },
                    color = RojoSuave,
                    enabled = !sosActivo,
                    onClick = { confirmandoFinDeTurno = true },
                )
            }
        }
    }

    if (confirmandoFinDeTurno) {
        AlertDialog(
            onDismissRequest = { confirmandoFinDeTurno = false },
            title = { Text(stringResource(R.string.end_shift_2)) },
            text = {
                Text(
                    stringResource(R.string.the_app_locks_and_asks_for_your_pin_agai),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmandoFinDeTurno = false
                        onEndShift()
                    },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) { Text(stringResource(R.string.end_shift_3), color = RojoSuave, fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(
                    onClick = { confirmandoFinDeTurno = false },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}

@Composable
private fun SessionRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    color: Color,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val tinte = if (enabled) color else TextoTerciario
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
            .heightIn(min = 56.dp)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = tinte, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(text = title, color = tinte, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Text(text = subtitle, color = TextoTerciario, fontSize = 11.sp)
        }
        if (enabled) {
            Icon(
                Icons.Filled.ChevronRight,
                contentDescription = null,
                tint = TextoTerciario,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
private fun AvatarCard(profile: FichaDelAgente) {
    CardSurface {
        Row(
            modifier = Modifier.padding(20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .background(AzulPrimario.copy(alpha = 0.2f), RoundedCornerShape(16.dp))
                    .border(1.dp, AzulPrimario.copy(alpha = 0.25f), RoundedCornerShape(16.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = profile.nombre.split(" ", ".").mapNotNull { it.firstOrNull()?.uppercase() }
                        .take(2).joinToString(""),
                    color = AzulClaro,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Black,
                )
            }
            Spacer(Modifier.width(16.dp))
            Column {
                Text(
                    text = profile.nombre,
                    color = Color.White,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Black,
                )
                if (profile.placa.isNotBlank()) {
                    Text(
                        text = profile.placa,
                        color = AzulClaro,
                        fontSize = 14.sp,
                        fontFamily = FontFamily.Monospace,
                    )
                }
                if (profile.rango.isNotBlank()) {
                    Text(text = profile.rango, color = TextoTerciario, fontSize = 12.sp)
                }
            }
        }
    }
}

/**
 * Acceso a la boveda de evidencia. Muestra su estado real, que es lo que decide
 * si el agente puede ver ahora mismo lo que ha capturado con el telefono.
 */
@Composable
private fun VaultRow(onOpenVault: () -> Unit) {
    val configurada by EvidenceVault.configurada.collectAsStateWithLifecycle()
    val desbloqueada by EvidenceVault.desbloqueada.collectAsStateWithLifecycle()
    val estado = when {
        !configurada -> stringResource(R.string.not_set_up)
        desbloqueada -> stringResource(R.string.unlocked)
        else -> stringResource(R.string.sealed)
    }
    val color = if (desbloqueada) VerdeOk else TextoTerciario

    CardSurface {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onOpenVault)
                .heightIn(min = 56.dp)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = if (desbloqueada) Icons.Filled.LockOpen else Icons.Filled.Lock,
                contentDescription = null,
                tint = color,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.captured_evidence),
                    color = TextoPrincipal,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = stringResource(R.string.photos_video_and_audio_stay_encrypted_on),
                    color = TextoTerciario,
                    fontSize = 11.sp,
                )
            }
            Text(
                text = estado.uppercase(),
                color = color,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.sp,
            )
            Icon(
                Icons.Filled.ChevronRight,
                contentDescription = stringResource(R.string.open_evidence_vault),
                tint = TextoTerciario,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String, mono: Boolean = false, isLast: Boolean = false) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            modifier = Modifier.width(140.dp),
            color = TextoTerciario,
            fontSize = 12.sp,
        )
        Text(
            text = value,
            modifier = Modifier.weight(1f),
            color = TextoPrincipal,
            fontSize = 12.sp,
            fontWeight = if (mono) FontWeight.Normal else FontWeight.Medium,
            fontFamily = if (mono) FontFamily.Monospace else FontFamily.Default,
            textAlign = androidx.compose.ui.text.style.TextAlign.End,
            maxLines = 2,
        )
    }
    if (!isLast) {
        HorizontalDivider(color = BordeMuySutil)
    }
}

@Composable
private fun ConnectionRow(label: String, connected: Boolean) {
    val color = if (connected) VerdeOk else RojoSuave
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            modifier = Modifier.width(140.dp),
            color = TextoTerciario,
            fontSize = 12.sp,
        )
        Spacer(Modifier.weight(1f))
        Icon(
            imageVector = if (connected) Icons.Filled.Wifi else Icons.Filled.WifiOff,
            contentDescription = null,
            tint = color,
            modifier = Modifier.size(14.dp),
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = if (connected) stringResource(R.string.connected_2) else stringResource(R.string.disconnected_2),
            color = color,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
        )
    }
    HorizontalDivider(color = BordeMuySutil)
}

@Composable
private fun PolicyNote(text: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(SuperficiePresionada.copy(alpha = 0.5f), RoundedCornerShape(12.dp))
            .border(1.dp, BordeMuySutil, RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(
            Icons.Filled.Lock,
            contentDescription = null,
            tint = TextoTerciario,
            modifier = Modifier.padding(top = 2.dp).size(12.dp),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = text,
            color = TextoTerciario,
            fontSize = 10.sp,
            lineHeight = 15.sp,
        )
    }
}
