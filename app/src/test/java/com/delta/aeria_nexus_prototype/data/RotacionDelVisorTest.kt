package com.delta.aeria_nexus_prototype.data

import org.junit.Assert.assertEquals
import org.junit.Test

class RotacionDelVisorTest {

    /** Pedido por el usuario el 9-dic: el visor remoto, 90 grados a la derecha (horario). */
    @Test
    fun elVisorDeFotoGiraNoventaGradosALaDerecha() {
        assertEquals(90f, BodycamRepository.PREVIEW_ROTATION_DEGREES)
    }

    /** 9-dic: el monitor de grabacion se veia en horizontal; -90 + 90 a la derecha = 0. */
    @Test
    fun elMonitorDeGrabacionNoSeGira() {
        assertEquals(0f, BodycamRepository.MONITOR_ROTATION_DEGREES)
    }
}
