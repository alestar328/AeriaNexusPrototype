package com.delta.aeria_nexus_prototype.data

import android.util.Log
import com.delta.aeria_nexus_prototype.data.model.ConfidenceLevel
import com.delta.aeria_nexus_prototype.data.model.EvidenceRef
import com.delta.aeria_nexus_prototype.data.model.EvidenceSource
import com.delta.aeria_nexus_prototype.data.model.IncidentStatus
import com.delta.aeria_nexus_prototype.data.model.NarrativeSegment
import com.delta.aeria_nexus_prototype.data.model.Officer
import com.delta.aeria_nexus_prototype.data.model.Priority
import com.delta.aeria_nexus_prototype.data.model.ReportEvidence
import com.delta.aeria_nexus_prototype.data.model.ReportEvidenceStatus
import com.delta.aeria_nexus_prototype.data.model.ReportIncident
import com.delta.aeria_nexus_prototype.data.model.Suspect
import com.delta.aeria_nexus_prototype.data.red.ConexionBackend
import com.delta.aeria_nexus_prototype.data.upload.UploadConfig
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URLEncoder
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** En que punto esta el informe que redacta AeriaOne. */
enum class EstadoDelInforme {
    LISTO,
    ANALIZANDO,

    /** El incidente llego, pero el analisis no ha empezado. Solo arranca solo con un video. */
    SIN_EMPEZAR,

    /** El analisis termino sin nada que contar. */
    SIN_NARRATIVA,

    ANALISIS_FALLIDO,

    /** AeriaOne no tiene nada subido de este incidente. */
    NO_SUBIDO,

    SIN_SESION,

    /** Sin red, o una respuesta del servidor que no se entiende. */
    ERROR,
}

/** Lo que contesta AeriaOne al pedirle que genere el borrador. */
enum class RespuestaDeGenerar {
    /** Ha empezado, ya estaba en marcha o el informe ya lo cubre todo. */
    ACEPTADA,

    /** El informe ya esta aprobado o enviado. */
    BLOQUEADO,
    SIN_EVIDENCIA,
    NO_SUBIDO,
    SIN_SESION,
    ERROR,
}

/** Una pieza que no se pudo analizar. [motivo] es el codigo del contrato. */
data class PiezaOmitida(val evidenceId: String, val tipo: String, val motivo: String)

/** De que evidencia sale el informe y que le falta (bloque `analysis` del contrato). */
data class CoberturaDelInforme(
    val incluidas: Int,
    val pendientes: Int,
    val omitidas: List<PiezaOmitida>,
    val sePuedeGenerar: Boolean,
    val avisoDeCustodia: Boolean,
)

/**
 * [informe] solo viene con [EstadoDelInforme.LISTO]. [cobertura] falta si no hay
 * incidente o si el servidor es de una version anterior.
 */
data class ResultadoDelInforme(
    val estado: EstadoDelInforme,
    val informe: ReportIncident? = null,
    val cobertura: CoberturaDelInforme? = null,
)

/**
 * Pide y lee el informe que el LLM de AeriaOne redacta con toda la evidencia subida.
 * Contrato: aeria-contracts openapi.yaml, /api/incidents/by-device-id.
 *
 * Leerlo no cuesta nada. Generarlo si, y el servidor solo lo hace si hay evidencia
 * nueva o el intento anterior fallo. El telefono no llama al LLM: la clave del
 * proveedor no puede ir dentro del APK.
 */
class InformeBackend(private val config: UploadConfig) {

    fun pedir(incidentId: String): ResultadoDelInforme {
        val base = config.apiUrl()
        val token = config.token()
        if (base.isBlank() || token == null) return ResultadoDelInforme(EstadoDelInforme.SIN_SESION)
        var conexion: HttpURLConnection? = null
        return try {
            val id = URLEncoder.encode(incidentId, "UTF-8")
            conexion = ConexionBackend.abrir("${base}incidents/by-device-id?device_incident_id=$id")
            conexion.connectTimeout = TIMEOUT_MILLIS
            conexion.readTimeout = TIMEOUT_MILLIS
            conexion.setRequestProperty("Authorization", "Bearer $token")
            val codigo = conexion.responseCode
            config.avisarSiRechazo(conexion, codigo)
            leerRespuesta(conexion, codigo, incidentId)
        } catch (e: IOException) {
            Log.w(TAG, "GET informe sin respuesta: ${e.javaClass.simpleName}")
            ResultadoDelInforme(EstadoDelInforme.ERROR)
        } finally {
            conexion?.disconnect()
        }
    }

    fun generar(incidentId: String): RespuestaDeGenerar {
        val base = config.apiUrl()
        val token = config.token()
        if (base.isBlank() || token == null) return RespuestaDeGenerar.SIN_SESION
        var conexion: HttpURLConnection? = null
        return try {
            conexion = ConexionBackend.abrir("${base}incidents/by-device-id/generate")
            conexion.requestMethod = "POST"
            conexion.connectTimeout = TIMEOUT_MILLIS
            conexion.readTimeout = TIMEOUT_MILLIS
            conexion.doOutput = true
            conexion.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            conexion.setRequestProperty("Authorization", "Bearer $token")
            val cuerpo = JSONObject().put("device_incident_id", incidentId).toString()
            conexion.outputStream.use { it.write(cuerpo.toByteArray(Charsets.UTF_8)) }
            val codigo = conexion.responseCode
            config.avisarSiRechazo(conexion, codigo)
            val esJson = conexion.contentType.orEmpty().startsWith("application/json")
            val error = conexion.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
            leerGenerar(codigo, if (esJson) error else "")
        } catch (e: IOException) {
            Log.w(TAG, "POST generate sin respuesta: ${e.javaClass.simpleName}")
            RespuestaDeGenerar.ERROR
        } finally {
            conexion?.disconnect()
        }
    }

    private fun leerRespuesta(
        conexion: HttpURLConnection,
        codigo: Int,
        incidentId: String,
    ): ResultadoDelInforme {
        val esJson = conexion.contentType.orEmpty().startsWith("application/json")
        return when {
            codigo == HttpURLConnection.HTTP_OK ->
                leer(conexion.inputStream.bufferedReader().use { it.readText() }, incidentId)
            codigo == HttpURLConnection.HTTP_UNAUTHORIZED || codigo == HttpURLConnection.HTTP_FORBIDDEN ->
                ResultadoDelInforme(EstadoDelInforme.SIN_SESION)
            // Un 404 que no es JSON no habla del incidente: el servidor es de una
            // version anterior y no tiene esta ruta.
            codigo == HttpURLConnection.HTTP_NOT_FOUND && esJson ->
                ResultadoDelInforme(EstadoDelInforme.NO_SUBIDO)
            else -> {
                Log.w(TAG, "GET informe: $codigo")
                ResultadoDelInforme(EstadoDelInforme.ERROR)
            }
        }
    }

    companion object {
        private const val TAG = "InformeBackend"
        private const val TIMEOUT_MILLIS = 15_000

        /** [error] es el cuerpo JSON de un fallo, o vacio si la respuesta no era JSON. */
        fun leerGenerar(codigo: Int, error: String): RespuestaDeGenerar = when (codigo) {
            HttpURLConnection.HTTP_OK, HttpURLConnection.HTTP_ACCEPTED -> RespuestaDeGenerar.ACEPTADA
            HttpURLConnection.HTTP_UNAUTHORIZED, HttpURLConnection.HTTP_FORBIDDEN ->
                RespuestaDeGenerar.SIN_SESION
            // Sin JSON, el 404 es de un servidor anterior que no tiene esta ruta.
            HttpURLConnection.HTTP_NOT_FOUND ->
                if (error.isBlank()) RespuestaDeGenerar.ERROR else RespuestaDeGenerar.NO_SUBIDO
            HttpURLConnection.HTTP_CONFLICT -> when (codigoDeError(error)) {
                "report_locked" -> RespuestaDeGenerar.BLOQUEADO
                "no_evidence" -> RespuestaDeGenerar.SIN_EVIDENCIA
                else -> RespuestaDeGenerar.ERROR
            }
            else -> RespuestaDeGenerar.ERROR
        }

        private fun codigoDeError(cuerpo: String): String =
            try { JSONObject(cuerpo).texto("code") } catch (e: JSONException) { "" }

        /** [incidentId] es el del telefono; el UUID del backend no se usa en la app. */
        fun leer(cuerpo: String, incidentId: String): ResultadoDelInforme = try {
            val json = JSONObject(cuerpo)
            leerEstado(json, incidentId).copy(cobertura = json.optJSONObject("analysis")?.let(::leerCobertura))
        } catch (e: JSONException) {
            // No se escribe en el log: el mensaje puede llevar un trozo del informe.
            ResultadoDelInforme(EstadoDelInforme.ERROR)
        }

        private fun leerEstado(json: JSONObject, incidentId: String): ResultadoDelInforme =
            when (json.getJSONObject("incident_processing_status").getString("status")) {
                "COMPLETED" -> {
                    val informe = leerInforme(json, incidentId)
                    if (informe.narrative.isEmpty()) {
                        ResultadoDelInforme(EstadoDelInforme.SIN_NARRATIVA)
                    } else {
                        ResultadoDelInforme(EstadoDelInforme.LISTO, informe)
                    }
                }
                // A medio analizar puede haber parrafos guardados: no se ensenan.
                "UPLOADING_TO_AZURE", "INDEXING", "EXTRACTING_INSIGHTS" ->
                    ResultadoDelInforme(EstadoDelInforme.ANALIZANDO)
                "PENDING" -> ResultadoDelInforme(EstadoDelInforme.SIN_EMPEZAR)
                "FAILED" -> ResultadoDelInforme(EstadoDelInforme.ANALISIS_FALLIDO)
                else -> ResultadoDelInforme(EstadoDelInforme.ERROR)
            }

        private fun leerCobertura(json: JSONObject) = CoberturaDelInforme(
            incluidas = json.optInt("included"),
            pendientes = json.optInt("pending"),
            omitidas = json.optJSONArray("skipped").objetos().map {
                PiezaOmitida(it.texto("evidenceId"), it.texto("mediaType"), it.texto("reason"))
            },
            sePuedeGenerar = json.optBoolean("canGenerate"),
            avisoDeCustodia = json.optBoolean("custodyWarning"),
        )

        private fun leerInforme(json: JSONObject, incidentId: String) = ReportIncident(
            id = incidentId,
            caseNumber = json.texto("caseNumber"),
            type = json.texto("type"),
            typeCode = json.texto("typeCode"),
            status = IncidentStatus.entries.find { it.name.equals(json.texto("status"), ignoreCase = true) }
                ?: IncidentStatus.NEEDS_REVIEW,
            priority = Priority.entries.find { it.name.equals(json.texto("priority"), ignoreCase = true) }
                ?: Priority.MEDIUM,
            location = json.texto("location"),
            date = json.texto("date"),
            startTime = json.texto("startTime"),
            duration = json.texto("duration"),
            officer = leerAgente(json.optJSONObject("officer") ?: JSONObject()),
            involvedOfficers = json.optJSONArray("involvedOfficers").objetos().map(::leerAgente),
            narrative = json.optJSONArray("narrative").objetos().map(::leerParrafo)
                .filter { it.text.isNotBlank() },
            suspects = json.optJSONArray("suspects").objetos().map(::leerSospechoso),
            evidence = json.optJSONArray("evidence").objetos().map(::leerEvidencia),
            supervisorNote = json.texto("supervisorNote").ifBlank { null },
        )

        private fun leerAgente(json: JSONObject) = Officer(
            id = json.texto("id"),
            badge = json.texto("badge"),
            name = json.texto("name"),
            rank = json.texto("rank"),
            unit = json.texto("unit"),
            email = json.texto("email"),
        )

        private fun leerParrafo(json: JSONObject) = NarrativeSegment(
            id = json.texto("id"),
            text = json.texto("text"),
            // Una confianza que no se reconoce cuenta como baja, para que el agente la revise.
            confidence = ConfidenceLevel.entries
                .find { it.name.equals(json.texto("confidence"), ignoreCase = true) }
                ?: ConfidenceLevel.LOW,
            evidenceRef = json.optJSONObject("evidenceRef")?.let { leerReferencia(it) },
        )

        private fun leerReferencia(json: JSONObject) = EvidenceRef(
            clipStart = json.texto("clipStart"),
            clipEnd = json.texto("clipEnd"),
            transcriptSnippet = json.texto("transcriptSnippet"),
            source = leerOrigen(json),
        )

        private fun leerSospechoso(json: JSONObject): Suspect {
            val cargos = json.optJSONArray("charges") ?: JSONArray()
            return Suspect(
                id = json.texto("id"),
                name = json.texto("name"),
                dob = json.texto("dob"),
                gender = json.texto("gender"),
                height = json.texto("height"),
                weight = json.texto("weight"),
                charges = (0 until cargos.length()).map { cargos.optString(it) },
            )
        }

        private fun leerEvidencia(json: JSONObject) = ReportEvidence(
            id = json.texto("id"),
            type = json.texto("type"),
            description = json.texto("description"),
            source = leerOrigen(json),
            clipStart = json.texto("clipStart"),
            clipEnd = json.texto("clipEnd"),
            status = ReportEvidenceStatus.entries
                .find { it.name.equals(json.texto("status"), ignoreCase = true) }
                ?: ReportEvidenceStatus.COLLECTED,
        )

        // El contrato lo llama phone_media: "phone" es el origen de los eventos del agente.
        private fun leerOrigen(json: JSONObject): EvidenceSource = when (val origen = json.texto("source")) {
            "phone_media" -> EvidenceSource.PHONE
            else -> EvidenceSource.entries.find { it.name.equals(origen, ignoreCase = true) }
                ?: EvidenceSource.FALCON_CORE
        }

        /** optString convierte un null de JSON en el texto "null", que saldria en el informe. */
        private fun JSONObject.texto(clave: String): String = if (isNull(clave)) "" else optString(clave)

        private fun JSONArray?.objetos(): List<JSONObject> =
            if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }
    }
}
