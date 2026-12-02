package com.delta.aeria_nexus_prototype.data

import com.delta.aeria_nexus_prototype.data.model.EvidenceClass
import com.delta.aeria_nexus_prototype.data.model.Priority
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AnotacionesBackendTest {

    @Test
    fun `la lista se queda solo con lo de la bodycam y lee sus campos`() {
        val cuerpo = """{"count":2,"next_offset":null,"results":[
            {"id":"u1","created_at":"2026-12-02T10:12:40Z","type":"","priority":"high","location":"",
             "sources":[{"device_id":"BWC-7D6F","kind":"bodycam","device_incident_id":"INC_000056"}],
             "annotatable":true,"agent_annotation":null},
            {"id":"u2","sources":[{"device_id":"DEV-1","kind":"phone","device_incident_id":"INC-2026-1"}],
             "annotatable":true,"agent_annotation":null}]}"""
        val lista = AnotacionesBackend.leerLista(cuerpo)!!
        assertEquals(1, lista.size)
        assertEquals("INC_000056", lista[0].incidenteDeCamara)
        assertEquals(Priority.HIGH, lista[0].prioridad)
        assertFalse(lista[0].anotado)
    }

    @Test
    fun `una lista ilegible es null, no vacia`() {
        assertNull(AnotacionesBackend.leerLista("<html>"))
    }

    @Test
    fun `solo los ficheros de evidencia se clasifican`() {
        val cuerpo = """[{"id":"f1","kind":"evidence","label":"","classification":"VEHICLE"},
            {"id":"f2","kind":"proxy","label":""}]"""
        val ficheros = AnotacionesBackend.leerFicheros(cuerpo)!!
        assertEquals(listOf(FicheroDeEvidencia("f1", "", EvidenceClass.VEHICLE)), ficheros)
    }

    @Test
    fun `el cuerpo lleva la ficha completa y nunca 0_0`() {
        val anotacion = Anotacion(Priority.CRITICAL, "Quezon Ave", 0.0, 0.0, "", 2, mapOf("f1" to EvidenceClass.PERSON))
        val json = AnotacionesBackend.cuerpoDeAnotacion("id-1", anotacion)
        assertEquals("critical", json.getString("priority"))
        assertEquals("FIELD", json.getString("type_code"))
        assertFalse(json.getJSONObject("location").has("latitude"))
        assertFalse(json.has("narrative"))
        assertEquals("PERSON", json.getJSONArray("evidence").getJSONObject(0).getString("classification"))
    }

    @Test
    fun `la anotacion previa se lee del detalle para no borrarla`() {
        val cuerpo = """{"agent_annotation":{"priority":"low","location":{"text":"Plaza","latitude":14.6,"longitude":121.0},
            "narrative":"Texto","witness_count":3,"evidence":[{"file_id":"f1","classification":"OTHER"}]}}"""
        val previa = AnotacionesBackend.leerAnotacionDelDetalle(cuerpo)!!
        assertEquals(Priority.LOW, previa.prioridad)
        assertEquals(3, previa.testigos)
        assertEquals(EvidenceClass.OTHER, previa.clasificaciones["f1"])
        assertNull(AnotacionesBackend.leerAnotacionDelDetalle("""{"agent_annotation":null}"""))
    }

    @Test
    fun `las respuestas del contrato`() {
        assertEquals(ResultadoDeAnotar.GUARDADA, AnotacionesBackend.leerAnotar(200, ""))
        assertEquals(ResultadoDeAnotar.NO_ANOTABLE, AnotacionesBackend.leerAnotar(409, """{"code":"not_annotatable"}"""))
        assertEquals(ResultadoDeAnotar.CONFLICTO, AnotacionesBackend.leerAnotar(409, """{"code":"annotation_id_conflict"}"""))
        assertTrue(AnotacionesBackend.leerAnotar(500, "") == ResultadoDeAnotar.ERROR)
    }
}
