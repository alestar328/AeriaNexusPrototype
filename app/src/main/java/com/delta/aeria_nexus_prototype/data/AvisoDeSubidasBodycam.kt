package com.delta.aeria_nexus_prototype.data

import com.delta.aeria_nexus_prototype.ui.textos.tx
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
import com.delta.aeria_nexus_prototype.MainActivity
import com.delta.aeria_nexus_prototype.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * Avisa al agente de que una subida de la bodycam se reintenta, se pausa, falla o la
 * rechaza el servidor, aunque no este en la pantalla UPLOADS (upload-protocol.md §5.4).
 *
 * Nunca le pide abrir sesion ni conectar la camara para reanudar: eso le presta el token
 * y puede reanudar subidas. La camara las retoma sola.
 */
class AvisoDeSubidasBodycam(
    private val context: Context,
    private val bodycam: BodycamRepository,
    private val sosActivo: StateFlow<Boolean>,
) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    // Ultimo estado avisado por camara e incidente: un INC_000032 lo tienen todas.
    private val ultimoEstado = mutableMapOf<String, String>()

    fun arrancar() {
        scope.launch { bodycam.cambiosDeSubida.collect { (camara, progreso) -> atender(camara, progreso) } }
    }

    private fun atender(camara: String, progreso: ProgresoDeSubida) {
        val clave = "$camara/${progreso.incidente}"
        val accion = LineasDeSubida.aviso(ultimoEstado[clave], progreso.estado)
        ultimoEstado[clave] = progreso.estado
        val gestor = ContextCompat.getSystemService(context, NotificationManager::class.java) ?: return
        val id = ID_BASE + (clave.hashCode() and 0xFFF)
        when (accion) {
            AvisoDeSubida.NADA -> Unit
            AvisoDeSubida.QUITAR -> gestor.cancel(id)
            // Durante un SOS no suena nada: la subida no es lo importante en ese momento.
            AvisoDeSubida.SUAVE -> mostrar(gestor, id, progreso, silencioso = true)
            AvisoDeSubida.NORMAL -> mostrar(gestor, id, progreso, silencioso = sosActivo.value)
        }
    }

    private fun mostrar(gestor: NotificationManager, id: Int, progreso: ProgresoDeSubida, silencioso: Boolean) {
        if (!puedeAvisar()) {
            Log.w(TAG, "sin permiso de notificaciones: el agente no vera el aviso de subida")
            return
        }
        // Desde Android O el sonido lo decide el canal: una pausa o un SOS en curso van por el discreto.
        val canal = if (silencioso) CANAL_DISCRETO else CANAL
        gestor.createNotificationChannel(
            if (silencioso) {
                NotificationChannel(CANAL_DISCRETO, tx(R.string.bodycam_uploads_quiet), NotificationManager.IMPORTANCE_LOW)
            } else {
                NotificationChannel(CANAL, tx(R.string.bodycam_uploads), NotificationManager.IMPORTANCE_DEFAULT)
            },
        )
        val (titulo, texto) = textos(progreso)
        // En la pantalla de bloqueo solo el titulo: el incidente no se ve sin desbloquear.
        val publica = Notification.Builder(context, canal)
            .setContentTitle(titulo)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .build()
        val aviso = Notification.Builder(context, canal)
            .setContentTitle(titulo)
            .setContentText(texto)
            .setStyle(Notification.BigTextStyle().bigText(texto))
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentIntent(abrirLaApp())
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setPublicVersion(publica)
            .setOnlyAlertOnce(true)
            .setAutoCancel(true)
            .build()
        gestor.notify(id, aviso)
    }

    private fun textos(progreso: ProgresoDeSubida): Pair<String, String> {
        val motivo = LineasDeSubida.textoDelMotivo(progreso.estado, progreso.motivo)
        val inicio = if (motivo.isEmpty()) progreso.incidente else "${progreso.incidente}: $motivo."
        return when (progreso.estado) {
            LineasDeSubida.REINTENTANDO ->
                tx(R.string.bodycam_upload_retrying) to tx(R.string.the_camera_keeps_trying_on_its_own, inicio)
            LineasDeSubida.EN_PAUSA ->
                tx(R.string.bodycam_upload_paused) to tx(R.string.it_resumes_on_its_own, inicio)
            LineasDeSubida.ESPERANDO_CARGA ->
                tx(R.string.bodycam_waiting_for_charge) to tx(R.string.the_upload_continues_when_the_camera_is, inicio)
            LineasDeSubida.RECHAZADA ->
                tx(R.string.bodycam_upload_rejected) to tx(R.string.the_video_stays_on_the_camera_2, inicio)
            else ->
                tx(R.string.bodycam_video_not_uploaded_yet) to
                    tx(R.string.the_video_stays_on_the_camera_and_will_b, inicio)
        }
    }

    private fun puedeAvisar(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
    }

    private fun abrirLaApp(): PendingIntent = PendingIntent.getActivity(
        context,
        0,
        Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private companion object {
        const val TAG = "AvisoSubidasBodycam"
        const val CANAL = "bodycam_subidas"
        const val CANAL_DISCRETO = "bodycam_subidas_discreto"
        const val ID_BASE = 3_000
    }
}
