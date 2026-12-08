package com.delta.aeria_nexus_prototype.data

import org.junit.Assert.assertEquals
import org.junit.Test

class RotacionDelVisorTest {

    /** Pedido por el usuario el 9-dic: el visor remoto, 90 grados a la derecha (horario). */
    @Test
    fun elVisorDeFotoGiraNoventaGradosALaDerecha() {
        assertEquals(90f, BodycamRepository.PREVIEW_ROTATION_DEGREES)
    }
}
