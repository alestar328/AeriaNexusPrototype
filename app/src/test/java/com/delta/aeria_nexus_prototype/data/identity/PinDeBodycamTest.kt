package com.delta.aeria_nexus_prototype.data.identity

import java.time.ZoneId
import java.util.Locale
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PinDeBodycamTest {

    @Test
    fun leeLaRespuestaDelPut() {
        val pin = PinDeBodycam.desdeJson(
            JSONObject("""{"bodycam_pin_set":true,"bodycam_pin_set_at":"2026-12-09T13:05:00Z","bodycam_pin_locked_until":null}"""),
        )
        assertTrue(pin.fijado)
        assertEquals("2026-12-09T13:05:00Z", pin.fijadoEn)
        assertNull(pin.bloqueadoHasta)
    }

    @Test
    fun laFechaSaleEnLaHoraDelTelefono() {
        assertEquals("09 Dec 2026, 14:05", PinDeBodycam.fechaLegible("2026-12-09T13:05:00Z", ZoneId.of("Europe/Madrid"), Locale.ENGLISH))
        assertEquals("09 Dec 2026, 21:05", PinDeBodycam.fechaLegible("2026-12-09T13:05:00+00:00", ZoneId.of("Asia/Manila"), Locale.ENGLISH))
    }

    @Test
    fun unaFechaIlegibleSeEnsenaTalCual() {
        assertEquals("ayer", PinDeBodycam.fechaLegible("ayer"))
    }
}
