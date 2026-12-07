package com.delta.aeria_nexus_prototype.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PosicionesDelSosTest {

    @Test
    fun `con fix de la W1 va el suyo, con su precision`() {
        val w1 = PosicionDeBodycam(14.65, 121.04, 8.0, 12L)
        assertEquals(PosicionDelSos(14.65, 121.04, 8.0, "bodycam"), PosicionesDelSos.deBodycam(w1, 41.5, 2.1))
    }

    @Test
    fun `sin fix de la W1 va el del telefono`() {
        assertEquals(PosicionDelSos(41.5, 2.1, null, "phone"), PosicionesDelSos.deBodycam(null, 41.5, 2.1))
    }

    @Test
    fun `sin ninguna no se inventa`() {
        assertNull(PosicionesDelSos.deBodycam(null, null, null))
        assertNull(PosicionesDelSos.deBodycam(null, 41.5, null))
    }
}
