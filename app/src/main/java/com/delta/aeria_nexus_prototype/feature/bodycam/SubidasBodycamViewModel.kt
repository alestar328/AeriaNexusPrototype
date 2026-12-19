package com.delta.aeria_nexus_prototype.feature.bodycam

import com.delta.aeria_nexus_prototype.R
import com.delta.aeria_nexus_prototype.ui.textos.tx
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.delta.aeria_nexus_prototype.data.AccionDeSubida
import com.delta.aeria_nexus_prototype.data.BodycamRepository
import com.delta.aeria_nexus_prototype.data.BodycamState
import com.delta.aeria_nexus_prototype.data.ListaDeSubidas
import com.delta.aeria_nexus_prototype.data.OrdenDeSubida
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SubidasUiState(
    val conectada: Boolean = false,
    // Null hasta que llega la de la conexion en curso. Una lista vacia es otra cosa.
    val lista: ListaDeSubidas? = null,
    val cargando: Boolean = false,
    // Orden que espera la confirmacion del agente.
    val confirmando: OrdenDeSubida? = null,
    val feedback: String? = null,
)

/**
 * Subidas de evidencia de la bodycam, con el boton de cancelar.
 *
 * ## Por que existe esta pantalla
 *
 * La bodycam no se rinde nunca subiendo: reencola cada incidente sin entregar en
 * cada arranque y reintenta con espera creciente. Es lo que queremos para una
 * evidencia real en una furgoneta sin cobertura, y un bucle infinito para una
 * prueba vieja o un destino mal configurado. Cancelar es la puerta de salida, y el
 * telefono es el unico sitio con pantalla para enseñar la lista y elegir: la de la
 * unidad mide 3 cm.
 *
 * ## Cancelar no borra
 *
 * Corta la transferencia y saca el incidente de la cola. El video se queda en la
 * unidad y se puede devolver a la cola sin repetir un solo byte, porque el
 * servidor conserva los bloques que ya recibio. Por eso el dialogo de confirmacion
 * dice exactamente eso: si diera a entender que borra, nadie lo usaria.
 */
class SubidasBodycamViewModel(
    private val bodycamRepository: BodycamRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(SubidasUiState())
    val uiState: StateFlow<SubidasUiState> = _uiState.asStateFlow()

    private val confirmacion = ConfirmacionDeSubidas(_uiState, bodycamRepository::ordenarSubida)

    private var feedbackJob: Job? = null

    init {
        viewModelScope.launch {
            bodycamRepository.state.collect { estado ->
                val conectada = estado == BodycamState.CONNECTED
                _uiState.update { it.copy(conectada = conectada) }
                // La lista se vacia al cortarse el enlace: se vuelve a pedir en
                // cuanto hay por donde preguntar.
                if (conectada) refrescar()
            }
        }
        viewModelScope.launch {
            bodycamRepository.subidas.collect(confirmacion::alCambiarLista)
        }
        viewModelScope.launch {
            bodycamRepository.commandResponses.collect { respuesta ->
                when {
                    respuesta.startsWith("OK:UPLOAD_CANCEL") -> {
                        mostrar(tx(R.string.upload_cancelled_video_kept_on_the_camer))
                        refrescar()
                    }
                    respuesta.startsWith("OK:UPLOAD_RESUME") -> {
                        mostrar(tx(R.string.back_in_the_camera_s_upload_queue))
                        refrescar()
                    }
                    respuesta.startsWith("ERROR:") ->
                        mostrar(tx(R.string.bodycam_2, respuesta.removePrefix("ERROR:")))
                }
            }
        }
    }

    fun refrescar() {
        if (!_uiState.value.conectada) return
        _uiState.update { it.copy(cargando = true) }
        bodycamRepository.pedirSubidas()
        // La lista llega por el mismo canal de texto que todo lo demas; si la
        // bodycam no contesta, el indicador no se puede quedar girando para siempre.
        viewModelScope.launch {
            delay(TIEMPO_DE_ESPERA_MILLIS)
            _uiState.update { if (it.cargando) it.copy(cargando = false) else it }
        }
    }

    fun pedirConfirmacion(lista: ListaDeSubidas, incidente: String, accion: AccionDeSubida) =
        confirmacion.pedir(lista, incidente, accion)

    fun cerrarConfirmacion() = confirmacion.cerrar()

    fun confirmar(orden: OrdenDeSubida) = confirmacion.confirmar(orden)

    private fun mostrar(mensaje: String) {
        feedbackJob?.cancel()
        _uiState.update { it.copy(feedback = mensaje) }
        feedbackJob = viewModelScope.launch {
            delay(FEEDBACK_MILLIS)
            _uiState.update { it.copy(feedback = null) }
        }
    }

    companion object {
        private const val FEEDBACK_MILLIS = 3_000L
        private const val TIEMPO_DE_ESPERA_MILLIS = 5_000L
    }
}
