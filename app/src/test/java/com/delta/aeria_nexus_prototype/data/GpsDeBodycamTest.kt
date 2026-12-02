package com.delta.aeria_nexus_prototype.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GpsDeBodycamTest {

    private val conexion = ConexionBodycam("W1")

    private fun estado(gps: String?, unidad: String = "BWC-7D6F"): JSONObject {
        val json = JSONObject().put("unit_id", unidad)
        gps?.let { json.put("gps", JSONObject(it)) }
        return json
    }

    @Test
    fun `un fix valido suma el tiempo desde que llego`() {
        val fix = GpsDeBodycam.leer(estado("""{"lat":14.6,"lon":121.0,"acc_m":8.0,"age_s":3}"""), conexion, 1_000L)
        val posicion = GpsDeBodycam.paraElLatido(fix, "BWC-7D6F", conexion, 13_999L)
        assertEquals(PosicionDeBodycam(14.6, 121.0, 8.0, 15L), posicion)
    }

    @Test
    fun `sin gps, sin unidad, 0_0, fuera de rango o edad negativa no hay fix`() {
        assertNull(GpsDeBodycam.leer(estado(null), conexion, 0L))
        assertNull(GpsDeBodycam.leer(estado("""{"lat":1.0,"lon":1.0,"age_s":1}""", unidad = ""), conexion, 0L))
        assertNull(GpsDeBodycam.leer(estado("""{"lat":0.0,"lon":0.0,"age_s":1}"""), conexion, 0L))
        assertNull(GpsDeBodycam.leer(estado("""{"lat":91.0,"lon":1.0,"age_s":1}"""), conexion, 0L))
        assertNull(GpsDeBodycam.leer(estado("""{"lat":1.0,"lon":1.0,"age_s":-1}"""), conexion, 0L))
    }

    @Test
    fun `acc_m invalido se omite sin perder la posicion`() {
        val fix = GpsDeBodycam.leer(estado("""{"lat":1.0,"lon":2.0,"acc_m":-3,"age_s":0}"""), conexion, 0L)
        assertNull(GpsDeBodycam.paraElLatido(fix, "BWC-7D6F", conexion, 0L)!!.precisionM)
    }

    @Test
    fun `otra unidad, otra conexion o mas de 10 minutos no se envian`() {
        val fix = GpsDeBodycam.leer(estado("""{"lat":1.0,"lon":2.0,"age_s":590}"""), conexion, 0L)
        assertNull(GpsDeBodycam.paraElLatido(fix, "BWC-0000", conexion, 0L))
        assertNull(GpsDeBodycam.paraElLatido(fix, "BWC-7D6F", ConexionBodycam("W1"), 0L))
        assertNull(GpsDeBodycam.paraElLatido(fix, "BWC-7D6F", conexion, 11_000L))
    }

    @Test
    fun `el latido lleva bodycam_position`() {
        val datos = DatosDelLatido(
            atMillis = 0L, posicion = null, bateriaPct = null, cargando = null, enPrimerPlano = true,
            bwcId = "BWC-7D6F", bodycam = "connected", bodycamPosicion = PosicionDeBodycam(1.0, 2.0, null, 15L),
        )
        val cuerpo = LatidoDePresencia.cuerpoDelLatido(datos).getJSONObject("bodycam_position")
        assertEquals(1.0, cuerpo.getDouble("latitude"), 0.0)
        assertEquals(15L, cuerpo.getLong("age_s"))
        assertEquals(false, cuerpo.has("accuracy_m"))
    }
}
