package com.delta.aeria_nexus_prototype.data

import android.util.Log
import com.delta.aeria_nexus_prototype.data.model.EvidenceClass
import com.delta.aeria_nexus_prototype.data.model.Priority
import com.delta.aeria_nexus_prototype.data.red.ConexionBackend
import com.delta.aeria_nexus_prototype.data.upload.UploadConfig
import java.io.IOException
import java.net.HttpURLConnection
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** Un incidente que subio la bodycam del agente directamente a Nexus (incident-annotation.md). */
data class IncidenteDeBodycam(
    val id: String,
    val creadoEn: String,
    val tipo: String,
    val prioridad: Priority?,
    val ubicacion: String,
    val camara: String,
    val incidenteDeCamara: String,
    val anotable: Boolean,
    val anotado: Boolean,
)

/** Un fichero de evidencia del incidente: solo los de kind "evidence" se clasifican. */
data class FicheroDeEvidencia(val id: String, val etiqueta: String, val clasificacion: EvidenceClass?)

/** La ficha completa que manda el agente. Se envia entera cada vez, no solo lo que cambia. */
data class Anotacion(
    val prioridad: Priority,
    val ubicacion: String,
    val latitud: Double?,
    val longitud: Double?,
    val narrativa: String,
    val testigos: Int,
    val clasificaciones: Map<String, EvidenceClass>,
)

enum class ResultadoDeAnotar { GUARDADA, NO_ANOTABLE, NO_ENCONTRADO, INVALIDA, CONFLICTO, SIN_SESION, ERROR }

/**
 * Lista y completa en Nexus los incidentes de la bodycam. Solo datos: el video no se
 * descarga ni se toca, y anotar no lanza el analisis (decision del usuario, 2-dic-2026).
 */
class AnotacionesBackend(private val config: UploadConfig) {

    /** Null si no hay sesion o no hubo respuesta: no es lo mismo que una lista vacia. */
    fun listar(): List<IncidenteDeBodycam>? =
        get("incidents/?source=bodycam&limit=$LIMITE")?.let(::leerLista)

    fun ficheros(incidenteId: String): List<FicheroDeEvidencia>? =
        get("incidents/$incidenteId/files/")?.let(::leerFicheros)

    /** La ultima anotacion del agente, para no borrarla al mandar la ficha entera. */
    fun anotacionActual(incidenteId: String): Anotacion? =
        get("incidents/$incidenteId/")?.let(::leerAnotacionDelDetalle)

    fun anotar(incidenteId: String, annotationId: String, anotacion: Anotacion): ResultadoDeAnotar {
        val base = config.apiUrl()
        val token = config.token()
        if (base.isBlank() || token == null) return ResultadoDeAnotar.SIN_SESION
        var conexion: HttpURLConnection? = null
        return try {
            conexion = ConexionBackend.abrir("${base}incidents/$incidenteId/annotations/")
            conexion.requestMethod = "POST"
            prepararConexion(conexion, token)
            conexion.doOutput = true
            conexion.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            val cuerpo = cuerpoDeAnotacion(annotationId, anotacion).toString()
            conexion.outputStream.use { it.write(cuerpo.toByteArray(Charsets.UTF_8)) }
            val codigo = conexion.responseCode
            config.avisarSiRechazo(conexion, codigo)
            val error = conexion.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
            leerAnotar(codigo, error)
        } catch (e: IOException) {
            Log.w(TAG, "POST anotacion sin respuesta: ${e.javaClass.simpleName}")
            ResultadoDeAnotar.ERROR
        } finally {
            conexion?.disconnect()
        }
    }

    private fun get(ruta: String): String? {
        val base = config.apiUrl()
        val token = config.token() ?: return null
        if (base.isBlank()) return null
        var conexion: HttpURLConnection? = null
        return try {
            conexion = ConexionBackend.abrir(base + ruta)
            prepararConexion(conexion, token)
            val codigo = conexion.responseCode
            config.avisarSiRechazo(conexion, codigo)
            if (codigo == HttpURLConnection.HTTP_OK) {
                conexion.inputStream.bufferedReader().use { it.readText() }
            } else {
                Log.w(TAG, "GET de anotaciones: $codigo")
                null
            }
        } catch (e: IOException) {
            Log.w(TAG, "GET de anotaciones sin respuesta: ${e.javaClass.simpleName}")
            null
        } finally {
            conexion?.disconnect()
        }
    }

    private fun prepararConexion(conexion: HttpURLConnection, token: String) {
        conexion.connectTimeout = TIMEOUT_MILLIS
        conexion.readTimeout = TIMEOUT_MILLIS
        conexion.setRequestProperty("Accept", "application/json")
        conexion.setRequestProperty("Authorization", "Bearer $token")
    }

    companion object {
        private const val TAG = "AnotacionesBackend"
        private const val TIMEOUT_MILLIS = 15_000
        private const val LIMITE = 50

        // En OPS el agente no elige el tipo: la app pone siempre este, y aqui igual.
        const val TIPO = "Field Incident"
        const val CODIGO_DE_TIPO = "FIELD"

        fun leerLista(cuerpo: String): List<IncidenteDeBodycam>? = try {
            val resultados = JSONObject(cuerpo).optJSONArray("results") ?: JSONArray()
            (0 until resultados.length()).mapNotNull { leerIncidente(resultados.getJSONObject(it)) }
        } catch (e: JSONException) {
            null
        }

        private fun leerIncidente(json: JSONObject): IncidenteDeBodycam? {
            val fuentes = json.optJSONArray("sources") ?: JSONArray()
            val deBodycam = (0 until fuentes.length()).map { fuentes.getJSONObject(it) }
                .firstOrNull { it.optString("kind") == "bodycam" } ?: return null
            return IncidenteDeBodycam(
                id = json.optString("id"),
                creadoEn = json.optString("created_at"),
                tipo = json.optString("type"),
                prioridad = prioridadDe(json.optString("priority")),
                ubicacion = json.optString("location"),
                camara = deBodycam.optString("device_id"),
                incidenteDeCamara = deBodycam.optString("device_incident_id"),
                anotable = json.optBoolean("annotatable"),
                anotado = !json.isNull("agent_annotation"),
            )
        }

        fun leerFicheros(cuerpo: String): List<FicheroDeEvidencia>? = try {
            val array = JSONArray(cuerpo)
            (0 until array.length()).map { array.getJSONObject(it) }
                .filter { it.optString("kind") == "evidence" }
                .map { FicheroDeEvidencia(it.optString("id"), it.optString("label"), claseDe(it.optString("classification"))) }
        } catch (e: JSONException) {
            null
        }

        fun leerAnotacionDelDetalle(cuerpo: String): Anotacion? = try {
            JSONObject(cuerpo).optJSONObject("agent_annotation")?.let(::leerAnotacion)
        } catch (e: JSONException) {
            null
        }

        private fun leerAnotacion(json: JSONObject): Anotacion {
            val ubicacion = json.optJSONObject("location")
            val evidencia = json.optJSONArray("evidence") ?: JSONArray()
            val clases = (0 until evidencia.length()).map { evidencia.getJSONObject(it) }
                .mapNotNull { e -> claseDe(e.optString("classification"))?.let { e.optString("file_id") to it } }
            return Anotacion(
                prioridad = prioridadDe(json.optString("priority")) ?: Priority.MEDIUM,
                ubicacion = ubicacion?.optString("text").orEmpty(),
                latitud = ubicacion?.takeIf { it.has("latitude") }?.optDouble("latitude"),
                longitud = ubicacion?.takeIf { it.has("longitude") }?.optDouble("longitude"),
                narrativa = json.optString("narrative"),
                testigos = json.optInt("witness_count"),
                clasificaciones = clases.toMap(),
            )
        }

        fun cuerpoDeAnotacion(annotationId: String, a: Anotacion): JSONObject {
            val ubicacion = JSONObject().put("text", a.ubicacion)
            // Las coordenadas van juntas y nunca 0,0 (contrato).
            if (a.latitud != null && a.longitud != null && !(a.latitud == 0.0 && a.longitud == 0.0)) {
                ubicacion.put("latitude", a.latitud).put("longitude", a.longitud)
            }
            val evidencia = JSONArray()
            a.clasificaciones.forEach { (fichero, clase) ->
                evidencia.put(JSONObject().put("file_id", fichero).put("classification", clase.name))
            }
            val cuerpo = JSONObject()
                .put("annotation_id", annotationId)
                .put("type", TIPO)
                .put("type_code", CODIGO_DE_TIPO)
                .put("priority", a.prioridad.name.lowercase())
                .put("location", ubicacion)
                .put("witness_count", a.testigos)
                .put("evidence", evidencia)
            if (a.narrativa.isNotBlank()) cuerpo.put("narrative", a.narrativa)
            return cuerpo
        }

        fun leerAnotar(codigo: Int, error: String): ResultadoDeAnotar {
            val code = try { JSONObject(error).optString("code") } catch (e: JSONException) { "" }
            return when {
                codigo == 200 || codigo == 201 -> ResultadoDeAnotar.GUARDADA
                codigo == 401 || codigo == 403 -> ResultadoDeAnotar.SIN_SESION
                codigo == 404 -> ResultadoDeAnotar.NO_ENCONTRADO
                codigo == 400 -> ResultadoDeAnotar.INVALIDA
                code == "not_annotatable" -> ResultadoDeAnotar.NO_ANOTABLE
                code == "annotation_id_conflict" -> ResultadoDeAnotar.CONFLICTO
                else -> ResultadoDeAnotar.ERROR
            }
        }

        private fun prioridadDe(texto: String): Priority? =
            Priority.entries.firstOrNull { it.name.equals(texto, ignoreCase = true) }

        private fun claseDe(texto: String): EvidenceClass? = EvidenceClass.entries.firstOrNull { it.name == texto }
    }
}
