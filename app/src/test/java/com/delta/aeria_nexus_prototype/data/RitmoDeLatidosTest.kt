package com.delta.aeria_nexus_prototype.data

import com.delta.aeria_nexus_prototype.data.identity.SesionEmitida
import com.delta.aeria_nexus_prototype.data.upload.SubidaFalsa
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RitmoDeLatidosTest {

    @get:Rule
    val temporal = TemporaryFolder()

    private val token = CompletableDeferred<Unit>()
    private val posicion = MutableStateFlow(false)

    /** Un elemento por latido: si llevaba posicion. */
    private val latidos = MutableStateFlow(emptyList<Boolean>())
    private var enMarcha = 0
    private var maximoALaVez = 0

    private fun CoroutineScope.arrancar(
        intervaloInicial: Long = LARGO,
        alLatir: suspend () -> Long? = { null },
    ) = launch {
        llevarRitmoDeLatidos(
            intervaloInicialMillis = intervaloInicial,
            esperarToken = { token.await() },
            hayPosicion = { posicion.value },
            esperarPosicion = { posicion.first { it } },
            latir = {
                enMarcha++
                maximoALaVez = maxOf(maximoALaVez, enMarcha)
                // Un bucle sin pausas colgaria el test en vez de hacerlo fallar.
                check(latidos.value.size < 10) { "latidos en bucle" }
                latidos.value += posicion.value
                alLatir().also { enMarcha-- }
            },
        )
    }

    private suspend fun esperarLatidos(cuantos: Int) =
        withTimeout(5_000) { latidos.first { it.size >= cuantos } }

    @Test
    fun `late con el token, otra vez con la primera posicion y luego espera el intervalo`() = runBlocking {
        val ritmo = arrancar()
        delay(QUIETO)
        assertEquals(emptyList<Boolean>(), latidos.value)

        token.complete(Unit)
        esperarLatidos(1)
        delay(QUIETO)
        assertEquals(listOf(false), latidos.value)

        posicion.value = true
        esperarLatidos(2)
        // Perder y recuperar la posicion no da derecho a otro latido.
        posicion.value = false
        delay(QUIETO)
        posicion.value = true
        delay(QUIETO)
        assertEquals(listOf(false, true), latidos.value)
        ritmo.cancelAndJoin()
    }

    @Test
    fun `si la posicion llega antes que el token sale un solo latido`() = runBlocking {
        val ritmo = arrancar()
        posicion.value = true
        delay(QUIETO)
        assertEquals(emptyList<Boolean>(), latidos.value)

        token.complete(Unit)
        esperarLatidos(1)
        delay(QUIETO)
        assertEquals(listOf(true), latidos.value)
        ritmo.cancelAndJoin()
    }

    @Test
    fun `si la posicion llega con un latido en marcha el otro espera a que acabe`() = runBlocking {
        val respuesta = CompletableDeferred<Unit>()
        val ritmo = arrancar { respuesta.await(); null }
        token.complete(Unit)
        esperarLatidos(1)

        posicion.value = true
        delay(QUIETO)
        assertEquals(listOf(false), latidos.value)

        respuesta.complete(Unit)
        esperarLatidos(2)
        delay(QUIETO)
        assertEquals(listOf(false, true), latidos.value)
        assertEquals(1, maximoALaVez)
        ritmo.cancelAndJoin()
    }

    @Test
    fun `un latido fallido no se reintenta, ni el primero ni el de la posicion`() = runBlocking {
        // latir devuelve null cuando el envio falla.
        val ritmo = arrancar { null }
        token.complete(Unit)
        esperarLatidos(1)
        delay(QUIETO)
        assertEquals(1, latidos.value.size)

        posicion.value = true
        esperarLatidos(2)
        delay(QUIETO)
        assertEquals(2, latidos.value.size)
        ritmo.cancelAndJoin()
    }

    @Test
    fun `despues sigue con el intervalo que da el servidor`() = runBlocking {
        posicion.value = true
        token.complete(Unit)
        val ritmo = arrancar { if (latidos.value.size < 4) 20L else LARGO }

        esperarLatidos(4)
        delay(QUIETO)
        assertEquals(4, latidos.value.size)
        ritmo.cancelAndJoin()
    }

    @Test
    fun `sin posicion se sigue el intervalo y al llegar sale un solo latido mas`() = runBlocking {
        token.complete(Unit)
        val ritmo = arrancar { if (latidos.value.size < 3) 20L else LARGO }
        esperarLatidos(3)
        delay(QUIETO)
        assertEquals(listOf(false, false, false), latidos.value)

        posicion.value = true
        esperarLatidos(4)
        delay(QUIETO)
        assertEquals(listOf(false, false, false, true), latidos.value)
        ritmo.cancelAndJoin()
    }

    @Test
    fun `sin sesion o con la restringida al SOS se sigue esperando el token`() = runBlocking {
        val falsa = SubidaFalsa(temporal.root)
        val enUnaHora = System.currentTimeMillis() + 3_600_000
        falsa.sesion.olvidar()
        val espera = async { falsa.config.esperarToken() }
        delay(QUIETO)
        assertFalse(espera.isCompleted)

        falsa.sesion.guardar(SesionEmitida(token = "sos", caducaEnMillis = enUnaHora, soloSos = true))
        delay(QUIETO)
        assertFalse(espera.isCompleted)

        falsa.sesion.guardar(SesionEmitida(token = "turno", caducaEnMillis = enUnaHora))
        withTimeout(5_000) { espera.await() }
    }

    private companion object {
        /** Un intervalo que no se cumple durante el test: lo que salga no es por el ciclo. */
        const val LARGO = 60_000L
        const val QUIETO = 80L
    }
}
