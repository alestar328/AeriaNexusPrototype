package com.delta.aeria_nexus_prototype.feature.bodycam

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.delta.aeria_nexus_prototype.ui.theme.AzulClaro
import com.delta.aeria_nexus_prototype.ui.theme.Superficie
import com.delta.aeria_nexus_prototype.ui.theme.TextoPrincipal
import com.delta.aeria_nexus_prototype.ui.theme.TextoSecundario

/**
 * Aviso de que falta el permiso para buscar o conectar la bodycam. Tras varias
 * negativas Android deja de preguntar y responde que no al instante: sin este aviso
 * el boton parece roto, y la unica salida son los ajustes de la app.
 */
@Composable
fun PermisoBodycamDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    // Hasta Android 11 la busqueda Bluetooth depende del permiso de ubicacion.
    val permiso = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) "Nearby devices" else "Location"
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Superficie,
        title = {
            Text(
                text = "Permission needed",
                color = TextoPrincipal,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Text(
                text = "Allow \"$permiso\" in this app's permissions, then come back and try again.",
                color = TextoSecundario,
                fontSize = 16.sp,
            )
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onDismiss()
                    val ajustesDeLaApp = Uri.fromParts("package", context.packageName, null)
                    context.startActivity(
                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, ajustesDeLaApp),
                    )
                },
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(text = "OPEN SETTINGS", color = AzulClaro, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(text = "CANCEL", color = TextoSecundario, fontWeight = FontWeight.Bold)
            }
        },
    )
}

@Preview(showBackground = true, backgroundColor = 0xFF080B12)
@Composable
private fun PermisoBodycamDialogPreview() {
    PermisoBodycamDialog(onDismiss = {})
}
