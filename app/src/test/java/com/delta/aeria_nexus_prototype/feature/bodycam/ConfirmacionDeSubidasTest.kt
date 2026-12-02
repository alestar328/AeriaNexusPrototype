package com.delta.aeria_nexus_prototype.feature.bodycam

import com.delta.aeria_nexus_prototype.data.AccionDeSubida
import com.delta.aeria_nexus_prototype.data.ConexionBodycam
import com.delta.aeria_nexus_prototype.data.ListaDeSubidas
import com.delta.aeria_nexus_prototype.data.OrdenDeSubida
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ConfirmacionDeSubidasTest {

    private val uiState = MutableStateFlow(SubidasUiState(conectada = true, cargando = true))
    private val enviadas = mutableListOf<OrdenDeSubida>()
    private val confirmacion = ConfirmacionDeSubidas(uiState) { enviadas += it }

    private val listaA = ListaDeSubidas(ConexionBodycam("W1 A"), emptyList())
    private val listaB = ListaDeSubidas(ConexionBodycam("W1 B"), emptyList())

    /** Toca QUEUE AGAIN en la fila de A y devuelve la orden que se pregunta. */
    private fun tocarReanudar(): OrdenDeSubida {
        confirmacion.alCambiarLista(listaA)
        confirmacion.pedir(listaA, INCIDENTE, AccionDeSubida.REANUDAR)
        return checkNotNull(uiState.value.confirmando)
    }

    @Test
    fun `tocar QUEUE AGAIN o CANCEL no envia nada sin confirmar`() {
        val orden = tocarReanudar()
        assertEquals("W1 A", orden.camara)
        assertEquals(INCIDENTE, orden.incidente)
        confirmacion.cerrar()

        confirmacion.pedir(listaA, INCIDENTE, AccionDeSubida.CANCELAR)
        confirmacion.cerrar()

        assertNull(uiState.value.confirmando)
        assertTrue(enviadas.isEmpty())
    }

    @Test
    fun `confirmar dos veces envia un solo UPLOAD_RESUME`() {
        val orden = tocarReanudar()

        confirmacion.confirmar(orden)
        confirmacion.confirmar(orden)

        assertEquals(listOf("UPLOAD_RESUME:$INCIDENTE"), enviadas.map { it.comando })
        assertNull(uiState.value.confirmando)
    }

    @Test
    fun `confirmar la cancelacion envia UPLOAD_CANCEL`() {
        confirmacion.alCambiarLista(listaA)
        confirmacion.pedir(listaA, INCIDENTE, AccionDeSubida.CANCELAR)
        confirmacion.confirmar(checkNotNull(uiState.value.confirmando))

        assertEquals(listOf("UPLOAD_CANCEL:$INCIDENTE"), enviadas.map { it.comando })
    }

    @Test
    fun `una pregunta ya cerrada no se puede confirmar`() {
        val orden = tocarReanudar()
        confirmacion.cerrar()

        confirmacion.confirmar(orden)

        assertTrue(enviadas.isEmpty())
    }

    @Test
    fun `al cortarse el enlace la pregunta se cierra y ya no vale`() {
        val orden = tocarReanudar()
        confirmacion.alCambiarLista(null)
        assertNull(uiState.value.confirmando)

        confirmacion.alCambiarLista(listaB)
        confirmacion.confirmar(orden)

        assertTrue(enviadas.isEmpty())
    }

    @Test
    fun `la pregunta se cierra aunque la lista pase de A a B sin quedar vacia`() {
        // StateFlow puede saltarse el null intermedio.
        val orden = tocarReanudar()
        confirmacion.alCambiarLista(listaB)
        assertNull(uiState.value.confirmando)

        confirmacion.confirmar(orden)

        assertTrue(enviadas.isEmpty())
    }

    @Test
    fun `tocar una fila de A que aun se ve cuando ya hay lista de B no pregunta nada`() {
        confirmacion.alCambiarLista(listaB)
        confirmacion.pedir(listaA, INCIDENTE, AccionDeSubida.REANUDAR)
        assertNull(uiState.value.confirmando)
    }

    @Test
    fun `refrescar la lista en la misma conexion no cierra la pregunta`() {
        val orden = tocarReanudar()
        confirmacion.alCambiarLista(ListaDeSubidas(listaA.conexion, emptyList()))

        assertEquals(orden, uiState.value.confirmando)
    }

    @Test
    fun `sin lista se sigue esperando, y una lista vacia ya es una respuesta`() {
        confirmacion.alCambiarLista(null)
        assertTrue(uiState.value.cargando)
        assertNull(uiState.value.lista)

        confirmacion.alCambiarLista(listaA)
        assertEquals(false, uiState.value.cargando)
        assertNotNull(uiState.value.lista)
    }

    private companion object {
        const val INCIDENTE = "INC_000032"
    }
}
