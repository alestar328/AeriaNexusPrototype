package com.delta.aeria_nexus_prototype.data

import org.json.JSONObject

/**
 * Ultimo fix GPS de la bodycam, tal como llego en un STATUS (presence.md, «Bodycam position»).
 * Va atado a la conexion y a la unidad de ese mismo STATUS: una posicion nunca puede pasar
 * a otra camara. [recibidoEnMillis] es del reloj monotono del telefono, no de la hora.
 */
class FixDeBodycam(
    val latitud: Double,
    val longitud: Double,
    val precisionM: Double?,
    val edadS: Long,
    val recibidoEnMillis: Long,
    val unidad: String,
    val conexion: ConexionBodycam,
)

/** Lo que se reenvia en el latido como `bodycam_position`. */
data class PosicionDeBodycam(
    val latitud: Double,
    val longitud: Double,
    val precisionM: Double?,
    val edadS: Long,
)

object GpsDeBodycam {

    /** Pasados 10 minutos el fix ya no dice donde esta la camara: no se envia. */
    const val EDAD_MAXIMA_S = 600L

    /**
     * El `gps` de un STATUS, o null si no viene, no es valido o falta `unit_id`.
     * Quien llama ya ha comprobado que el STATUS llego cifrado (v2): una posicion no se
     * acepta de un enlace en claro, que en modo transicion puede abrir cualquiera.
     */
    fun leer(estado: JSONObject, conexion: ConexionBodycam, ahoraMillis: Long): FixDeBodycam? {
        val unidad = estado.optString("unit_id").takeIf { it.isNotEmpty() } ?: return null
        val gps = estado.optJSONObject("gps") ?: return null
        return fixDe(gps, unidad, conexion, ahoraMillis)
    }

    /**
     * La linea `SOS_POS:{json}` que manda la W1 justo despues de abrir un SOS (TOR 92), con
     * el mismo JSON que el `gps` del STATUS. [unidad] es la del ultimo STATUS: la linea no
     * la trae. Mismas condiciones que [leer]: solo por el canal cifrado.
     */
    fun leerSosPos(linea: String, unidad: String?, conexion: ConexionBodycam, ahoraMillis: Long): FixDeBodycam? {
        if (unidad.isNullOrEmpty()) return null
        val gps = try {
            JSONObject(linea.removePrefix(PREFIJO_SOS_POS))
        } catch (e: org.json.JSONException) {
            return null
        }
        return fixDe(gps, unidad, conexion, ahoraMillis)
    }

    const val PREFIJO_SOS_POS = "SOS_POS:"

    private fun fixDe(gps: JSONObject, unidad: String, conexion: ConexionBodycam, ahoraMillis: Long): FixDeBodycam? {
        val latitud = gps.optDouble("lat", Double.NaN)
        val longitud = gps.optDouble("lon", Double.NaN)
        val edad = gps.optLong("age_s", -1L)
        if (!coordenadasValidas(latitud, longitud) || edad !in 0..EDAD_MAXIMA_S) return null
        val precision = gps.optDouble("acc_m", Double.NaN).takeIf { it.isFinite() && it >= 0.0 }
        return FixDeBodycam(latitud, longitud, precision, edad, ahoraMillis, unidad, conexion)
    }

    /**
     * La posicion para el latido, o null si no es de la unidad que va en `bwc_id`, si la
     * conexion ya no es la actual o si el fix es demasiado viejo.
     */
    fun paraElLatido(
        fix: FixDeBodycam?,
        bwcId: String?,
        conexionActual: ConexionBodycam?,
        ahoraMillis: Long,
    ): PosicionDeBodycam? {
        if (fix == null || bwcId != fix.unidad || conexionActual !== fix.conexion) return null
        val transcurridoMillis = ahoraMillis - fix.recibidoEnMillis
        if (transcurridoMillis < 0) return null
        val edad = fix.edadS + transcurridoMillis / 1_000
        if (edad > EDAD_MAXIMA_S) return null
        return PosicionDeBodycam(fix.latitud, fix.longitud, fix.precisionM, edad)
    }

    private fun coordenadasValidas(latitud: Double, longitud: Double): Boolean =
        latitud in -90.0..90.0 && longitud in -180.0..180.0 && !(latitud == 0.0 && longitud == 0.0)
}
