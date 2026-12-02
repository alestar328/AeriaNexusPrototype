package com.delta.aeria_nexus_prototype.data

import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class LatidoDePresenciaTest {

    private fun ms(iso: String) = Instant.parse(iso).toEpochMilli()

    private val completo = DatosDelLatido(
        atMillis = ms("2026-11-11T09:30:00Z"),
        posicion = PosicionDelLatido(14.65431, 121.03312, 12.5f, ms("2026-11-11T09:29:58Z")),
        bateriaPct = 76,
        cargando = false,
        enPrimerPlano = false,
        bwcId = "BWC-896E",
        bodycam = "recording",
    )

    @Test
    fun `el cuerpo completo es el del ejemplo del contrato`() {
        val cuerpo = LatidoDePresencia.cuerpoDelLatido(completo)
        assertEquals("2026-11-11T09:30:00Z", cuerpo.getString("at"))
        assertEquals(14.65431, cuerpo.getDouble("latitude"), 0.0)
        assertEquals(121.03312, cuerpo.getDouble("longitude"), 0.0)
        assertEquals(12.5, cuerpo.getDouble("accuracy_m"), 0.0)
        assertEquals("2026-11-11T09:29:58Z", cuerpo.getString("position_at"))
        assertEquals(76, cuerpo.getInt("battery_pct"))
        assertFalse(cuerpo.getBoolean("charging"))
        assertEquals("background", cuerpo.getString("app_state"))
        assertEquals("BWC-896E", cuerpo.getString("bwc_id"))
        assertEquals("recording", cuerpo.getString("bodycam"))
    }

    @Test
    fun `sin fix ni bodycam se omiten, nunca 0_0`() {
        val cuerpo = LatidoDePresencia.cuerpoDelLatido(
            completo.copy(posicion = null, bwcId = null, bodycam = null, enPrimerPlano = true),
        )
        listOf("latitude", "longitude", "accuracy_m", "position_at", "bwc_id", "bodycam")
            .forEach { assertFalse(it, cuerpo.has(it)) }
        assertEquals("foreground", cuerpo.getString("app_state"))
    }

    @Test
    fun `next_in_s se acota a 10-300 y se ignora si no se entiende`() {
        assertEquals(30L, LatidoDePresencia.intervaloDeRespuesta("""{"next_in_s": 30}"""))
        assertEquals(10L, LatidoDePresencia.intervaloDeRespuesta("""{"next_in_s": 2}"""))
        assertEquals(300L, LatidoDePresencia.intervaloDeRespuesta("""{"next_in_s": 3600}"""))
        assertNull(LatidoDePresencia.intervaloDeRespuesta("""{}"""))
        assertNull(LatidoDePresencia.intervaloDeRespuesta("no es json"))
    }
}
