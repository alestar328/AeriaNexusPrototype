package com.delta.aeria_nexus_prototype.data.actualizacion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ActualizacionDeLaAppTest {

    private val sha = "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855"
    private val firma = "AA:BB:CC"
    private val instalada = DatosDelPaquete("com.delta.aeria_nexus_prototype", 131, firma)
    private val anuncio = AnuncioDeActualizacion("r1", "1.32", 132, sha, 10, "https://x/apk", "", false)
    private val buena = DatosDelPaquete("com.delta.aeria_nexus_prototype", 132, firma)

    private val respuesta = """
        {"next_in_s":30,"app_update":{"app":"phone","release_id":"8c1e","version_name":"1.32","version_code":132,
         "sha256":"${sha.uppercase()}","size_bytes":48211234,"url":"https://n/apk?sig=1",
         "url_expires_at":"2026-12-07T16:00:00Z","notes":"Fixes","required":true}}
    """.trimIndent()

    @Test
    fun leeElAnuncioDelLatido() {
        val leido = ActualizacionDeLaApp.leerAnuncio(respuesta)!!
        assertEquals("8c1e", leido.releaseId)
        assertEquals(132L, leido.versionCode)
        assertEquals(sha, leido.sha256)
        assertTrue(leido.obligatoria)
    }

    @Test
    fun sinAnuncioOIncompletoNoHayNada() {
        assertNull(ActualizacionDeLaApp.leerAnuncio("""{"next_in_s":30}"""))
        assertNull(ActualizacionDeLaApp.leerAnuncio("""{"app_update":{"release_id":"x","version_code":2,"url":"u","sha256":"corto"}}"""))
        assertNull(ActualizacionDeLaApp.leerAnuncio(respuesta.replace("\"phone\"", "\"bodycam\"")))
        assertNull(ActualizacionDeLaApp.leerAnuncio("no es json"))
    }

    @Test
    fun unApkBuenoPasaLasComprobaciones() {
        assertNull(ActualizacionDeLaApp.comprobar(sha.uppercase(), anuncio, buena, instalada))
    }

    @Test
    fun cadaComprobacionTieneSuMotivo() {
        assertEquals(FalloDeComprobacion.SHA256, ActualizacionDeLaApp.comprobar("0".repeat(64), anuncio, buena, instalada))
        assertEquals(FalloDeComprobacion.ILEGIBLE, ActualizacionDeLaApp.comprobar(sha, anuncio, null, instalada))
        assertEquals(FalloDeComprobacion.PAQUETE, ActualizacionDeLaApp.comprobar(sha, anuncio, buena.copy(paquete = "otra.app"), instalada))
        assertEquals(FalloDeComprobacion.VERSION, ActualizacionDeLaApp.comprobar(sha, anuncio, buena.copy(versionCode = 133), instalada))
        assertEquals(
            FalloDeComprobacion.NO_ES_MAS_NUEVA,
            ActualizacionDeLaApp.comprobar(sha, anuncio.copy(versionCode = 131), buena.copy(versionCode = 131), instalada),
        )
        assertEquals(FalloDeComprobacion.FIRMANTE, ActualizacionDeLaApp.comprobar(sha, anuncio, buena.copy(huellaDelFirmante = "DD"), instalada))
        assertEquals(FalloDeComprobacion.FIRMANTE_DESCONOCIDO, ActualizacionDeLaApp.comprobar(sha, anuncio, buena.copy(huellaDelFirmante = ""), instalada))
    }

    @Test
    fun noSeOfreceConAlgoEnMarcha() {
        assertTrue(ActualizacionDeLaApp.puedeOfrecerse(capturando = false, sos = false, ptt = false, directo = false))
        assertFalse(ActualizacionDeLaApp.puedeOfrecerse(capturando = true, sos = false, ptt = false, directo = false))
        assertFalse(ActualizacionDeLaApp.puedeOfrecerse(capturando = false, sos = true, ptt = false, directo = false))
        assertFalse(ActualizacionDeLaApp.puedeOfrecerse(capturando = false, sos = false, ptt = true, directo = false))
        assertFalse(ActualizacionDeLaApp.puedeOfrecerse(capturando = false, sos = false, ptt = false, directo = true))
    }

    @Test
    fun elResultadoVaConLosNombresDelContrato() {
        val json = ActualizacionDeLaApp.resultadoEnJson(ResultadoDeActualizacion("r1", ResultadoDeActualizacion.FALLIDA, "sha256"))
        assertEquals("r1", json.getString("release_id"))
        assertEquals("failed", json.getString("status"))
        assertEquals("sha256", json.getString("detail"))
    }
}
