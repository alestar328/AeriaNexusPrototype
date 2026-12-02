package com.delta.aeria_nexus_prototype.data

import com.delta.aeria_nexus_prototype.data.LineasDeSubida.aviso
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ProgresoDeSubidaTest {

    @Test
    fun `lee progreso con y sin motivo y descarta lo mal formado`() {
        assertEquals(
            ProgresoDeSubida("INC_000032", 45, "uploading", ""),
            LineasDeSubida.leerProgreso("UPLOAD_PROGRESS:INC_000032:45:uploading"),
        )
        assertEquals("network", LineasDeSubida.leerProgreso("UPLOAD_PROGRESS:INC_1:10:retrying:network")?.motivo)
        assertNull(LineasDeSubida.leerProgreso("UPLOAD_PROGRESS:INC_1:x:uploading"))
        assertNull(LineasDeSubida.leerProgreso("UPLOAD_PROGRESS::5:uploading"))
    }

    @Test
    fun `un rechazo es un estado mas`() {
        assertEquals(
            ProgresoDeSubida("INC_9", 0, "rejected", "profile_suspended"),
            LineasDeSubida.leerRechazo("UPLOAD_REJECTED:INC_9:profile_suspended"),
        )
    }

    @Test
    fun `la fila vacia es sin dato y el rechazo antiguo cuenta`() {
        assertNull(LineasDeSubida.deLaFila(JSONObject("""{"id":"INC_1","upload_state":"","progress":0}""")))
        assertEquals("rejected", LineasDeSubida.deLaFila(JSONObject("""{"id":"INC_1","rejected":"unauthorized"}"""))?.estado)
        assertEquals(70, LineasDeSubida.deLaFila(JSONObject("""{"id":"INC_1","upload_state":"uploading","progress":70}"""))?.porcentaje)
    }

    @Test
    fun `un aviso por cambio, nunca uno por linea`() {
        assertEquals(AvisoDeSubida.NADA, aviso("uploading", "uploading"))
        assertEquals(AvisoDeSubida.NORMAL, aviso("uploading", "retrying"))
        assertEquals(AvisoDeSubida.NADA, aviso("retrying", "retrying"))
        assertEquals(AvisoDeSubida.SUAVE, aviso("uploading", "paused"))
        assertEquals(AvisoDeSubida.QUITAR, aviso("paused", "uploading"))
        assertEquals(AvisoDeSubida.QUITAR, aviso("failed", "delivered"))
        assertEquals(AvisoDeSubida.NADA, aviso(null, "something_new"))
    }

    @Test
    fun `preparar no avisa, esperar carga si, y al subir se quita`() {
        assertEquals(AvisoDeSubida.NADA, aviso(null, "closing"))
        assertEquals(AvisoDeSubida.NORMAL, aviso("uploading", "waiting_charge"))
        assertEquals(AvisoDeSubida.QUITAR, aviso("waiting_charge", "uploading"))
        assertEquals("Could not prepare the video on the camera", LineasDeSubida.textoDelMotivo("failed", "close_failed"))
    }

    @Test
    fun `motivos conocidos en claro y desconocidos legibles`() {
        assertEquals("No connection", LineasDeSubida.textoDelMotivo("retrying", "network"))
        assertEquals("Rejected by the server", LineasDeSubida.textoDelMotivo("rejected", ""))
        assertEquals("Disk full", LineasDeSubida.textoDelMotivo("failed", "disk_full"))
    }

    @Test
    fun `entregar marca la fila y volver a subir quita el cancelado`() {
        val fila = SubidaDeEvidencia("INC_1", entregada = false, cancelada = true, pendiente = true)
        assertEquals(false, LineasDeSubida.aplicar(fila, ProgresoDeSubida("INC_1", 5, "uploading", "")).cancelada)
        assertEquals(true, LineasDeSubida.aplicar(fila, ProgresoDeSubida("INC_1", 100, "delivered", "")).entregada)
    }
}
