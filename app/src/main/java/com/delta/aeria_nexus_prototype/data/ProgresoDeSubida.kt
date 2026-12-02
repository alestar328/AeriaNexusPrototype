package com.delta.aeria_nexus_prototype.data

import org.json.JSONObject

/**
 * Como va la subida de un incidente de la bodycam (upload-protocol.md §5.3 y §5.4).
 * [estado] y [motivo] se guardan tal cual: hay que aceptar valores que no se conocen.
 */
data class ProgresoDeSubida(
    val incidente: String,
    val porcentaje: Int,
    val estado: String,
    val motivo: String,
)

/** Que hacer con el aviso de un incidente cuando cambia su estado. */
enum class AvisoDeSubida { NADA, SUAVE, NORMAL, QUITAR }

object LineasDeSubida {

    const val SUBIENDO = "uploading"
    const val REINTENTANDO = "retrying"
    const val EN_PAUSA = "paused"
    const val ENTREGADA = "delivered"
    const val CANCELADA = "cancelled"
    const val RECHAZADA = "rejected"
    const val FALLIDA = "failed"

    // La camara esta uniendo y cifrando el video al dejar de grabar; aun no sube.
    const val PREPARANDO = "closing"

    // Bateria baja y sin cargar: la camara para la subida hasta que la enchufen.
    const val ESPERANDO_CARGA = "waiting_charge"

    /** `UPLOAD_PROGRESS:INC_000032:45:retrying:network`; el motivo es opcional. */
    fun leerProgreso(linea: String): ProgresoDeSubida? {
        val partes = linea.split(":")
        if (partes.size !in 4..5 || partes[0] != "UPLOAD_PROGRESS" || partes[1].isEmpty()) return null
        val porcentaje = partes[2].toIntOrNull()?.coerceIn(0, 100) ?: return null
        return ProgresoDeSubida(partes[1], porcentaje, partes[3], partes.getOrElse(4) { "" })
    }

    /** `UPLOAD_REJECTED:INC_000032:profile_suspended`: un rechazo es un estado mas. */
    fun leerRechazo(linea: String): ProgresoDeSubida? {
        val partes = linea.split(":")
        if (partes.size != 3 || partes[0] != "UPLOAD_REJECTED" || partes[1].isEmpty()) return null
        return ProgresoDeSubida(partes[1], 0, RECHAZADA, partes[2])
    }

    /** Los campos de §5.3 y §5.4 de una fila de `UPLOADS`; `""` es «sin dato». */
    fun deLaFila(fila: JSONObject): ProgresoDeSubida? {
        val id = fila.optString("id")
        val estado = fila.optString("upload_state")
        val rechazo = fila.optString("rejected")
        return when {
            estado.isNotEmpty() ->
                ProgresoDeSubida(id, fila.optInt("progress").coerceIn(0, 100), estado, fila.optString("upload_error"))
            rechazo.isNotEmpty() -> ProgresoDeSubida(id, 0, RECHAZADA, rechazo)
            else -> null
        }
    }

    /** La fila con su nuevo progreso. Entregar y cancelar cambian tambien sus marcas. */
    fun aplicar(subida: SubidaDeEvidencia, progreso: ProgresoDeSubida): SubidaDeEvidencia = when (progreso.estado) {
        ENTREGADA -> subida.copy(progreso = progreso, entregada = true)
        CANCELADA -> subida.copy(progreso = progreso, cancelada = true)
        SUBIENDO -> subida.copy(progreso = progreso, cancelada = false)
        else -> subida.copy(progreso = progreso)
    }

    /**
     * Un aviso por incidente y por cambio, no uno por linea: la camara manda una cada 5 %.
     * Volver a subir quita el aviso de un reintento o una pausa, que ya no es verdad.
     */
    fun aviso(estadoAnterior: String?, nuevo: String): AvisoDeSubida = when {
        nuevo == estadoAnterior -> AvisoDeSubida.NADA
        // Esperar carga pide algo al agente (enchufar la camara): no basta un aviso discreto.
        nuevo == REINTENTANDO || nuevo == FALLIDA || nuevo == RECHAZADA || nuevo == ESPERANDO_CARGA -> AvisoDeSubida.NORMAL
        nuevo == EN_PAUSA -> AvisoDeSubida.SUAVE
        nuevo == ENTREGADA || nuevo == CANCELADA -> AvisoDeSubida.QUITAR
        nuevo == SUBIENDO && estadoAnterior in ESTADOS_CON_AVISO_QUE_CADUCA -> AvisoDeSubida.QUITAR
        else -> AvisoDeSubida.NADA
    }

    private val ESTADOS_CON_AVISO_QUE_CADUCA = setOf(REINTENTANDO, EN_PAUSA, ESPERANDO_CARGA)

    /** El motivo en palabras del agente. Uno desconocido se enseña tal cual, sin guiones bajos. */
    fun textoDelMotivo(estado: String, motivo: String): String = when (motivo) {
        "" -> if (estado == RECHAZADA) "Rejected by the server" else ""
        "network" -> "No connection"
        "server_error" -> "Server error"
        "error" -> "Upload error"
        "retries_exhausted" -> "Gave up after several attempts"
        "integrity_failed" -> "Integrity check failed"
        "sos" -> "Paused for the SOS"
        "ptt" -> "Paused for push-to-talk"
        "live" -> "Paused for the live view"
        "low_battery" -> "Camera battery low: plug it in to continue"
        "close_failed" -> "Could not prepare the video on the camera"
        "unauthorized" -> "Session rejected"
        "profile_suspended" -> "Profile suspended"
        "profile_revoked" -> "Profile revoked"
        else -> motivo.replace('_', ' ').replaceFirstChar { it.uppercase() }
    }
}
