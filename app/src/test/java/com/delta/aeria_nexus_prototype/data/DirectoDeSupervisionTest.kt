package com.delta.aeria_nexus_prototype.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DirectoDeSupervisionTest {

    // El ejemplo de live-view.md §2.
    private val respuesta = """
        {"next_in_s": 10, "live_view": {"request_id": "lv7Hq2", "target": "bodycam", "audio": true,
         "channel": "live_lv7Hq2", "uid": 42111, "token": "007eJxABC+/=", "until": "2026-11-20T10:01:30Z",
         "expires_in_s": 85}}
    """.trimIndent()

    @Test
    fun `lee la orden del ejemplo del contrato`() {
        val orden = DirectoDeSupervision.ordenDeRespuesta(respuesta)!!
        assertEquals("lv7Hq2", orden.requestId)
        assertEquals("bodycam", orden.target)
        assertTrue(orden.audio)
        assertEquals("live_lv7Hq2", orden.canal)
        assertEquals(42111, orden.uid)
        assertEquals("007eJxABC+/=", orden.token)
        assertEquals(85L, orden.caducaEnS)
    }

    @Test
    fun `sin live_view no hay orden`() {
        assertNull(DirectoDeSupervision.ordenDeRespuesta("""{"next_in_s": 30}"""))
        assertNull(DirectoDeSupervision.ordenDeRespuesta("no es json"))
    }

    @Test
    fun `token null es entrar sin token y la linea lo deja vacio`() {
        val orden = DirectoDeSupervision.ordenDeRespuesta(respuesta.replace("\"007eJxABC+/=\"", "null"))!!
        assertNull(orden.token)
        assertEquals("LIVE_START:lv7Hq2:85:1:live_lv7Hq2:", DirectoDeSupervision.lineaDeInicio(orden))
    }

    @Test
    fun `la linea de inicio es la del contrato`() {
        val orden = DirectoDeSupervision.ordenDeRespuesta(respuesta)!!
        assertEquals("LIVE_START:lv7Hq2:85:1:live_lv7Hq2:007eJxABC+/=", DirectoDeSupervision.lineaDeInicio(orden))
        assertTrue(DirectoDeSupervision.lineaSegura(orden))
    }

    @Test
    fun `un dos puntos en cualquier campo hace la linea insegura`() {
        val orden = DirectoDeSupervision.ordenDeRespuesta(respuesta)!!
        assertFalse(DirectoDeSupervision.lineaSegura(orden.copy(requestId = "lv:7")))
        assertFalse(DirectoDeSupervision.lineaSegura(orden.copy(canal = "live:x")))
        assertFalse(DirectoDeSupervision.lineaSegura(orden.copy(token = "abc:def")))
    }
}
