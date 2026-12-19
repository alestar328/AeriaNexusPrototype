package com.delta.aeria_nexus_prototype.feature.bodycam

import com.delta.aeria_nexus_prototype.R
import androidx.compose.ui.res.stringResource
import com.delta.aeria_nexus_prototype.data.AccionDeSubida
import com.delta.aeria_nexus_prototype.data.ListaDeSubidas
import com.delta.aeria_nexus_prototype.data.OrdenDeSubida
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.update

/**
 * Confirmacion de las ordenes sobre subidas. Todas la piden: cancelar aparta evidencia,
 * y devolver a la cola sube lo que el agente habia decidido no subir.
 *
 * Recibe la lista y la orden que estaban en pantalla al tocar, no las de ese instante:
 * la conexion puede haber cambiado antes de que la pantalla se vuelva a pintar.
 */
internal class ConfirmacionDeSubidas(
    private val uiState: MutableStateFlow<SubidasUiState>,
    private val enviar: (OrdenDeSubida) -> Unit,
) {

    /** Si la lista es de otra conexion, o ya no hay, la pregunta abierta se cierra. */
    fun alCambiarLista(lista: ListaDeSubidas?) = uiState.update { estado ->
        estado.copy(
            lista = lista,
            cargando = estado.cargando && lista == null,
            confirmando = estado.confirmando?.takeIf { it.conexion === lista?.conexion },
        )
    }

    fun pedir(lista: ListaDeSubidas, incidente: String, accion: AccionDeSubida) {
        val orden = OrdenDeSubida(lista.conexion, incidente, accion)
        uiState.update { estado ->
            if (estado.lista?.conexion === orden.conexion) estado.copy(confirmando = orden) else estado
        }
    }

    fun cerrar() = uiState.update { it.copy(confirmando = null) }

    /** Envia [orden] una sola vez, y solo si sigue siendo la que se esta preguntando. */
    fun confirmar(orden: OrdenDeSubida) {
        val anterior = uiState.getAndUpdate { estado ->
            if (estado.confirmando === orden) estado.copy(confirmando = null) else estado
        }
        if (anterior.confirmando === orden) enviar(orden)
    }
}
