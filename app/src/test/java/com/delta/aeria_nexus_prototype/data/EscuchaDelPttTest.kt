package com.delta.aeria_nexus_prototype.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EscuchaDelPttTest {

    private val propia = 42111
    private val ajena = 45182
    private val telefono = 123456

    private fun suena(uid: Int, bodycam: Boolean, conectada: Boolean, viendo: Boolean = false) =
        EscuchaDelPtt.debeSonar(uid, bodycam, propia, conectada, viendo)

    @Test
    fun `la camara propia nunca suena, ni conectada ni suelta ni viendo su directo`() {
        assertFalse(suena(propia, bodycam = true, conectada = true))
        assertFalse(suena(propia, bodycam = true, conectada = false))
        assertFalse(suena(propia, bodycam = true, conectada = false, viendo = true))
    }

    @Test
    fun `sin bodycam conectada el telefono suena a los demas`() {
        assertTrue(suena(ajena, bodycam = true, conectada = false))
        assertTrue(suena(telefono, bodycam = false, conectada = false))
    }

    @Test
    fun `con la bodycam conectada el telefono calla y suena ella`() {
        assertFalse(suena(ajena, bodycam = true, conectada = true))
        assertFalse(suena(telefono, bodycam = false, conectada = true))
    }

    @Test
    fun `un directo abierto a proposito se oye aunque haya bodycam`() {
        assertTrue(suena(ajena, bodycam = true, conectada = true, viendo = true))
        assertTrue(suena(telefono, bodycam = false, conectada = true, viendo = true))
    }

    @Test
    fun `sin camara conocida no se calla a ninguna`() {
        assertTrue(EscuchaDelPtt.debeSonar(propia, true, null, bodycamConectada = false, viendoDirecto = false))
    }
}
