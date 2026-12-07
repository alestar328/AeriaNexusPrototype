package com.delta.aeria_nexus_prototype.data.actualizacion

import org.json.JSONObject

/**
 * Una version de la app que anuncia Nexus en la respuesta del latido (app-updates.md §2,
 * TOR 128). La [url] va firmada y caduca a la hora; se descarga sin sesion.
 */
data class AnuncioDeActualizacion(
    val releaseId: String,
    val versionName: String,
    val versionCode: Long,
    val sha256: String,
    val tamanoBytes: Long,
    val url: String,
    val notas: String,
    val obligatoria: Boolean,
)

/** Lo que se cuenta en el siguiente latido como `app_update_result` (§5). */
data class ResultadoDeActualizacion(val releaseId: String, val estado: String, val detalle: String) {
    companion object {
        const val FALLIDA = "failed"
        const val APLAZADA = "deferred"
    }
}

/** Por que no se instala un APK descargado (§3). El detalle usa las palabras de la W1 (presence.md). */
enum class FalloDeComprobacion(val detalle: String) {
    SHA256("sha256"),
    ILEGIBLE("not_an_apk"),
    PAQUETE("package"),
    VERSION("version_code"),
    NO_ES_MAS_NUEVA("not_newer"),
    FIRMANTE("signer"),
    FIRMANTE_DESCONOCIDO("signer_unknown"),
}

/** Lo que se lee del APK descargado o de la app instalada. */
data class DatosDelPaquete(val paquete: String, val versionCode: Long, val huellaDelFirmante: String)

object ActualizacionDeLaApp {

    /** `app_update` de la respuesta del latido, o null si no viene o le falta algo. */
    fun leerAnuncio(respuesta: String): AnuncioDeActualizacion? = try {
        val json = JSONObject(respuesta).optJSONObject("app_update")
        json?.let {
            val app = it.optString("app", "phone")
            val releaseId = it.optString("release_id")
            val sha = it.optString("sha256").lowercase()
            val url = it.optString("url")
            val versionCode = it.optLong("version_code", -1L)
            if (app != "phone" || releaseId.isEmpty() || url.isEmpty() || versionCode <= 0 || !esSha256(sha)) {
                null
            } else {
                AnuncioDeActualizacion(
                    releaseId = releaseId,
                    versionName = it.optString("version_name"),
                    versionCode = versionCode,
                    sha256 = sha,
                    tamanoBytes = it.optLong("size_bytes", 0L),
                    url = url,
                    notas = it.optString("notes"),
                    obligatoria = it.optBoolean("required", false),
                )
            }
        }
    } catch (e: org.json.JSONException) {
        null
    }

    /**
     * Las comprobaciones del §3, en orden. Null si se puede instalar. [apk] es null si el
     * sistema no pudo leer el fichero como APK.
     */
    fun comprobar(
        sha256DelFichero: String,
        anuncio: AnuncioDeActualizacion,
        apk: DatosDelPaquete?,
        instalada: DatosDelPaquete,
    ): FalloDeComprobacion? = when {
        !sha256DelFichero.equals(anuncio.sha256, ignoreCase = true) -> FalloDeComprobacion.SHA256
        apk == null -> FalloDeComprobacion.ILEGIBLE
        apk.paquete != instalada.paquete -> FalloDeComprobacion.PAQUETE
        apk.versionCode != anuncio.versionCode -> FalloDeComprobacion.VERSION
        apk.versionCode <= instalada.versionCode -> FalloDeComprobacion.NO_ES_MAS_NUEVA
        apk.huellaDelFirmante.isEmpty() || instalada.huellaDelFirmante.isEmpty() -> FalloDeComprobacion.FIRMANTE_DESCONOCIDO
        apk.huellaDelFirmante != instalada.huellaDelFirmante -> FalloDeComprobacion.FIRMANTE
        else -> null
    }

    /**
     * Nunca con una grabacion, un SOS, un PTT o un directo en marcha (§4): la app se
     * reinicia al instalarse y cortaria lo que este haciendo.
     */
    fun puedeOfrecerse(capturando: Boolean, sos: Boolean, ptt: Boolean, directo: Boolean): Boolean =
        !capturando && !sos && !ptt && !directo

    fun resultadoEnJson(resultado: ResultadoDeActualizacion): JSONObject = JSONObject()
        .put("release_id", resultado.releaseId)
        .put("status", resultado.estado)
        .put("detail", resultado.detalle)

    private fun esSha256(texto: String) = texto.length == 64 && texto.all { it in '0'..'9' || it in 'a'..'f' }
}
