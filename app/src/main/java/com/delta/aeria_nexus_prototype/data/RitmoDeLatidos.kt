package com.delta.aeria_nexus_prototype.data

import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Cuando toca cada latido de presencia (presence.md): uno en cuanto hay token, otro en
 * cuanto llega la primera posicion, si el primero salio sin ella, y despues cada
 * intervalo. Los dos primeros existen para que el agente salga pronto en el Live Map.
 *
 * Es un solo bucle, asi que los latidos van siempre de uno en uno. Un latido fallido
 * no adelanta el siguiente: solo lo adelanta la primera posicion, y una sola vez.
 *
 * [latir] devuelve los milisegundos hasta el siguiente, o null para no cambiarlos.
 */
internal suspend fun llevarRitmoDeLatidos(
    intervaloInicialMillis: Long,
    esperarToken: suspend () -> Unit,
    hayPosicion: () -> Boolean,
    esperarPosicion: suspend () -> Unit,
    latir: suspend () -> Long?,
) {
    var intervalo = intervaloInicialMillis
    var faltaPosicion = true
    esperarToken()
    while (true) {
        // Se mira antes de latir: si la posicion llega con el latido ya en marcha, aun
        // falta por mandar y sale justo detras.
        if (hayPosicion()) faltaPosicion = false
        intervalo = latir() ?: intervalo
        if (faltaPosicion) {
            withTimeoutOrNull(intervalo) { esperarPosicion() }
        } else {
            delay(intervalo)
        }
    }
}
