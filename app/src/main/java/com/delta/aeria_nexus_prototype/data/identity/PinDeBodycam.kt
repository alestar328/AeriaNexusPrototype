package com.delta.aeria_nexus_prototype.data.identity

import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import org.json.JSONObject

/**
 * Estado del PIN de bodycam en Nexus, tal como lo devuelve `PUT iam/me/bodycam-pin`
 * (transport.md §4.6). Las fechas vienen en ISO-8601; null si no las manda.
 */
data class PinDeBodycam(
    val fijado: Boolean,
    val fijadoEn: String?,
    val bloqueadoHasta: String?,
) {
    companion object {
        /** `code` del 400 cuando el PIN es debil: seis iguales o una secuencia. */
        const val CODIGO_PIN_DEBIL = "weak_pin"

        fun desdeJson(json: JSONObject) = PinDeBodycam(
            fijado = json.optBoolean("bodycam_pin_set"),
            fijadoEn = textoOpcional(json, "bodycam_pin_set_at"),
            bloqueadoHasta = textoOpcional(json, "bodycam_pin_locked_until"),
        )

        /** «09 Dec 2026, 14:05» en la hora del telefono; el texto tal cual si no se puede leer. */
        fun fechaLegible(iso: String, zona: ZoneId = ZoneId.systemDefault(), idioma: Locale = Locale.getDefault()): String =
            runCatching {
                OffsetDateTime.parse(iso).atZoneSameInstant(zona)
                    .format(DateTimeFormatter.ofPattern("dd MMM yyyy, HH:mm", idioma))
            }.getOrDefault(iso)

        private fun textoOpcional(json: JSONObject, campo: String): String? =
            if (json.isNull(campo)) null else json.optString(campo).takeIf { it.isNotBlank() }
    }
}
