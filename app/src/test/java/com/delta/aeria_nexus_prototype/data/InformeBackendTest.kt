package com.delta.aeria_nexus_prototype.data

import com.delta.aeria_nexus_prototype.data.model.ConfidenceLevel
import com.delta.aeria_nexus_prototype.data.model.EvidenceSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class InformeBackendTest {

    private val id = "INC-2026-00042"

    private val parrafos = """
        [{"id": "n1", "text": "The officer stopped the car.", "confidence": "medium",
          "evidenceRef": {"clipStart": "00:00:05", "clipEnd": "00:00:20",
                          "transcriptSnippet": "Good evening", "source": "falcon_lens"}},
         {"id": "n2", "text": "The driver left.", "confidence": "otra", "evidenceRef": null}]
    """.trimIndent()

    private fun respuesta(estado: String, narrativa: String = "[]") = """
        {"id": "a1b2", "caseNumber": "45900-2026", "type": "Traffic Stop", "status": "needs_review",
         "priority": "high", "location": null, "officer": null, "involvedOfficers": [],
         "narrative": $narrativa,
         "suspects": [{"id": "s1", "name": "Unknown male", "charges": ["Speeding"]}],
         "evidence": [], "supervisorNote": "",
         "incident_processing_status": {"status": "$estado"}}
    """.trimIndent()

    @Test
    fun `el informe terminado trae la narrativa y conserva el id del telefono`() {
        val resultado = InformeBackend.leer(respuesta("COMPLETED", parrafos), id)

        assertEquals(EstadoDelInforme.LISTO, resultado.estado)
        val informe = resultado.informe!!
        assertEquals(id, informe.id)
        assertEquals("The officer stopped the car.", informe.narrative[0].text)
        assertEquals(ConfidenceLevel.MEDIUM, informe.narrative[0].confidence)
        assertEquals(EvidenceSource.FALCON_LENS, informe.narrative[0].evidenceRef!!.source)
        assertEquals(listOf("Speeding"), informe.suspects[0].charges)
    }

    @Test
    fun `los null no salen como texto y una confianza desconocida es baja`() {
        val informe = InformeBackend.leer(respuesta("COMPLETED", parrafos), id).informe!!

        assertEquals("", informe.location)
        assertEquals("", informe.officer.name)
        assertEquals(ConfidenceLevel.LOW, informe.narrative[1].confidence)
        assertNull(informe.narrative[1].evidenceRef)
    }

    @Test
    fun `a medio analizar no se ensena nada aunque ya haya parrafos`() {
        val resultado = InformeBackend.leer(respuesta("EXTRACTING_INSIGHTS", parrafos), id)

        assertEquals(ResultadoDelInforme(EstadoDelInforme.ANALIZANDO), resultado)
    }

    @Test
    fun `la cobertura dice que falta y el origen del telefono se reconoce`() {
        val cuerpo = respuesta("COMPLETED", parrafos.replace("falcon_lens", "phone_media")).dropLast(1) + """
            , "analysis": {"included": 2, "pending": 1, "canGenerate": true, "custodyWarning": false,
              "skipped": [{"evidenceId": "E3", "mediaType": "photo", "reason": "photo_too_large"}]}}
        """.trimIndent()

        val resultado = InformeBackend.leer(cuerpo, id)

        val omitida = PiezaOmitida("E3", "photo", "photo_too_large")
        assertEquals(CoberturaDelInforme(2, 1, listOf(omitida), true, false), resultado.cobertura)
        assertEquals(EvidenceSource.PHONE, resultado.informe!!.narrative[0].evidenceRef!!.source)
    }

    @Test
    fun `la respuesta a generar distingue cada motivo`() {
        val casos = listOf(
            Triple(202, "", RespuestaDeGenerar.ACEPTADA),
            Triple(200, "", RespuestaDeGenerar.ACEPTADA),
            Triple(409, """{"code": "report_locked"}""", RespuestaDeGenerar.BLOQUEADO),
            Triple(409, """{"code": "no_evidence"}""", RespuestaDeGenerar.SIN_EVIDENCIA),
            Triple(409, """{"code": "ambiguous_incident"}""", RespuestaDeGenerar.ERROR),
            Triple(404, """{"detail": "Not found."}""", RespuestaDeGenerar.NO_SUBIDO),
            Triple(404, "", RespuestaDeGenerar.ERROR),
            Triple(403, "", RespuestaDeGenerar.SIN_SESION),
            Triple(503, """{"code": "queue_unavailable"}""", RespuestaDeGenerar.ERROR),
        )
        casos.forEach { (codigo, cuerpo, esperado) ->
            assertEquals(esperado, InformeBackend.leerGenerar(codigo, cuerpo))
        }
    }

    @Test
    fun `los demas estados no traen informe`() {
        val esperados = mapOf(
            respuesta("PENDING") to EstadoDelInforme.SIN_EMPEZAR,
            respuesta("FAILED") to EstadoDelInforme.ANALISIS_FALLIDO,
            respuesta("COMPLETED") to EstadoDelInforme.SIN_NARRATIVA,
            respuesta("NUEVO_ESTADO") to EstadoDelInforme.ERROR,
            "no es json" to EstadoDelInforme.ERROR,
        )
        esperados.forEach { (cuerpo, estado) ->
            assertEquals(ResultadoDelInforme(estado), InformeBackend.leer(cuerpo, id))
        }
    }
}
