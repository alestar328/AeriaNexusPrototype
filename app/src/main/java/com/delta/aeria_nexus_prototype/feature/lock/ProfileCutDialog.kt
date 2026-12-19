package com.delta.aeria_nexus_prototype.feature.lock

import com.delta.aeria_nexus_prototype.R
import androidx.compose.ui.res.stringResource
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.PersonRemove
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.sp
import com.delta.aeria_nexus_prototype.data.identity.CorteDelPerfil
import com.delta.aeria_nexus_prototype.ui.theme.AeriaNexusPrototypeTheme
import com.delta.aeria_nexus_prototype.ui.theme.AmarilloAviso
import com.delta.aeria_nexus_prototype.ui.theme.AzulClaro
import com.delta.aeria_nexus_prototype.ui.theme.RojoSuave
import com.delta.aeria_nexus_prototype.ui.theme.Superficie
import com.delta.aeria_nexus_prototype.ui.theme.TextoPrincipal
import com.delta.aeria_nexus_prototype.ui.theme.TextoSecundario

/**
 * Aviso de que AeriaOne ha cortado el acceso del agente a mitad de turno.
 *
 * No bloquea nada: el agente sigue grabando y la evidencia se queda en el telefono.
 * Lo que tiene que saber es por que ha dejado de subir y a quien acudir, y eso no
 * puede quedarse en un log.
 *
 * Con el perfil revocado la baja es definitiva y comprobar otra vez no sirve: en su
 * lugar se ofrece retirar al agente del telefono para que lo use otro (§9.6).
 */
@Composable
fun ProfileCutDialog(
    corte: CorteDelPerfil,
    onCerrar: () -> Unit,
    onComprobar: () -> Unit,
    onRetirarAgente: () -> Unit,
) {
    var confirmandoRetirada by remember { mutableStateOf(false) }
    if (confirmandoRetirada) {
        ConfirmarRetirada(onRetirar = onRetirarAgente, onCancelar = { confirmandoRetirada = false })
        return
    }
    val esBaja = corte == CorteDelPerfil.REVOCADO
    AlertDialog(
        onDismissRequest = onCerrar,
        containerColor = Superficie,
        icon = { Icon(Icons.Filled.Block, contentDescription = null, tint = AmarilloAviso) },
        title = { Titulo(tituloDe(corte)) },
        text = { Cuerpo(explicacionDe(corte) + "\n\n" + queSeHaceConLaEvidencia(corte)) },
        confirmButton = {
            TextButton(onClick = onCerrar) { Text(stringResource(R.string.ok), color = AzulClaro, fontWeight = FontWeight.Bold) }
        },
        dismissButton = {
            if (esBaja) {
                TextButton(onClick = { confirmandoRetirada = true }) {
                    Text(stringResource(R.string.remove_officer), color = RojoSuave, fontWeight = FontWeight.Bold)
                }
            } else {
                TextButton(onClick = onComprobar) { Text(stringResource(R.string.check_again), color = TextoSecundario) }
            }
        },
    )
}

/** Borrar la credencial no tiene vuelta atras: se pregunta una vez, con lo que se pierde y lo que no. */
@Composable
private fun ConfirmarRetirada(onRetirar: () -> Unit, onCancelar: () -> Unit) {
    AlertDialog(
        onDismissRequest = onCancelar,
        containerColor = Superficie,
        icon = { Icon(Icons.Filled.PersonRemove, contentDescription = null, tint = RojoSuave) },
        title = { Titulo(stringResource(R.string.remove_officer_2)) },
        text = {
            Cuerpo(
                stringResource(R.string.your_credential_and_pin_will_be_deleted),
            )
        },
        confirmButton = {
            TextButton(onClick = onRetirar) { Text(stringResource(R.string.remove), color = RojoSuave, fontWeight = FontWeight.Bold) }
        },
        dismissButton = {
            TextButton(onClick = onCancelar) { Text(stringResource(R.string.cancel), color = TextoSecundario) }
        },
    )
}

@Composable
private fun Titulo(texto: String) {
    Text(
        text = texto,
        color = TextoPrincipal,
        fontSize = 18.sp,
        fontWeight = FontWeight.Black,
        letterSpacing = 1.sp,
    )
}

@Composable
private fun Cuerpo(texto: String) {
    Text(text = texto, color = TextoSecundario, fontSize = 15.sp, lineHeight = 22.sp)
}

@Composable
private fun tituloDe(corte: CorteDelPerfil): String = when (corte) {
    CorteDelPerfil.SUSPENDIDO -> stringResource(R.string.profile_suspended)
    CorteDelPerfil.REVOCADO -> stringResource(R.string.profile_revoked)
    CorteDelPerfil.IDENTIDAD_REVOCADA -> stringResource(R.string.access_revoked)
    CorteDelPerfil.APP_DESFASADA -> stringResource(R.string.update_required)
    CorteDelPerfil.CUARENTENA -> stringResource(R.string.phone_quarantined)
    CorteDelPerfil.CERTIFICADO_CADUCADO -> stringResource(R.string.credential_expired)
    CorteDelPerfil.CERTIFICADO_REEMPLAZADO -> stringResource(R.string.credential_replaced)
}

@Composable
private fun explicacionDe(corte: CorteDelPerfil): String = when (corte) {
    CorteDelPerfil.SUSPENDIDO ->
        stringResource(R.string.an_administrator_has_suspended_your_aeri)
    CorteDelPerfil.REVOCADO ->
        stringResource(R.string.your_aeriaone_profile_has_been_revoked_c)
    CorteDelPerfil.IDENTIDAD_REVOCADA ->
        stringResource(R.string.aeriaone_has_revoked_this_phone_or_its_c)
    CorteDelPerfil.APP_DESFASADA ->
        stringResource(R.string.this_version_of_the_app_is_no_longer_acc)
    CorteDelPerfil.CUARENTENA ->
        stringResource(R.string.aeriaone_has_quarantined_this_phone_cont)
    CorteDelPerfil.CERTIFICADO_CADUCADO ->
        stringResource(R.string.your_aeriaone_credential_has_expired_con)
    CorteDelPerfil.CERTIFICADO_REEMPLAZADO ->
        stringResource(R.string.your_aeriaone_credential_was_replaced_an)
}

@Composable
private fun queSeHaceConLaEvidencia(corte: CorteDelPerfil): String = when {
    // La baja no se deshace: la evidencia sale con el siguiente agente, a nombre de quien la grabo.
    corte == CorteDelPerfil.REVOCADO ->
        stringResource(R.string.you_can_keep_recording_evidence_stays_on_2)
    corte == CorteDelPerfil.CUARENTENA ->
        stringResource(R.string.you_can_keep_recording_evidence_keeps_up)
    corte == CorteDelPerfil.APP_DESFASADA ->
        stringResource(R.string.you_can_keep_recording_and_sos_still_wor_2)
    // Sin sesion no hay SOS por el backend: no se promete lo que no hay.
    corte.conservaElSos ->
        stringResource(R.string.you_can_keep_recording_and_sos_still_wor)
    else ->
        stringResource(R.string.you_can_keep_recording_evidence_stays_on)
}

@Preview(name = "Perfil suspendido")
@Composable
private fun ProfileCutDialogPreview() {
    AeriaNexusPrototypeTheme {
        ProfileCutDialog(corte = CorteDelPerfil.SUSPENDIDO, onCerrar = {}, onComprobar = {}, onRetirarAgente = {})
    }
}

@Preview(name = "Perfil revocado")
@Composable
private fun ProfileCutDialogRevocadoPreview() {
    AeriaNexusPrototypeTheme {
        ProfileCutDialog(corte = CorteDelPerfil.REVOCADO, onCerrar = {}, onComprobar = {}, onRetirarAgente = {})
    }
}
