package com.delta.aeria_nexus_prototype.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SosPosYPerfilTest {

    private val conexion = ConexionBodycam("W1")

    @Test
    fun `SOS_POS se lee como el gps del STATUS`() {
        val fix = GpsDeBodycam.leerSosPos(
            """SOS_POS:{"lat":14.651234,"lon":121.049876,"acc_m":8.0,"age_s":12}""",
            "BWC-7D6F", conexion, 0L,
        )
        assertEquals(
            PosicionDeBodycam(14.651234, 121.049876, 8.0, 12L),
            GpsDeBodycam.paraElLatido(fix, "BWC-7D6F", conexion, 0L),
        )
    }

    @Test
    fun `SOS_POS sin unidad, roto, 0_0 o viejo no da fix`() {
        assertNull(GpsDeBodycam.leerSosPos("""SOS_POS:{"lat":1.0,"lon":1.0,"age_s":1}""", null, conexion, 0L))
        assertNull(GpsDeBodycam.leerSosPos("SOS_POS:{roto", "BWC-7D6F", conexion, 0L))
        assertNull(GpsDeBodycam.leerSosPos("""SOS_POS:{"lat":0.0,"lon":0.0,"age_s":1}""", "BWC-7D6F", conexion, 0L))
        assertNull(GpsDeBodycam.leerSosPos("""SOS_POS:{"lat":1.0,"lon":1.0,"age_s":601}""", "BWC-7D6F", conexion, 0L))
    }

    @Test
    fun `perfil de grabacion de la respuesta del latido`() {
        assertEquals(
            "BWC-7D6F" to "720p",
            LatidoDePresencia.perfilDeGrabacion(
                """{"next_in_s":30,"bodycam_settings":{"bwc_id":"BWC-7D6F","recording_profile":"720p"}}""",
            ),
        )
    }

    @Test
    fun `sin bloque, sin unidad o con un perfil desconocido no se manda nada`() {
        assertNull(LatidoDePresencia.perfilDeGrabacion("""{"next_in_s":30}"""))
        assertNull(LatidoDePresencia.perfilDeGrabacion("""{"bodycam_settings":{"recording_profile":"720p"}}"""))
        assertNull(LatidoDePresencia.perfilDeGrabacion("""{"bodycam_settings":{"bwc_id":"BWC-7D6F","recording_profile":"4k"}}"""))
        assertNull(LatidoDePresencia.perfilDeGrabacion("no es json"))
    }
}
