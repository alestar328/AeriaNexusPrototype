package com.delta.aeria_nexus_prototype.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class SaludDeBodycamTest {

    private val conexion = ConexionBodycam("W1")

    private val salud = """{"charging":false,"storage_free_mb":41230,"pending_uploads":2,
        "upload":{"state":"retrying","incident_id":"INC_000032","progress":45,"reason":"network"}}"""

    private fun estado(bateria: Any? = 64, unidad: String = "BWC-7D6F"): JSONObject {
        val json = JSONObject().put("unit_id", unidad).put("health", JSONObject(salud))
        bateria?.let { json.put("battery", it) }
        return json
    }

    @Test
    fun `el latido lleva el health tal cual, la bateria de ese STATUS y la edad`() {
        val informe = SaludDeBodycam.leer(estado(), conexion, 1_000L)
        val bloque = SaludDeBodycam.paraElLatido(informe, "BWC-7D6F", conexion, 13_999L)!!
        assertEquals(64, bloque.getInt("battery_pct"))
        assertEquals(12L, bloque.getLong("age_s"))
        assertEquals(2, bloque.getInt("pending_uploads"))
        assertEquals("retrying", bloque.getJSONObject("upload").getString("state"))
    }

    @Test
    fun `sin battery o fuera de rango se omite battery_pct`() {
        val sinBateria = SaludDeBodycam.leer(estado(bateria = null), conexion, 0L)
        val fueraDeRango = SaludDeBodycam.leer(estado(bateria = 140), conexion, 0L)
        assertFalse(SaludDeBodycam.paraElLatido(sinBateria, "BWC-7D6F", conexion, 0L)!!.has("battery_pct"))
        assertFalse(SaludDeBodycam.paraElLatido(fueraDeRango, "BWC-7D6F", conexion, 0L)!!.has("battery_pct"))
    }

    @Test
    fun `sin health o sin unidad no hay informe`() {
        assertNull(SaludDeBodycam.leer(JSONObject().put("unit_id", "BWC-7D6F"), conexion, 0L))
        assertNull(SaludDeBodycam.leer(estado(unidad = ""), conexion, 0L))
    }

    @Test
    fun `otra unidad, otra conexion o mas de 10 minutos no se envian`() {
        val informe = SaludDeBodycam.leer(estado(), conexion, 0L)
        assertNull(SaludDeBodycam.paraElLatido(informe, "BWC-0000", conexion, 0L))
        assertNull(SaludDeBodycam.paraElLatido(informe, "BWC-7D6F", ConexionBodycam("W1"), 0L))
        assertNull(SaludDeBodycam.paraElLatido(informe, "BWC-7D6F", conexion, 601_000L))
    }

    @Test
    fun `el cuerpo del latido incluye bodycam_health`() {
        val datos = DatosDelLatido(
            atMillis = 0L, posicion = null, bateriaPct = null, cargando = null, enPrimerPlano = true,
            bwcId = "BWC-7D6F", bodycam = "connected", bodycamSalud = JSONObject().put("age_s", 3),
        )
        assertEquals(3, LatidoDePresencia.cuerpoDelLatido(datos).getJSONObject("bodycam_health").getInt("age_s"))
    }
}
