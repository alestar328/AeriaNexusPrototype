package com.delta.aeria_nexus_prototype.data

import org.json.JSONObject

/**
 * Ultimo estado de la bodycam (TOR linea 110, presence.md «Bodycam health»): bateria,
 * almacenamiento y cola de subidas, tal como llego en un STATUS cifrado. Va atado a la
 * conexion y a la unidad de ese STATUS, igual que [FixDeBodycam].
 */
class InformeDeSalud(
    val datos: JSONObject,
    val recibidoEnMillis: Long,
    val unidad: String,
    val conexion: ConexionBodycam,
)

object SaludDeBodycam {

    /**
     * El `health` de un STATUS, mas `battery_pct` sacado del `battery` de ese mismo STATUS.
     * Null sin `health` o sin `unit_id`. Quien llama ya ha comprobado que llego cifrado:
     * en claro cualquiera podria decir `pending_uploads: 0` y el panel daria todo por subido.
     */
    fun leer(estado: JSONObject, conexion: ConexionBodycam, ahoraMillis: Long): InformeDeSalud? {
        val unidad = estado.optString("unit_id").takeIf { it.isNotEmpty() } ?: return null
        val salud = estado.optJSONObject("health") ?: return null
        // Copia: el STATUS se descarta, y el informe se envia tal cual llego.
        val datos = JSONObject(salud.toString())
        bateriaDe(estado)?.let { datos.put("battery_pct", it) }
        return InformeDeSalud(datos, ahoraMillis, unidad, conexion)
    }

    /** El bloque `bodycam_health` del latido, o null si no es de [bwcId], de esta conexion o reciente. */
    fun paraElLatido(
        informe: InformeDeSalud?,
        bwcId: String?,
        conexionActual: ConexionBodycam?,
        ahoraMillis: Long,
    ): JSONObject? {
        if (informe == null || bwcId != informe.unidad || conexionActual !== informe.conexion) return null
        val transcurridoMillis = ahoraMillis - informe.recibidoEnMillis
        if (transcurridoMillis < 0) return null
        val edad = transcurridoMillis / 1_000
        if (edad > GpsDeBodycam.EDAD_MAXIMA_S) return null
        return JSONObject(informe.datos.toString()).put("age_s", edad)
    }

    // Si falta o no es un porcentaje se omite: un valor guardado de antes no es de este STATUS.
    private fun bateriaDe(estado: JSONObject): Int? {
        val valor = estado.opt("battery") as? Number ?: return null
        return valor.toInt().takeIf { it in 0..100 }
    }
}
