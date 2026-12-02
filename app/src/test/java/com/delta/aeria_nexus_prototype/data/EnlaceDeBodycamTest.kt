package com.delta.aeria_nexus_prototype.data

import java.io.ByteArrayOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EnlaceDeBodycamTest {

    private var emparejando = false
    private val salida = SalidaDeBodycam(estaEmparejando = { emparejando })
    private val subidas = SubidasDeLaConexion()

    private val camaraA = ConexionBodycam("W1 A")
    private val camaraB = ConexionBodycam("W1 B")
    private val bytesA = ByteArrayOutputStream()
    private val bytesB = ByteArrayOutputStream()

    /** La orden de devolver a la cola, hecha con la lista de [conexion]. */
    private fun reanudarDesde(conexion: ConexionBodycam): ComandoDeBodycam {
        val orden = OrdenDeSubida(conexion, "INC_000032", AccionDeSubida.REANUDAR)
        return ComandoDeBodycam(orden.comando, orden.conexion)
    }

    private fun listaDe(conexion: ConexionBodycam) = ListaDeSubidas(
        conexion,
        listOf(SubidaDeEvidencia("INC_000032", entregada = false, cancelada = true, pendiente = false)),
    )

    @Test
    fun `una orden de la conexion actual se escribe`() {
        salida.abrir(bytesA, camaraA)
        salida.escribir(reanudarDesde(camaraA))
        assertEquals("UPLOAD_RESUME:INC_000032\n", bytesA.toString())
    }

    @Test
    fun `una orden con la lista de A no llega a B aunque tenga el mismo incidente`() {
        salida.abrir(bytesA, camaraA)
        val orden = reanudarDesde(camaraA)
        salida.cerrar()
        salida.abrir(bytesB, camaraB)

        salida.escribir(orden)

        assertEquals("", bytesA.toString())
        assertEquals("", bytesB.toString())
    }

    @Test
    fun `tampoco vale tras reconectar con la misma camara`() {
        salida.abrir(bytesA, camaraA)
        val orden = reanudarDesde(camaraA)
        salida.cerrar()
        salida.abrir(bytesB, ConexionBodycam("W1 A"))

        salida.escribir(orden)

        assertEquals("", bytesB.toString())
    }

    @Test
    fun `una orden en espera se pierde al cortarse el enlace`() {
        emparejando = true
        salida.abrir(bytesA, camaraA)
        salida.escribir(reanudarDesde(camaraA))
        salida.cerrar()

        assertTrue(salida.sacarEnEspera().isEmpty())
    }

    @Test
    fun `una orden sacada de la espera conserva su conexion`() {
        emparejando = true
        salida.abrir(bytesA, camaraA)
        salida.escribir(reanudarDesde(camaraA))
        assertEquals("", bytesA.toString())
        val sacadas = salida.sacarEnEspera()
        assertEquals(1, sacadas.size)

        // La conexion cambia entre sacarla de la espera y escribirla.
        emparejando = false
        salida.cerrar()
        salida.abrir(bytesB, camaraB)
        sacadas.forEach(salida::escribir)

        assertEquals("", bytesB.toString())
    }

    @Test
    fun `una orden de A no entra en la espera de B`() {
        salida.abrir(bytesA, camaraA)
        val orden = reanudarDesde(camaraA)
        salida.cerrar()
        emparejando = true
        salida.abrir(bytesB, camaraB)

        salida.escribir(orden)

        assertTrue(salida.sacarEnEspera().isEmpty())
    }

    @Test
    fun `la espera sale en orden si la conexion sigue, sin guardar STATUS ni retener AUTH`() {
        emparejando = true
        salida.abrir(bytesA, camaraA)
        salida.escribir(ComandoDeBodycam("AUTH_HELLO"))
        salida.escribir(ComandoDeBodycam("STATUS"))
        salida.escribir(ComandoDeBodycam("UPLOAD_LIST"))
        salida.escribir(reanudarDesde(camaraA))
        emparejando = false

        salida.sacarEnEspera().forEach(salida::escribir)

        assertEquals("AUTH_HELLO\nUPLOAD_LIST\nUPLOAD_RESUME:INC_000032\n", bytesA.toString())
    }

    @Test
    fun `la lista es null hasta que llega, y una vacia no es null`() {
        assertNull(subidas.lista.value)
        subidas.empezar(camaraA)
        assertNull(subidas.lista.value)

        subidas.recibir(ListaDeSubidas(camaraA, emptyList()))

        assertNotNull(subidas.lista.value)
    }

    @Test
    fun `la lista se vacia al cortarse el enlace y al empezar otra conexion`() {
        subidas.empezar(camaraA)
        subidas.recibir(listaDe(camaraA))
        subidas.terminar()
        assertNull(subidas.lista.value)

        subidas.empezar(camaraA)
        subidas.recibir(listaDe(camaraA))
        subidas.empezar(camaraB)
        assertNull(subidas.lista.value)
    }

    @Test
    fun `una lista tardia de A no rellena la de B ni aparece sin conexion`() {
        subidas.empezar(camaraA)
        subidas.terminar()
        subidas.recibir(listaDe(camaraA))
        assertNull(subidas.lista.value)

        subidas.empezar(camaraB)
        subidas.recibir(listaDe(camaraA))
        assertNull(subidas.lista.value)

        val deB = listaDe(camaraB)
        subidas.recibir(deB)
        subidas.recibir(listaDe(camaraA))
        assertEquals(deB, subidas.lista.value)
    }

    @Test
    fun `la camara se nombra con su unidad en cuanto se sabe`() {
        assertEquals("W1 A", camaraA.camara)
        camaraA.unidad = "BWC-7D6F"
        assertEquals("W1 A (BWC-7D6F)", camaraA.camara)
    }
}
