package com.delta.aeria_nexus_prototype.ui.components

import com.delta.aeria_nexus_prototype.R
import androidx.compose.ui.res.stringResource
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import com.delta.aeria_nexus_prototype.data.AppContainer

/**
 * Avisa de que la base local no se pudo abrir y se aparto. Va encima de todo, haya
 * sesion o no, y no se cierra tocando fuera: el agente tiene que confirmarlo.
 */
@Composable
fun AvisoBaseEnCuarentena() {
    val hayAviso by AppContainer.avisoBaseEnCuarentena.collectAsState()
    if (!hayAviso) return
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = {},
        title = { Text(stringResource(R.string.local_incident_data_unavailable)) },
        text = {
            Text(
                stringResource(R.string.this_phone_could_not_open_its_stored_inc),
            )
        },
        confirmButton = {
            TextButton(onClick = { AppContainer.confirmarAvisoBaseEnCuarentena(context) }) {
                Text(stringResource(R.string.understood))
            }
        },
    )
}
