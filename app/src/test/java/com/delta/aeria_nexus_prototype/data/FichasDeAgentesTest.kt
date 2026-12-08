package com.delta.aeria_nexus_prototype.data

import com.delta.aeria_nexus_prototype.feature.map.lineaDeLaFicha
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FichasDeAgentesTest {

    private val respuesta = """
        {"count":3,"results":[
          {"principal":"u1","name":"Juan Dela Cruz","rank":"PCpl","badge":"12345","unit":"Station 1","agora_uid":123456,"bwc_id":"BWC-7D6F","bwc_uid":42111},
          {"principal":"u2","name":"Ana Reyes","rank":"","badge":"","unit":"","agora_uid":null,"bwc_id":null,"bwc_uid":null},
          {"principal":"u3","name":"","rank":"X","badge":"1","unit":"","agora_uid":5,"bwc_id":null,"bwc_uid":null}
        ]}
    """.trimIndent()

    @Test
    fun leeLosAgentesYDescartaLosSinNombre() {
        val fichas = FichasDeAgentes.leer(respuesta)
        assertEquals(2, fichas.size)
        assertEquals(FichaDeAgente("Juan Dela Cruz", "PCpl", "12345", "Station 1", 123456, 42111), fichas[0])
        assertNull(fichas[1].agoraUid)
        assertNull(fichas[1].bwcUid)
    }

    @Test
    fun elTelefonoYSuBodycamLlevanALaMismaFicha() {
        val porUid = FichasDeAgentes.porUid(FichasDeAgentes.leer(respuesta))
        assertEquals("Juan Dela Cruz", porUid[123456]?.nombre)
        assertEquals("Juan Dela Cruz", porUid[42111]?.nombre)
        assertEquals(2, porUid.size)
    }

    @Test
    fun unaRespuestaRotaNoDaFichas() {
        assertTrue(FichasDeAgentes.leer("no es json").isEmpty())
        assertTrue(FichasDeAgentes.leer("""{"count":0}""").isEmpty())
    }

    @Test
    fun laLineaDelSosJuntaRangoNombreYPlaca() {
        assertEquals("PCpl Juan Dela Cruz · 12345", lineaDeLaFicha(FichaDeAgente("Juan Dela Cruz", "PCpl", "12345", "", 1, null)))
        assertEquals("Ana Reyes", lineaDeLaFicha(FichaDeAgente("Ana Reyes", "", "", "", 1, null)))
    }
}
