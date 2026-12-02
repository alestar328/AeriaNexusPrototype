package com.delta.aeria_nexus_prototype.data

import android.util.Log
import com.delta.aeria_nexus_prototype.data.red.ConexionBackend
import com.delta.aeria_nexus_prototype.data.upload.UploadConfig
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONException
import org.json.JSONObject

/** La orden de directo que trae la respuesta del latido (live-view.md §2). */
data class OrdenDeDirecto(
    val requestId: String,
    val target: String,
    val audio: Boolean,
    val canal: String,
    val uid: Int,
    // Null mientras el proyecto de Agora no tenga certificado: se entra sin token.
    val token: String?,
    val caducaEnS: Long,
)

/**
 * Directo de supervision: un admin pide desde el Live Map ver lo que graba un agente,
 * fuera de un SOS. Contrato: aeria-contracts live-view.md.
 *
 * El backend manda: la orden llega en cada respuesta del latido mientras siga viva, y
 * si deja de venir se para. Aqui solo se le pasa a la W1 por BT (LIVE_START/LIVE_STOP)
 * y se le cuenta al backend lo que paso (POST live-view/<id>/report).
 *
 * La W1 emite en un canal aparte (`live_<id>`), nunca en el del grupo: alli el video
 * de una bodycam es un SOS.
 */
class DirectoDeSupervision(
    private val config: UploadConfig,
    private val bodycam: BodycamRepository,
    private val agora: AgoraRepository,
) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val turno = Mutex()

    // El directo en curso, o null. Solo se toca con [turno].
    private var activa: OrdenDeDirecto? = null
    private var publicando = false
    private var caducidad: Job? = null
    private var esperaDelOk: Job? = null

    // Directos ya cerrados con failed/ended: si el latido aun trae uno, no se reabre.
    private val cerrados = mutableSetOf<String>()

    fun arrancar() {
        scope.launch { bodycam.lineasDeDirecto.collect { linea -> turno.withLock { atenderLinea(linea) } } }
        // Sin enlace con la W1 el directo ya no se puede renovar ni parar desde aqui:
        // se cuenta al backend en el acto, y la W1 para sola al acabar duration_s.
        scope.launch {
            bodycam.state.collect { estado ->
                if (estado != BodycamState.CONNECTED) turno.withLock { cerrar("bodycam_unreachable", avisarALaW1 = false) }
            }
        }
        // Un SOS siempre gana al directo. El de la bodycam lo corta ella misma y avisa con
        // LIVE_ENDED:<id>:sos; aqui no se mira su isStreaming, que durante el directo
        // tambien podria marcar que emite y pareceria un SOS.
        scope.launch {
            agora.sosActive.collect { hayUnSos -> if (hayUnSos) turno.withLock { cerrar("sos", avisarALaW1 = true) } }
        }
    }

    /** Lo llama el latido tras cada 200: [orden] es null si la respuesta no traia ninguna. */
    fun alLatir(orden: OrdenDeDirecto?) {
        scope.launch { turno.withLock { atenderOrden(orden) } }
    }

    private fun atenderOrden(orden: OrdenDeDirecto?) {
        val enCurso = activa
        if (orden == null) {
            // Sin orden = el supervisor lo cerro o caduco: el backend ya lo sabe, no se informa.
            if (enCurso != null) {
                Log.i(TAG, "directo ${enCurso.requestId}: ya no viene en el latido, se para")
                bodycam.sendCommand("LIVE_STOP:${enCurso.requestId}")
                olvidar()
            }
            return
        }
        if (orden.requestId in cerrados) return
        if (enCurso != null && enCurso.requestId != orden.requestId) {
            // Un directo por agente: si cambia, el viejo ya no lo quiere nadie.
            bodycam.sendCommand("LIVE_STOP:${enCurso.requestId}")
            olvidar()
        }
        motivoParaNoEmpezar(orden)?.let { motivo ->
            informar(orden, "failed", motivo)
            return
        }
        bodycam.sendCommand(lineaDeInicio(orden))
        if (activa == null) {
            Log.i(TAG, "directo ${orden.requestId}: LIVE_START a la bodycam (uid ${orden.uid})")
            esperarElOk(orden)
        }
        activa = orden
        renovarCaducidad(orden)
    }

    private fun motivoParaNoEmpezar(orden: OrdenDeDirecto): String? = when {
        // TODO(directo del telefono): cuando el telefono haga de bodycam, target=phone
        // publica su propia camara en una segunda conexion (joinChannelEx, §1b) con la
        // banda discreta «Supervisor viewing», y RadioService pasa a camera|microphone
        // (solo con los permisos concedidos; si no, failed/no_permission). Grabando un
        // incidente, los fotogramas salen de CameraX (ImageAnalysis + custom video track)
        // y nunca se le quita la camara a la grabacion (§6). Hasta entonces, failed/error.
        orden.target != TARGET_BODYCAM -> "error"
        // Con la bodycam en su propio SOS contesta ella: LIVE_FAIL:<id>:sos.
        agora.sosActive.value -> "sos"
        bodycam.bodycamElegida.value == null && bodycam.binding.value == null -> "no_bodycam"
        // LIVE_START solo lo acepta la W1 por el canal cifrado v2.
        bodycam.state.value != BodycamState.CONNECTED ||
            bodycam.enlaceAutenticado.value != EnlaceAutenticado.SI -> "bodycam_unreachable"
        !lineaSegura(orden) -> "error"
        else -> null
    }

    private fun atenderLinea(linea: String) {
        val orden = activa ?: return
        val partes = linea.split(":")
        if (partes.getOrNull(1) != orden.requestId) return
        when (partes[0]) {
            "LIVE_OK" -> if (!publicando) {
                publicando = true
                esperaDelOk?.cancel()
                informar(orden, "publishing", "")
            }
            "LIVE_FAIL" -> {
                informar(orden, "failed", partes.getOrNull(2).orEmpty().ifEmpty { "error" })
                olvidar()
            }
            "LIVE_ENDED" -> {
                informar(orden, "ended", partes.getOrNull(2).orEmpty().ifEmpty { "error" })
                olvidar()
            }
        }
    }

    /** Cierra el directo en curso contandoselo al backend con [motivo]. */
    private fun cerrar(motivo: String, avisarALaW1: Boolean) {
        val orden = activa ?: return
        if (avisarALaW1) bodycam.sendCommand("LIVE_STOP:${orden.requestId}")
        informar(orden, if (publicando) "ended" else "failed", motivo)
        olvidar()
    }

    /** Sin un latido que la confirme antes de expires_in_s, la orden se da por muerta. */
    private fun renovarCaducidad(orden: OrdenDeDirecto) {
        caducidad?.cancel()
        caducidad = scope.launch {
            delay(orden.caducaEnS * 1_000L)
            turno.withLock { if (activa?.requestId == orden.requestId) cerrar("timeout", avisarALaW1 = true) }
        }
    }

    /** Una W1 sin LIVE_START nunca contesta: no se espera para siempre. */
    private fun esperarElOk(orden: OrdenDeDirecto) {
        esperaDelOk?.cancel()
        esperaDelOk = scope.launch {
            delay(ESPERA_DEL_OK_MILLIS)
            turno.withLock {
                if (activa?.requestId == orden.requestId && !publicando) {
                    Log.w(TAG, "directo ${orden.requestId}: la bodycam no contesto a LIVE_START")
                    cerrar("error", avisarALaW1 = true)
                }
            }
        }
    }

    private fun olvidar() {
        activa?.let { cerrados += it.requestId }
        activa = null
        publicando = false
        caducidad?.cancel()
        esperaDelOk?.cancel()
    }

    /** POST live-view/<id>/report. Un fallo se pierde: nunca frena el directo. */
    private fun informar(orden: OrdenDeDirecto, estado: String, motivo: String) {
        if (estado != "publishing") cerrados += orden.requestId
        Log.i(TAG, "directo ${orden.requestId}: $estado${if (motivo.isNotEmpty()) " / $motivo" else ""}")
        val base = config.apiUrl()
        val token = config.token() ?: return
        if (base.isBlank()) return
        val cuerpo = JSONObject().put("state", estado).put("uid", orden.uid).put("reason", motivo)
        scope.launch {
            val conexion = ConexionBackend.abrir("${base}live-view/${orden.requestId}/report")
            try {
                conexion.requestMethod = "POST"
                conexion.connectTimeout = TIMEOUT_MILLIS
                conexion.readTimeout = TIMEOUT_MILLIS
                conexion.doOutput = true
                conexion.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                conexion.setRequestProperty("Authorization", "Bearer $token")
                conexion.outputStream.use { it.write(cuerpo.toString().toByteArray(Charsets.UTF_8)) }
                val codigo = conexion.responseCode
                config.avisarSiRechazo(conexion, codigo)
                if (codigo != 200) Log.w(TAG, "report de ${orden.requestId}: $codigo")
            } catch (e: IOException) {
                Log.w(TAG, "report de ${orden.requestId}: ${e.javaClass.simpleName}")
            } finally {
                conexion.disconnect()
            }
        }
    }

    companion object {
        private const val TAG = "DirectoSupervision"
        const val TARGET_BODYCAM = "bodycam"
        private const val TIMEOUT_MILLIS = 10_000
        private const val ESPERA_DEL_OK_MILLIS = 20_000L

        // La linea BT se parte por ':': ningun campo puede llevarlo (live-view.md §5).
        private val ID_SEGURO = Regex("[A-Za-z0-9]+")
        private val CANAL_SEGURO = Regex("[A-Za-z0-9_]+")
        private val TOKEN_SEGURO = Regex("[A-Za-z0-9+/=_-]*")

        /** `live_view` de la respuesta del latido; null si no viene o esta incompleta. */
        fun ordenDeRespuesta(respuesta: String): OrdenDeDirecto? = try {
            JSONObject(respuesta).optJSONObject("live_view")?.let { o ->
                OrdenDeDirecto(
                    requestId = o.getString("request_id"),
                    target = o.getString("target"),
                    audio = o.optBoolean("audio", false),
                    canal = o.getString("channel"),
                    uid = o.getInt("uid"),
                    token = o.optString("token").takeIf { !o.isNull("token") && it.isNotEmpty() },
                    caducaEnS = o.getLong("expires_in_s").coerceAtLeast(1L),
                )
            }
        } catch (e: JSONException) {
            null
        }

        /** `LIVE_START:<id>:<duration_s>:<audio 0/1>:<channel>:<token>`; token vacio = sin token. */
        fun lineaDeInicio(orden: OrdenDeDirecto): String =
            listOf(
                "LIVE_START",
                orden.requestId,
                orden.caducaEnS.toString(),
                if (orden.audio) "1" else "0",
                orden.canal,
                orden.token.orEmpty(),
            ).joinToString(":")

        fun lineaSegura(orden: OrdenDeDirecto): Boolean =
            ID_SEGURO.matches(orden.requestId) &&
                CANAL_SEGURO.matches(orden.canal) &&
                TOKEN_SEGURO.matches(orden.token.orEmpty())
    }
}
