package com.delta.aeria_nexus_prototype.data

import android.os.SystemClock
import android.util.Log
import com.delta.aeria_nexus_prototype.data.red.ConexionBackend
import com.delta.aeria_nexus_prototype.data.upload.UploadConfig
import java.io.IOException
import java.net.HttpURLConnection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject

private const val TAG = "AgentesEnTurno"

/** Un agente en turno, tal como lo da `GET officers/on-duty` (presence.md, «Who is each marker»). */
data class FichaDeAgente(
    val nombre: String,
    val rango: String,
    val placa: String,
    val unidad: String,
    val agoraUid: Int?,
    val bwcUid: Int?,
)

object FichasDeAgentes {

    /** La respuesta de la ruta; los agentes sin nombre se descartan. */
    fun leer(respuesta: String): List<FichaDeAgente> = try {
        val resultados = JSONObject(respuesta).optJSONArray("results")
        if (resultados == null) emptyList() else (0 until resultados.length()).mapNotNull { i ->
            val o = resultados.optJSONObject(i) ?: return@mapNotNull null
            val nombre = o.optString("name").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            FichaDeAgente(
                nombre = nombre,
                rango = o.optString("rank"),
                placa = o.optString("badge"),
                unidad = o.optString("unit"),
                agoraUid = uidDe(o, "agora_uid"),
                bwcUid = uidDe(o, "bwc_uid"),
            )
        }
    } catch (e: JSONException) {
        emptyList()
    }

    /** Por uid de Agora: el del telefono y el de su bodycam llevan a la misma ficha. */
    fun porUid(fichas: List<FichaDeAgente>): Map<Int, FichaDeAgente> = buildMap {
        fichas.forEach { ficha ->
            ficha.agoraUid?.let { put(it, ficha) }
            ficha.bwcUid?.let { put(it, ficha) }
        }
    }

    // Agora trata el uid como entero sin signo de 32 bits; aqui se guarda como Int con el mismo patron.
    private fun uidDe(o: JSONObject, campo: String): Int? =
        if (o.isNull(campo)) null else o.optLong(campo, -1L).takeIf { it > 0 }?.toInt()
}

/**
 * Quien es cada marcador del Map: nombre, rango y placa de los agentes en turno. Las posiciones
 * siguen llegando por Agora; esto solo pone nombre a cada uid. Se pide al abrir el Map, cada
 * pocos minutos, y al aparecer un uid desconocido (como mucho una vez por minuto).
 */
class AgentesEnTurno(private val config: UploadConfig) {

    private val _porUid = MutableStateFlow<Map<Int, FichaDeAgente>>(emptyMap())
    val porUid: StateFlow<Map<Int, FichaDeAgente>> = _porUid.asStateFlow()

    private val turno = Mutex()
    @Volatile private var ultimaPeticionMillis = 0L

    /** Pide la lista. Sin [forzar], no repite antes de un minuto. */
    suspend fun refrescar(forzar: Boolean = false) = turno.withLock {
        val ahora = SystemClock.elapsedRealtime()
        if (!forzar && ultimaPeticionMillis > 0 && ahora - ultimaPeticionMillis < MINIMO_ENTRE_PETICIONES_MILLIS) return@withLock
        ultimaPeticionMillis = ahora
        withContext(Dispatchers.IO) { pedir() }?.let { _porUid.value = FichasDeAgentes.porUid(it) }
    }

    private fun pedir(): List<FichaDeAgente>? {
        val base = config.apiUrl()
        val token = config.token()
        if (base.isBlank() || token == null) return null
        val conexion = ConexionBackend.abrir("${base}officers/on-duty")
        return try {
            conexion.connectTimeout = TIMEOUT_MILLIS
            conexion.readTimeout = TIMEOUT_MILLIS
            conexion.setRequestProperty("Authorization", "Bearer $token")
            val codigo = conexion.responseCode
            config.avisarSiRechazo(conexion, codigo)
            if (codigo != HttpURLConnection.HTTP_OK) {
                Log.w(TAG, "GET officers/on-duty: $codigo")
                return null
            }
            FichasDeAgentes.leer(conexion.inputStream.bufferedReader().use { it.readText() })
        } catch (e: IOException) {
            null
        } finally {
            conexion.disconnect()
        }
    }

    companion object {
        const val CADA_MILLIS = 3 * 60_000L
        private const val MINIMO_ENTRE_PETICIONES_MILLIS = 60_000L
        private const val TIMEOUT_MILLIS = 10_000
    }
}
