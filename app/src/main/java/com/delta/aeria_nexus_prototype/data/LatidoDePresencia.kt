package com.delta.aeria_nexus_prototype.data

import android.app.ActivityManager
import android.content.Context
import android.location.Location
import android.os.BatteryManager
import android.os.StatFs
import android.util.Log
import com.delta.aeria_nexus_prototype.data.red.ConexionBackend
import com.delta.aeria_nexus_prototype.data.upload.UploadConfig
import java.io.IOException
import java.net.HttpURLConnection
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject
import com.delta.aeria_nexus_prototype.data.actualizacion.ActualizacionDeLaApp
import com.delta.aeria_nexus_prototype.data.actualizacion.ActualizacionesRepository
import com.delta.aeria_nexus_prototype.data.actualizacion.ResultadoDeActualizacion

/** Lo que cuenta un latido. Todo opcional: un latido vacio solo dice "sigo vivo". */
data class DatosDelLatido(
    val atMillis: Long,
    val posicion: PosicionDelLatido?,
    val bateriaPct: Int?,
    val cargando: Boolean?,
    val enPrimerPlano: Boolean,
    val bwcId: String?,
    // recording, connected o disconnected; null si no hay bodycam emparejada.
    val bodycam: String?,
    // Ultimo fix de la propia bodycam (TOR linea 10); solo con bwcId.
    val bodycamPosicion: PosicionDeBodycam? = null,
    // Estado de la propia bodycam (TOR linea 110), ya con age_s; solo con bwcId.
    val bodycamSalud: JSONObject? = null,
    // Version instalada y, si lo hay, el fallo o aplazamiento de una actualizacion (app-updates.md §5).
    val appVersionCode: Long? = null,
    val appVersion: String? = null,
    // MB libres donde se guarda la evidencia del telefono (alertas, TOR 114).
    val almacenamientoLibreMb: Long? = null,
    val resultadoDeActualizacion: ResultadoDeActualizacion? = null,
)

data class PosicionDelLatido(
    val latitud: Double,
    val longitud: Double,
    val precisionM: Float?,
    val tomadaEnMillis: Long,
)

/**
 * Latido de presencia para el Live Map del panel. Contrato: aeria-contracts presence.md.
 *
 * Cada 30 s (o lo que diga el backend en `next_in_s`) mientras haya sesion de turno,
 * tambien con la app en segundo plano: lo arranca y lo para RadioService, que vive
 * exactamente lo que dura la sesion. Al abrir el turno puede haber dos latidos fuera
 * de ese ritmo (ver [llevarRitmoDeLatidos]). Nunca bloquea nada: un latido que falla se pierde
 * y se manda el siguiente a su hora, sin reintentos.
 */
class LatidoDePresencia(
    private val context: Context,
    private val config: UploadConfig,
    private val ubicacion: LocationRepository,
    private val bodycam: BodycamRepository,
    private val directo: DirectoDeSupervision,
    private val actualizaciones: ActualizacionesRepository,
) {

    private val ultimaPosicion = MutableStateFlow<Location?>(null)

    // Cancelar el bucle no corta un envio ya empezado: sin esto, el primer latido de un
    // turno podria cruzarse con el ultimo del anterior.
    private val turno = Mutex()

    // Token al que el backend contesto 401: no se vuelve a usar. Se sigue latiendo
    // en cuanto haya una sesion nueva (otro token).
    @Volatile private var tokenRechazado: String? = null

    /** Lanza el bucle en [scope]; se para al cancelarlo. */
    fun arrancar(scope: CoroutineScope): Job = scope.launch {
        // La posicion del turno anterior no es la primera de este.
        ultimaPosicion.value = null
        launch { seguirPosicion() }
        llevarRitmoDeLatidos(
            intervaloInicialMillis = INTERVALO_INICIAL_S * 1_000L,
            esperarToken = config::esperarToken,
            hayPosicion = { ultimaPosicion.value != null },
            esperarPosicion = { ultimaPosicion.first { it != null } },
            latir = { turno.withLock { latir() }?.let { it * 1_000L } },
        )
    }

    private suspend fun seguirPosicion() {
        // El permiso puede llegar con la sesion ya abierta (lo pide el mapa).
        while (!ubicacion.tienePermiso()) delay(ESPERA_PERMISO_MILLIS)
        ubicacion.locationUpdates(INTERVALO_GPS_MILLIS, DISTANCIA_GPS_M)
            .collect { ultimaPosicion.value = it }
    }

    /** Manda un latido. Devuelve los segundos hasta el siguiente si el backend los dio. */
    private suspend fun latir(): Long? {
        val base = config.apiUrl()
        // Sin sesion, o con la restringida sos_only de un suspendido, token() es null.
        val token = config.token()
        if (base.isBlank() || token == null || token == tokenRechazado) {
            Log.d(TAG, "presence: no se manda (sin servidor, sin sesion o token rechazado)")
            return null
        }
        val datos = datosActuales()
        val cuerpo = cuerpoDelLatido(datos)
        return withContext(Dispatchers.IO) { enviar(base + RUTA, token, cuerpo, datos.resultadoDeActualizacion) }
    }

    private fun enviar(url: String, token: String, cuerpo: JSONObject, resultado: ResultadoDeActualizacion?): Long? {
        val conexion = ConexionBackend.abrir(url)
        return try {
            conexion.requestMethod = "POST"
            conexion.connectTimeout = TIMEOUT_MILLIS
            conexion.readTimeout = TIMEOUT_MILLIS
            conexion.doOutput = true
            conexion.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            conexion.setRequestProperty("Authorization", "Bearer $token")
            conexion.outputStream.use { it.write(cuerpo.toString().toByteArray(Charsets.UTF_8)) }
            val codigo = conexion.responseCode
            config.avisarSiRechazo(conexion, codigo)
            if (codigo == HttpURLConnection.HTTP_UNAUTHORIZED) {
                Log.w(TAG, "presence: 401, se para hasta la siguiente sesion")
                tokenRechazado = token
            }
            if (codigo != HttpURLConnection.HTTP_OK) {
                Log.w(TAG, "presence: $codigo")
                return null
            }
            val respuesta = conexion.inputStream.bufferedReader().use { it.readText() }
            // Cada 200 trae, o no, la orden de directo vigente: sin ella se para (live-view.md §2).
            directo.alLatir(DirectoDeSupervision.ordenDeRespuesta(respuesta))
            // Perfil de grabacion de la W1 (TOR 1). Sin el bloque, la camara sigue con el suyo.
            perfilDeGrabacion(respuesta)?.let { (bwcId, perfil) -> bodycam.pedirPerfilDeGrabacion(bwcId, perfil) }
            // Version nueva de la app (TOR 128); sin el bloque, no hay nada que ofrecer.
            resultado?.let(actualizaciones::resultadoContado)
            actualizaciones.alLatir(ActualizacionDeLaApp.leerAnuncio(respuesta))
            // Solo el codigo y el intervalo: nada de la posicion del agente en el log.
            intervaloDeRespuesta(respuesta).also {
                Log.d(TAG, "presence: 200, con fix=${cuerpo.has("latitude")}, siguiente en ${it ?: "?"} s")
            }
        } catch (e: IOException) {
            // Sin red o TLS: el latido se pierde. Solo el tipo, nada de la posicion.
            Log.w(TAG, "presence: ${e.javaClass.simpleName}")
            null
        } finally {
            conexion.disconnect()
        }
    }

    private fun datosActuales(): DatosDelLatido {
        val bateria = context.getSystemService(BatteryManager::class.java)
        val nivel = bateria.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        val emparejada = bodycam.bodycamElegida.value != null || bodycam.binding.value != null
        val bwcId = if (emparejada) bodycam.binding.value?.bwcId ?: bodycam.unidadConectada else null
        return DatosDelLatido(
            atMillis = System.currentTimeMillis(),
            posicion = ultimaPosicion.value?.let { fix ->
                PosicionDelLatido(
                    latitud = fix.latitude,
                    longitud = fix.longitude,
                    precisionM = if (fix.hasAccuracy()) fix.accuracy else null,
                    tomadaEnMillis = fix.time,
                )
            },
            bateriaPct = nivel.takeIf { it in 0..100 },
            cargando = bateria.isCharging,
            enPrimerPlano = appEnPrimerPlano(),
            bwcId = bwcId,
            bodycamPosicion = bodycam.posicionParaElLatido(bwcId),
            bodycamSalud = bodycam.saludParaElLatido(bwcId),
            appVersionCode = runCatching { actualizaciones.versionInstalada() }.getOrNull(),
            appVersion = actualizaciones.nombreDeVersionInstalada(),
            almacenamientoLibreMb = almacenamientoLibreMb(),
            resultadoDeActualizacion = actualizaciones.resultadoParaElLatido(),
            bodycam = if (!emparejada) null else when {
                bodycam.state.value != BodycamState.CONNECTED -> "disconnected"
                bodycam.isRecording.value -> "recording"
                else -> "connected"
            },
        )
    }

    /** Del volumen de la evidencia (la carpeta externa de la app); null si no esta montado. */
    private fun almacenamientoLibreMb(): Long? = runCatching {
        val carpeta = context.getExternalFilesDir(null) ?: context.filesDir
        StatFs(carpeta.path).availableBytes / (1024 * 1024)
    }.getOrNull()

    // Con el foreground service en marcha el proceso nunca baja de "servicio en primer
    // plano"; solo IMPORTANCE_FOREGROUND significa que hay una pantalla delante.
    private fun appEnPrimerPlano(): Boolean {
        val info = ActivityManager.RunningAppProcessInfo()
        ActivityManager.getMyMemoryState(info)
        return info.importance == ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND
    }

    companion object {
        private const val TAG = "LatidoDePresencia"
        private const val RUTA = "presence"
        private const val INTERVALO_INICIAL_S = 30L
        private const val INTERVALO_MINIMO_S = 10L
        private const val INTERVALO_MAXIMO_S = 300L
        private const val TIMEOUT_MILLIS = 10_000

        // El GPS va mas rapido que el latido para que cada uno lleve un fix reciente,
        // pero no al segundo como el mapa: esto corre todo el turno.
        private const val INTERVALO_GPS_MILLIS = 15_000L
        private const val DISTANCIA_GPS_M = 10f
        private const val ESPERA_PERMISO_MILLIS = 5_000L

        /** El cuerpo del POST. Sin posicion se omiten las coordenadas: nunca 0.0. */
        fun cuerpoDelLatido(datos: DatosDelLatido): JSONObject {
            val cuerpo = JSONObject()
                .put("at", iso(datos.atMillis))
                .put("app_state", if (datos.enPrimerPlano) "foreground" else "background")
            datos.posicion?.let { p ->
                cuerpo.put("latitude", p.latitud).put("longitude", p.longitud)
                    .put("position_at", iso(p.tomadaEnMillis))
                p.precisionM?.let { cuerpo.put("accuracy_m", it.toDouble()) }
            }
            datos.bateriaPct?.let { cuerpo.put("battery_pct", it) }
            datos.cargando?.let { cuerpo.put("charging", it) }
            datos.bwcId?.let { cuerpo.put("bwc_id", it) }
            datos.bodycam?.let { cuerpo.put("bodycam", it) }
            datos.bodycamPosicion?.let { cuerpo.put("bodycam_position", posicionDeBodycam(it)) }
            datos.bodycamSalud?.let { cuerpo.put("bodycam_health", it) }
            datos.appVersionCode?.let { cuerpo.put("app_version_code", it) }
            datos.appVersion?.let { cuerpo.put("app_version", it) }
            datos.almacenamientoLibreMb?.let { cuerpo.put("storage_free_mb", it) }
            datos.resultadoDeActualizacion?.let { cuerpo.put("app_update_result", ActualizacionDeLaApp.resultadoEnJson(it)) }
            return cuerpo
        }

        private fun posicionDeBodycam(p: PosicionDeBodycam): JSONObject {
            val json = JSONObject().put("latitude", p.latitud).put("longitude", p.longitud).put("age_s", p.edadS)
            p.precisionM?.let { json.put("accuracy_m", it) }
            return json
        }

        /**
         * `bodycam_settings` de la respuesta (presence.md «Recording settings»): unidad y
         * perfil. Null si no viene, si falta algo o si el perfil no es uno que admita la W1.
         */
        fun perfilDeGrabacion(respuesta: String): Pair<String, String>? = try {
            val ajustes = JSONObject(respuesta).optJSONObject("bodycam_settings")
            val bwcId = ajustes?.optString("bwc_id").orEmpty()
            val perfil = ajustes?.optString("recording_profile").orEmpty()
            if (bwcId.isNotEmpty() && perfil in BodycamRepository.PERFILES_DE_GRABACION) bwcId to perfil else null
        } catch (e: JSONException) {
            null
        }

        /** `next_in_s` acotado a 10–300 s; null si no viene o no se entiende. */
        fun intervaloDeRespuesta(respuesta: String): Long? = try {
            JSONObject(respuesta).optLong("next_in_s", 0L)
                .takeIf { it > 0 }
                ?.coerceIn(INTERVALO_MINIMO_S, INTERVALO_MAXIMO_S)
        } catch (e: JSONException) {
            null
        }

        private fun iso(millis: Long): String =
            SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
                .apply { timeZone = TimeZone.getTimeZone("UTC") }
                .format(Date(millis))
    }
}
