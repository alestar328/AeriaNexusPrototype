package com.delta.aeria_nexus_prototype.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LoginDeBodycamTest {

    private val ahora = 1_000_000L

    @Test
    fun leeLasRespuestasDeLaW1() {
        assertEquals(RespuestaDeLogin.Mostrado(60), LoginDeBodycam.leer("LOGIN_SHOWN:60"))
        assertEquals(RespuestaDeLogin.NoHaceFalta(3600), LoginDeBodycam.leer("LOGIN_NOT_NEEDED:3600"))
        assertEquals(RespuestaDeLogin.Ok(43200), LoginDeBodycam.leer("LOGIN_OK:43200"))
        assertEquals(RespuestaDeLogin.Fallo("bad_code"), LoginDeBodycam.leer("LOGIN_FAIL:bad_code"))
        assertEquals(RespuestaDeLogin.Caducado, LoginDeBodycam.leer("LOGIN_EXPIRED"))
        assertEquals(RespuestaDeLogin.LogoutOk, LoginDeBodycam.leer("LOGOUT_OK"))
        assertNull(LoginDeBodycam.leer("STATUS:{}"))
    }

    @Test
    fun elCodigoSonSeisDigitos() {
        assertTrue(LoginDeBodycam.codigoValido("012345"))
        assertFalse(LoginDeBodycam.codigoValido("12345"))
        assertFalse(LoginDeBodycam.codigoValido("12345a"))
        assertFalse(LoginDeBodycam.codigoValido("1234567"))
    }

    @Test
    fun codigoEnPantallaSinPinPideElPinYConPinNo() {
        val conPin = LoginDeBodycam.tras(EstadoDelLogin.Pidiendo, RespuestaDeLogin.Mostrado(60), conPin = true, ahora)
        assertEquals(EstadoDelLogin.CodigoEnPantalla(ahora + 60_000, necesitaPin = false), conPin)
        val sinPin = LoginDeBodycam.tras(EstadoDelLogin.Pidiendo, RespuestaDeLogin.Mostrado(60), conPin = false, ahora)
        assertTrue((sinPin as EstadoDelLogin.CodigoEnPantalla).necesitaPin)
    }

    @Test
    fun codigoIncorrectoDejaVolverATeclearYDemasiadosIntentosNo() {
        val enPantalla = EstadoDelLogin.CodigoEnPantalla(ahora + 60_000, necesitaPin = false)
        val malo = LoginDeBodycam.tras(EstadoDelLogin.Comprobando, RespuestaDeLogin.Fallo("bad_code"), true, ahora)
        assertTrue((malo as EstadoDelLogin.CodigoEnPantalla).codigoIncorrecto)
        assertEquals(
            enPantalla.copy(codigoIncorrecto = true),
            LoginDeBodycam.tras(enPantalla, RespuestaDeLogin.Fallo("bad_code"), true, ahora),
        )
        assertEquals(
            EstadoDelLogin.SinLogin("too_many"),
            LoginDeBodycam.tras(EstadoDelLogin.Comprobando, RespuestaDeLogin.Fallo("too_many"), true, ahora),
        )
    }

    @Test
    fun okYNoHaceFaltaAbrenLaSesionConLoQueQueda() {
        assertEquals(
            EstadoDelLogin.Abierto(ahora + 43_200_000),
            LoginDeBodycam.tras(EstadoDelLogin.Comprobando, RespuestaDeLogin.Ok(43_200), true, ahora),
        )
        assertEquals(
            EstadoDelLogin.Abierto(ahora + 100_000),
            LoginDeBodycam.tras(EstadoDelLogin.Pidiendo, RespuestaDeLogin.NoHaceFalta(100), false, ahora),
        )
    }

    @Test
    fun elStatusAlargaOCierraLaSesionPeroNoLaAbre() {
        val abierta = EstadoDelLogin.Abierto(ahora + 5_000)
        assertEquals(EstadoDelLogin.Abierto(ahora + 9_000), LoginDeBodycam.segunStatus(abierta, "ok", 9, ahora))
        assertEquals(EstadoDelLogin.SinLogin("session_expired"), LoginDeBodycam.segunStatus(abierta, "none", 0, ahora))
        // Un "ok" sin que el telefono haya hecho login puede ser la sesion de otro telefono.
        assertEquals(EstadoDelLogin.Pidiendo, LoginDeBodycam.segunStatus(EstadoDelLogin.Pidiendo, "ok", 9, ahora))
        assertEquals(EstadoDelLogin.Pidiendo, LoginDeBodycam.segunStatus(EstadoDelLogin.Pidiendo, "pending", 0, ahora))
    }

    @Test
    fun conExigenciaSoloSeAtaConLaSesionAbierta() {
        val codigo = EstadoDelLogin.CodigoEnPantalla(ahora, necesitaPin = false)
        assertTrue(LoginDeBodycam.puedeAtar(EstadoDelLogin.Abierto(ahora), exigido = true))
        assertFalse(LoginDeBodycam.puedeAtar(EstadoDelLogin.SinLogin("skipped"), exigido = true))
        assertFalse(LoginDeBodycam.puedeAtar(codigo, exigido = true))
        assertFalse(LoginDeBodycam.puedeAtar(EstadoDelLogin.Ninguno, exigido = true))
    }

    @Test
    fun sinExigenciaSeAtaAunqueNoHayaLoginPeroSeEsperaAlCodigo() {
        assertTrue(LoginDeBodycam.puedeAtar(EstadoDelLogin.SinLogin("not_supported"), exigido = false))
        assertTrue(LoginDeBodycam.puedeAtar(EstadoDelLogin.Ninguno, exigido = false))
        assertFalse(LoginDeBodycam.puedeAtar(EstadoDelLogin.Pidiendo, exigido = false))
        assertFalse(LoginDeBodycam.puedeAtar(EstadoDelLogin.Comprobando, exigido = false))
    }

    @Test
    fun laExigenciaEmpiezaApagada() {
        assertFalse(LoginDeBodycam.EXIGIDO)
    }

    @Test
    fun uidDeLaBodycamDesdeSuBwc() {
        assertEquals(42111, AgoraRepository.uidDeBwc("BWC-7D6F"))
        assertEquals("BWC-7D6F", AgoraRepository.bwcDelUid(42111))
        assertNull(AgoraRepository.uidDeBwc("7D6F"))
        assertNull(AgoraRepository.uidDeBwc("BWC-ZZZZ"))
        // Por encima del rango de bodycams (FFFF -> 75535 cabe; 89_999 es el techo).
        assertEquals(75_535, AgoraRepository.uidDeBwc("BWC-FFFF"))
    }
}
