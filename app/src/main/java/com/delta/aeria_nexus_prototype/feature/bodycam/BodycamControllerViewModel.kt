package com.delta.aeria_nexus_prototype.feature.bodycam

import com.delta.aeria_nexus_prototype.R
import com.delta.aeria_nexus_prototype.ui.textos.tx
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.delta.aeria_nexus_prototype.data.BodycamRepository
import com.delta.aeria_nexus_prototype.data.BodycamState
import com.delta.aeria_nexus_prototype.data.BuscadorBodycam
import com.delta.aeria_nexus_prototype.data.DispositivoCercano
import com.delta.aeria_nexus_prototype.data.EstadoDelLogin
import com.delta.aeria_nexus_prototype.data.identity.CambioDePin
import com.delta.aeria_nexus_prototype.data.identity.IdentityRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class BodycamControllerUiState(
    val connectionState: BodycamState = BodycamState.DISCONNECTED,
    val batteryPercent: Int = 0,
    val isRecording: Boolean = false,
    val isStreaming: Boolean = false,
    // True cuando el livestream pedido desde esta pantalla ya arranco y hay
    // que abrir el visor; la pantalla lo consume con onViewerOpened().
    val openViewer: Boolean = false,
    // Mensaje corto de confirmacion o error de un comando; se borra solo.
    val commandFeedback: String? = null,
    // Bodycam con la que conecta este telefono; null hasta que el agente elige una.
    val bodycamElegida: DispositivoCercano? = null,
    val mostrarSelector: Boolean = false,
    val buscando: Boolean = false,
    val cercanas: List<DispositivoCercano> = emptyList(),
    // Login de la W1 (transport.md §4.5): para que se pide el PIN ahora, si se pide.
    val pinPara: PinPara? = null,
    val errorDePin: String? = null,
    val login: EstadoDelLogin = EstadoDelLogin.Ninguno,
    // El agente dio el PIN en esta pantalla: el dialogo del codigo ya no lo vuelve a pedir.
    val pinDado: Boolean = false,
)

/** Para que se pide el PIN: conectar, repetir el login o un codigo que llego sin el. */
enum class PinPara { CONECTAR, REPETIR_LOGIN, CODIGO }

/**
 * Controlador remoto de la bodycam W1 por Bluetooth. El livestream desde aqui
 * tiene la misma semantica que el boton fisico SOS de la bodycam: al publicar
 * video con su uid de bodycam, todos los telefonos del canal reciben la emergencia.
 * Foto y grabacion son locales en la bodycam y no disparan ningun SOS.
 */
class BodycamControllerViewModel(
    private val bodycamRepository: BodycamRepository,
    private val buscadorBodycam: BuscadorBodycam,
    private val identidad: IdentityRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        BodycamControllerUiState(connectionState = bodycamRepository.state.value),
    )
    val uiState: StateFlow<BodycamControllerUiState> = _uiState.asStateFlow()

    // Solo el livestream pedido con el boton de esta pantalla abre el visor
    // automaticamente; si lo enciende el boton fisico, el agente decide.
    private var livestreamRequested = false

    private var feedbackJob: Job? = null
    private var busquedaJob: Job? = null

    init {
        viewModelScope.launch {
            bodycamRepository.bodycamElegida.collect { elegida ->
                _uiState.update { it.copy(bodycamElegida = elegida) }
            }
        }
        viewModelScope.launch {
            bodycamRepository.state.collect { estado ->
                _uiState.update { it.copy(connectionState = estado) }
            }
        }
        viewModelScope.launch {
            bodycamRepository.login.collect { login ->
                _uiState.update {
                    // Codigo en pantalla tras una reconexion sola: antes del codigo, el PIN.
                    val pedirPin = login is EstadoDelLogin.CodigoEnPantalla && login.necesitaPin && !it.pinDado
                    it.copy(login = login, pinPara = if (pedirPin && it.pinPara == null) PinPara.CODIGO else it.pinPara)
                }
            }
        }
        viewModelScope.launch {
            bodycamRepository.batteryPercent.collect { bateria ->
                _uiState.update { it.copy(batteryPercent = bateria) }
            }
        }
        viewModelScope.launch {
            bodycamRepository.isRecording.collect { grabando ->
                _uiState.update { it.copy(isRecording = grabando) }
            }
        }
        viewModelScope.launch {
            bodycamRepository.isStreaming.collect { transmitiendo ->
                if (transmitiendo && livestreamRequested) {
                    livestreamRequested = false
                    _uiState.update { it.copy(isStreaming = true, openViewer = true) }
                } else {
                    _uiState.update { it.copy(isStreaming = transmitiendo) }
                }
            }
        }
        viewModelScope.launch {
            bodycamRepository.commandResponses.collect { respuesta ->
                when {
                    respuesta == "OK:PHOTO" -> showFeedback("Photo captured on bodycam")
                    respuesta.startsWith("ERROR:") -> {
                        // Un error (por ejemplo bodycam sin WiFi al pedir el
                        // stream) anula la apertura automatica del visor.
                        livestreamRequested = false
                        showFeedback(tx(R.string.bodycam_2, respuesta.removePrefix("ERROR:")))
                    }
                }
            }
        }
    }

    /** Conectar pide antes el PIN del agente, salvo que esta camara ya tenga su sesion abierta. */
    fun connect() {
        if (bodycamRepository.necesitaPinParaConectar()) {
            _uiState.update { it.copy(pinPara = PinPara.CONECTAR, errorDePin = null, pinDado = false) }
        } else {
            bodycamRepository.connect()
        }
    }

    fun confirmarPin(pin: String) {
        val para = _uiState.value.pinPara ?: return
        when (identidad.comprobarPinActual(pin, via = "bodycam_login")) {
            CambioDePin.OK -> {
                _uiState.update { it.copy(pinPara = null, errorDePin = null, pinDado = true) }
                bodycamRepository.aprobarPinParaConectar()
                when (para) {
                    PinPara.CONECTAR -> bodycamRepository.connect()
                    PinPara.REPETIR_LOGIN -> bodycamRepository.repetirLogin()
                    PinPara.CODIGO -> Unit
                }
            }
            CambioDePin.PIN_ACTUAL_INCORRECTO -> {
                val quedan = identidad.status.value.attemptsLeft
                _uiState.update { it.copy(errorDePin = tx(R.string.wrong_pin_attempt_s_left, quedan)) }
            }
            // Agotados los intentos, la app se bloquea como en el desbloqueo.
            else -> _uiState.update { it.copy(pinPara = null, errorDePin = null) }
        }
    }

    fun cancelarPin() {
        // Sin PIN no hay codigo que teclear: sin exigencia, la camara sigue sin login.
        if (_uiState.value.pinPara == PinPara.CODIGO) bodycamRepository.saltarLogin()
        _uiState.update { it.copy(pinPara = null, errorDePin = null) }
    }

    fun enviarCodigo(codigo: String) {
        bodycamRepository.enviarCodigoDeLogin(codigo)
    }

    fun saltarLogin() = bodycamRepository.saltarLogin()

    /** Pedir otro codigo (caducado, demasiados intentos, sesion de la W1 caducada). */
    fun repetirLogin() {
        _uiState.update { it.copy(pinPara = PinPara.REPETIR_LOGIN, errorDePin = null, pinDado = false) }
    }

    fun disconnect() = bodycamRepository.disconnect()

    fun hasBluetoothPermission(): Boolean = bodycamRepository.hasBluetoothPermission()

    fun permisosDeBusqueda(): Array<String> = buscadorBodycam.permisosNecesarios()

    fun tienePermisosDeBusqueda(): Boolean = buscadorBodycam.tienePermisos()

    fun abrirSelector() {
        _uiState.update { it.copy(mostrarSelector = true) }
        buscar()
    }

    fun buscar() {
        // Los reintentos de conexion llaman a cancelDiscovery() y matarian la
        // busqueda a medias; ademas quien busca otra camara ya no quiere la actual.
        bodycamRepository.disconnect()
        val anterior = busquedaJob
        busquedaJob = viewModelScope.launch {
            // Hay que esperar a que la busqueda anterior acabe de cerrarse: su
            // cancelDiscovery() final cortaria la nueva recien arrancada.
            anterior?.cancelAndJoin()
            _uiState.update { it.copy(buscando = true, cercanas = emptyList()) }
            try {
                buscadorBodycam.buscar().collect { lista ->
                    _uiState.update { it.copy(cercanas = lista) }
                }
            } finally {
                _uiState.update { it.copy(buscando = false) }
            }
        }
    }

    fun elegirBodycam(dispositivo: DispositivoCercano) {
        cerrarSelector()
        bodycamRepository.elegirBodycam(dispositivo)
        connect()
    }

    fun cerrarSelector() {
        busquedaJob?.cancel()
        _uiState.update { it.copy(mostrarSelector = false) }
    }

    fun toggleLivestream() {
        if (_uiState.value.isStreaming) {
            bodycamRepository.sendCommand("STREAM_STOP")
        } else {
            livestreamRequested = true
            bodycamRepository.sendCommand("STREAM_START")
        }
    }

    fun toggleRecording() {
        val comando = if (_uiState.value.isRecording) "REC_STOP" else "REC_START"
        bodycamRepository.sendCommand(comando)
    }

    fun takePhoto() = bodycamRepository.sendCommand("PHOTO")

    /** La pantalla ya navego al visor del livestream; se apaga la orden. */
    fun onViewerOpened() {
        _uiState.update { it.copy(openViewer = false) }
    }

    private fun showFeedback(mensaje: String) {
        feedbackJob?.cancel()
        _uiState.update { it.copy(commandFeedback = mensaje) }
        feedbackJob = viewModelScope.launch {
            delay(FEEDBACK_MILLIS)
            _uiState.update { it.copy(commandFeedback = null) }
        }
    }

    companion object {
        private const val FEEDBACK_MILLIS = 2_500L
    }
}
