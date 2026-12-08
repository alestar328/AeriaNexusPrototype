package com.delta.aeria_nexus_prototype.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReleGafasTest {

    @Test
    fun sinPostGrabacionLasGafasParanALaVezQueLaW1() {
        assertFalse(laBodycamCaptura(grabando = false, transmitiendo = false, postGrabacionS = null))
        assertFalse(laBodycamCaptura(grabando = false, transmitiendo = false, postGrabacionS = 0))
    }

    @Test
    fun grabandoEmitiendoOEnPostGrabacionLasGafasSiguen() {
        assertTrue(laBodycamCaptura(grabando = true, transmitiendo = false, postGrabacionS = null))
        assertTrue(laBodycamCaptura(grabando = false, transmitiendo = true, postGrabacionS = null))
        assertTrue(laBodycamCaptura(grabando = false, transmitiendo = false, postGrabacionS = 12))
    }
}
