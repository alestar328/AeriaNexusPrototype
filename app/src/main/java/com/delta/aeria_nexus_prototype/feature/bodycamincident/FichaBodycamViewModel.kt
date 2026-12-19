package com.delta.aeria_nexus_prototype.feature.bodycamincident

import com.delta.aeria_nexus_prototype.R
import com.delta.aeria_nexus_prototype.ui.textos.tx
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.delta.aeria_nexus_prototype.data.Anotacion
import com.delta.aeria_nexus_prototype.data.FicheroDeEvidencia
import com.delta.aeria_nexus_prototype.data.IncidenteDeBodycam
import com.delta.aeria_nexus_prototype.data.IncidentesDeBodycamRepository
import com.delta.aeria_nexus_prototype.data.ResultadoDeAnotar
import com.delta.aeria_nexus_prototype.data.model.EvidenceClass
import com.delta.aeria_nexus_prototype.data.model.Priority
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class FichaBodycamUiState(
    val incidente: IncidenteDeBodycam? = null,
    val cargando: Boolean = true,
    val errorDeCarga: Boolean = false,
    val prioridad: Priority = Priority.MEDIUM,
    val ubicacion: String = "",
    val latitud: Double? = null,
    val longitud: Double? = null,
    val buscandoUbicacion: Boolean = false,
    val narrativa: String = "",
    val testigos: Int = 0,
    val ficheros: List<FicheroDeEvidencia> = emptyList(),
    val clasificaciones: Map<String, EvidenceClass> = emptyMap(),
    val guardando: Boolean = false,
    val mensaje: String? = null,
    val guardada: Boolean = false,
) {
    val puedeGuardar: Boolean get() = !cargando && !guardando && ubicacion.isNotBlank() && incidente?.anotable == true
}

/** Ficha del agente sobre un incidente que la bodycam subio a Nexus (incident-annotation.md). */
class FichaBodycamViewModel(
    private val incidenteId: String,
    private val repositorio: IncidentesDeBodycamRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(FichaBodycamUiState(incidente = repositorio.buscar(incidenteId)))
    val uiState: StateFlow<FichaBodycamUiState> = _uiState.asStateFlow()

    // El mismo annotation_id mientras la ficha no cambie: un reintento por mala cobertura
    // no crea una segunda anotacion. Si el agente cambia algo, la ficha es otra y lleva id nuevo.
    private var ultimoEnvio: Pair<Anotacion, String>? = null

    init {
        cargar()
    }

    fun cargar() {
        _uiState.update { it.copy(cargando = true, errorDeCarga = false) }
        viewModelScope.launch {
            val ficheros = repositorio.ficheros(incidenteId)
            val previa = repositorio.anotacionActual(incidenteId)
            _uiState.update { estado ->
                val base = estado.copy(cargando = false, errorDeCarga = ficheros == null, ficheros = ficheros.orEmpty())
                if (previa != null) conAnotacionPrevia(base, previa) else conDatosDelIncidente(base, ficheros.orEmpty())
            }
        }
    }

    fun onPrioridad(prioridad: Priority) = _uiState.update { it.copy(prioridad = prioridad) }

    // Escribirla a mano quita las coordenadas: ya no dicen lo mismo que el texto.
    fun onUbicacion(texto: String) = _uiState.update { it.copy(ubicacion = texto, latitud = null, longitud = null) }

    fun onNarrativa(texto: String) = _uiState.update { it.copy(narrativa = texto.take(MAXIMO_NARRATIVA)) }

    fun onTestigos(cambio: Int) = _uiState.update { it.copy(testigos = (it.testigos + cambio).coerceAtLeast(0)) }

    fun onClasificar(ficheroId: String, clase: EvidenceClass) =
        _uiState.update { it.copy(clasificaciones = it.clasificaciones + (ficheroId to clase)) }

    fun usarMiUbicacion() {
        _uiState.update { it.copy(buscandoUbicacion = true) }
        viewModelScope.launch {
            val actual = repositorio.ubicacionActual()
            _uiState.update { estado ->
                if (actual == null) {
                    estado.copy(buscandoUbicacion = false, mensaje = tx(R.string.no_location_fix_type_the_address_instead))
                } else {
                    estado.copy(buscandoUbicacion = false, ubicacion = actual.texto, latitud = actual.latitud, longitud = actual.longitud)
                }
            }
        }
    }

    fun guardar() {
        val estado = _uiState.value
        if (!estado.puedeGuardar) return
        val anotacion = Anotacion(
            prioridad = estado.prioridad,
            ubicacion = estado.ubicacion.trim(),
            latitud = estado.latitud,
            longitud = estado.longitud,
            narrativa = estado.narrativa.trim(),
            testigos = estado.testigos,
            clasificaciones = estado.clasificaciones,
        )
        val annotationId = ultimoEnvio?.takeIf { it.first == anotacion }?.second ?: UUID.randomUUID().toString()
        ultimoEnvio = anotacion to annotationId
        _uiState.update { it.copy(guardando = true, mensaje = null) }
        viewModelScope.launch {
            val resultado = repositorio.anotar(incidenteId, annotationId, anotacion)
            // Con conflicto, el siguiente intento lleva id nuevo: el viejo ya tiene otro cuerpo.
            if (resultado == ResultadoDeAnotar.CONFLICTO) ultimoEnvio = null
            _uiState.update {
                it.copy(
                    guardando = false,
                    guardada = resultado == ResultadoDeAnotar.GUARDADA,
                    mensaje = mensajeDe(resultado),
                    incidente = repositorio.buscar(incidenteId) ?: it.incidente,
                )
            }
        }
    }

    fun cerrarMensaje() = _uiState.update { it.copy(mensaje = null) }

    private fun conAnotacionPrevia(estado: FichaBodycamUiState, previa: Anotacion) = estado.copy(
        prioridad = previa.prioridad,
        ubicacion = previa.ubicacion,
        latitud = previa.latitud,
        longitud = previa.longitud,
        narrativa = previa.narrativa,
        testigos = previa.testigos,
        clasificaciones = previa.clasificaciones,
    )

    private fun conDatosDelIncidente(estado: FichaBodycamUiState, ficheros: List<FicheroDeEvidencia>) = estado.copy(
        prioridad = estado.incidente?.prioridad ?: Priority.MEDIUM,
        ubicacion = estado.incidente?.ubicacion.orEmpty(),
        clasificaciones = ficheros.mapNotNull { f -> f.clasificacion?.let { f.id to it } }.toMap(),
    )

    private fun mensajeDe(resultado: ResultadoDeAnotar): String = when (resultado) {
        ResultadoDeAnotar.GUARDADA -> tx(R.string.saved_in_nexus)
        ResultadoDeAnotar.NO_ANOTABLE -> tx(R.string.this_incident_was_already_submitted_and)
        ResultadoDeAnotar.NO_ENCONTRADO -> tx(R.string.nexus_does_not_show_this_incident_for_yo)
        ResultadoDeAnotar.INVALIDA -> tx(R.string.nexus_did_not_accept_some_fields_check_t)
        ResultadoDeAnotar.CONFLICTO -> tx(R.string.nexus_saw_a_different_version_save_again)
        ResultadoDeAnotar.SIN_SESION -> tx(R.string.no_session_with_nexus_unlock_and_try_aga)
        ResultadoDeAnotar.ERROR -> tx(R.string.no_connection_nothing_was_saved_try_agai)
    }

    private companion object {
        const val MAXIMO_NARRATIVA = 20_000
    }
}
