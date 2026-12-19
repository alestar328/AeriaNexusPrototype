package com.delta.aeria_nexus_prototype.feature.bodycampin

import com.delta.aeria_nexus_prototype.R
import com.delta.aeria_nexus_prototype.ui.textos.tx
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.delta.aeria_nexus_prototype.data.identity.IamClient
import com.delta.aeria_nexus_prototype.data.identity.IamException
import com.delta.aeria_nexus_prototype.data.identity.PinDeBodycam
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Los dos pasos (PIN y repetir PIN), el envio y el final. */
enum class PasoPinBodycam { NUEVO, CONFIRMAR, ENVIANDO, HECHO }

data class BodycamPinUiState(
    val paso: PasoPinBodycam = PasoPinBodycam.NUEVO,
    val digitos: String = "",
    val error: String? = null,
    val resultado: PinDeBodycam? = null,
)

/**
 * PIN de bodycam (transport.md §4.6): el que teclea el agente, con su placa, para entrar
 * en la W1 sin telefono. Lo guarda Nexus con hash, asi que se manda a `PUT iam/me/bodycam-pin`;
 * la debilidad la decide Nexus (400 `weak_pin`) y aqui solo se ensena su motivo.
 * El PIN solo vive en este ViewModel mientras dura el cambio.
 */
class BodycamPinViewModel(private val iam: IamClient) : ViewModel() {

    private val _uiState = MutableStateFlow(BodycamPinUiState())
    val uiState: StateFlow<BodycamPinUiState> = _uiState.asStateFlow()

    private var pinNuevo: String? = null

    fun escribirDigito(digito: Char) {
        val estado = _uiState.value
        if (estado.paso == PasoPinBodycam.ENVIANDO || estado.paso == PasoPinBodycam.HECHO) return
        if (estado.digitos.length >= LONGITUD) return

        val escrito = estado.digitos + digito
        _uiState.update { it.copy(digitos = escrito, error = null) }
        if (escrito.length == LONGITUD) completar(escrito)
    }

    fun borrarDigito() {
        if (_uiState.value.paso == PasoPinBodycam.ENVIANDO) return
        _uiState.update { it.copy(digitos = it.digitos.dropLast(1), error = null) }
    }

    private fun completar(escrito: String) {
        when (_uiState.value.paso) {
            PasoPinBodycam.NUEVO -> {
                pinNuevo = escrito
                _uiState.value = BodycamPinUiState(paso = PasoPinBodycam.CONFIRMAR)
            }
            PasoPinBodycam.CONFIRMAR ->
                if (escrito == pinNuevo) {
                    enviar(escrito)
                } else {
                    volverAEmpezar(tx(R.string.the_pins_do_not_match_try_again))
                }
            else -> Unit
        }
    }

    private fun enviar(pin: String) {
        _uiState.update { it.copy(paso = PasoPinBodycam.ENVIANDO) }
        viewModelScope.launch {
            try {
                val resultado = withContext(Dispatchers.IO) { iam.fijarPinDeBodycam(pin) }
                pinNuevo = null
                _uiState.value = BodycamPinUiState(paso = PasoPinBodycam.HECHO, resultado = resultado)
            } catch (e: IamException) {
                val motivo = if (e.codigo == PinDeBodycam.CODIGO_PIN_DEBIL) e.detalle ?: tx(R.string.this_pin_is_too_easy_to_guess) else e.message
                volverAEmpezar(motivo ?: tx(R.string.aeriaone_did_not_answer_try_again))
            }
        }
    }

    private fun volverAEmpezar(error: String) {
        pinNuevo = null
        _uiState.value = BodycamPinUiState(paso = PasoPinBodycam.NUEVO, error = error)
    }

    private companion object {
        const val LONGITUD = 6
    }
}
