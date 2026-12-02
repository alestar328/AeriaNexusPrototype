package com.delta.aeria_nexus_prototype.feature.draftreport

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.delta.aeria_nexus_prototype.data.CoberturaDelInforme
import com.delta.aeria_nexus_prototype.data.EstadoDelInforme
import com.delta.aeria_nexus_prototype.data.IncidentRepository
import com.delta.aeria_nexus_prototype.data.RespuestaDeGenerar
import com.delta.aeria_nexus_prototype.data.ResultadoDelInforme
import com.delta.aeria_nexus_prototype.data.model.ReportIncident
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class DraftReportUiState(
    // Null mientras se hace la primera consulta.
    val estado: EstadoDelInforme? = null,
    val incident: ReportIncident? = null,
    val cobertura: CoberturaDelInforme? = null,
    // Lo que contesto el servidor al ultimo "Generate". Null si no se ha pedido.
    val respuesta: RespuestaDeGenerar? = null,
    val confirmarActualizacion: Boolean = false,
    val isLoading: Boolean = false,
    val selectedSegmentId: String? = null,
    val isEditing: Boolean = false,
    // Textos modificados por el agente, por id de parrafo.
    val editedTexts: Map<String, String> = emptyMap(),
    val approved: Boolean = false,
)

/** Borrador que la IA de AeriaOne redacta con la evidencia: revision, edicion y aprobacion. */
class DraftReportViewModel(
    private val repositorio: IncidentRepository,
    private val incidentId: String,
) : ViewModel() {

    private val _uiState = MutableStateFlow(DraftReportUiState())
    val uiState: StateFlow<DraftReportUiState> = _uiState.asStateFlow()

    init {
        cargar()
    }

    /**
     * Lee el informe. Si el analisis no habia empezado, lo pide: el agente ya ha tocado
     * "Generate RMS draft". Un borrador que ya existe nunca se rehace sin que lo pida.
     */
    fun cargar() = trabajar {
        val resultado = esperarInforme(yaPedido = false)
        val faltaPedirlo = resultado.estado == EstadoDelInforme.SIN_EMPEZAR &&
            resultado.cobertura?.sePuedeGenerar == true
        if (faltaPedirlo) pedirYEsperar() else mostrar(resultado)
    }

    /** Pide el analisis. Si el agente habia cambiado el borrador, antes pregunta. */
    fun generar() {
        if (_uiState.value.editedTexts.isNotEmpty()) {
            _uiState.update { it.copy(confirmarActualizacion = true) }
        } else {
            confirmarGenerar()
        }
    }

    fun confirmarGenerar() {
        cancelarActualizacion()
        trabajar { pedirYEsperar() }
    }

    fun cancelarActualizacion() {
        _uiState.update { it.copy(confirmarActualizacion = false) }
    }

    private fun trabajar(trabajo: suspend () -> Unit) {
        if (_uiState.value.isLoading) return
        // Fuera de la corrutina: dos toques seguidos lanzarian dos consultas.
        _uiState.update { it.copy(isLoading = true, respuesta = null) }
        viewModelScope.launch {
            trabajo()
            _uiState.update { it.copy(isLoading = false) }
        }
    }

    private suspend fun pedirYEsperar() {
        val respuesta = repositorio.generarInforme(incidentId)
        _uiState.update { it.copy(respuesta = respuesta) }
        if (respuesta == RespuestaDeGenerar.ACEPTADA) {
            mostrar(esperarInforme(yaPedido = true))
        }
    }

    /** Vuelve a preguntar cada poco mientras el servidor siga trabajando. */
    private suspend fun esperarInforme(yaPedido: Boolean): ResultadoDelInforme {
        var resultado = repositorio.pedirInforme(incidentId)
        while (hayQueEsperar(resultado, yaPedido)) {
            val enEspera = resultado
            _uiState.update { it.copy(estado = enEspera.estado, cobertura = enEspera.cobertura) }
            delay(ESPERA_MILLIS)
            resultado = repositorio.pedirInforme(incidentId)
        }
        return resultado
    }

    private fun hayQueEsperar(resultado: ResultadoDelInforme, yaPedido: Boolean): Boolean =
        when (resultado.estado) {
            // Si el servidor deja volver a pedirlo, es que el analisis se quedo parado.
            EstadoDelInforme.ANALIZANDO -> resultado.cobertura?.sePuedeGenerar != true
            EstadoDelInforme.SIN_EMPEZAR -> yaPedido
            else -> false
        }

    /** Un fallo al actualizar no borra el borrador que ya se estaba viendo ni sus cambios. */
    private fun mostrar(resultado: ResultadoDelInforme) {
        _uiState.update {
            val conservaElBorrador = resultado.informe == null ||
                resultado.informe.narrative == it.incident?.narrative
            it.copy(
                estado = resultado.estado,
                cobertura = resultado.cobertura,
                incident = resultado.informe ?: it.incident,
                editedTexts = if (conservaElBorrador) it.editedTexts else emptyMap(),
                selectedSegmentId = if (conservaElBorrador) it.selectedSegmentId else null,
            )
        }
    }

    /** Selecciona o deselecciona un parrafo para ver su evidencia enlazada. */
    fun toggleSegment(segmentId: String) {
        _uiState.update {
            it.copy(selectedSegmentId = if (it.selectedSegmentId == segmentId) null else segmentId)
        }
    }

    fun clearSelection() {
        _uiState.update { it.copy(selectedSegmentId = null) }
    }

    fun toggleEditing() {
        _uiState.update { it.copy(isEditing = !it.isEditing) }
    }

    fun onSegmentTextChange(segmentId: String, text: String) {
        _uiState.update { it.copy(editedTexts = it.editedTexts + (segmentId to text)) }
    }

    /** Aprueba el borrador con los cambios del agente, que son los que pasan al formulario RMS. */
    fun approve() {
        val estado = _uiState.value
        val informe = estado.incident ?: return
        val narrativa = informe.narrative.map { parrafo ->
            parrafo.copy(text = estado.editedTexts[parrafo.id] ?: parrafo.text)
        }
        repositorio.guardarInformeAprobado(informe.copy(narrative = narrativa))
        _uiState.update { it.copy(approved = true) }
    }

    /** Sin esto, volver atras desde el formulario RMS lo abriria otra vez. */
    fun onApprovalHandled() {
        _uiState.update { it.copy(approved = false) }
    }

    private companion object {
        // El analisis tarda minutos: preguntar mas a menudo solo gasta bateria.
        const val ESPERA_MILLIS = 15_000L
    }
}
