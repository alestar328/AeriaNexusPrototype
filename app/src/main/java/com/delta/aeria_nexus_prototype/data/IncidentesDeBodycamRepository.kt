package com.delta.aeria_nexus_prototype.data

import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

/** La posicion del telefono para la ficha: texto y coordenadas. */
data class UbicacionDeLaFicha(val texto: String, val latitud: Double, val longitud: Double)

/**
 * Incidentes que la bodycam del agente subio a Nexus. Viven en el servidor, no en Room:
 * el video nunca paso por el telefono. La lista se guarda en memoria y se pide al abrir.
 */
class IncidentesDeBodycamRepository(
    private val backend: AnotacionesBackend,
    private val ubicacion: LocationRepository,
) {

    private val _lista = MutableStateFlow<List<IncidenteDeBodycam>>(emptyList())
    val lista: StateFlow<List<IncidenteDeBodycam>> = _lista.asStateFlow()

    // True si la ultima consulta no tuvo respuesta: la lista que se ve puede ser vieja.
    private val _sinRespuesta = MutableStateFlow(false)
    val sinRespuesta: StateFlow<Boolean> = _sinRespuesta.asStateFlow()

    suspend fun refrescar() {
        val nueva = withContext(Dispatchers.IO) { backend.listar() }
        if (nueva != null) _lista.value = nueva
        _sinRespuesta.value = nueva == null
    }

    fun buscar(id: String): IncidenteDeBodycam? = _lista.value.find { it.id == id }

    suspend fun ficheros(id: String): List<FicheroDeEvidencia>? =
        withContext(Dispatchers.IO) { backend.ficheros(id) }

    suspend fun anotacionActual(id: String): Anotacion? =
        withContext(Dispatchers.IO) { backend.anotacionActual(id) }

    suspend fun anotar(id: String, annotationId: String, anotacion: Anotacion): ResultadoDeAnotar {
        val resultado = withContext(Dispatchers.IO) { backend.anotar(id, annotationId, anotacion) }
        if (resultado == ResultadoDeAnotar.GUARDADA) refrescar()
        return resultado
    }

    /** Null sin permiso o sin fix. Sin direccion se usan las coordenadas, como en OPS. */
    suspend fun ubicacionActual(): UbicacionDeLaFicha? {
        val posicion = ubicacion.posicionActual() ?: return null
        val texto = ubicacion.direccionDe(posicion)
            ?: String.format(Locale.US, "%.5f, %.5f", posicion.latitude, posicion.longitude)
        return UbicacionDeLaFicha(texto, posicion.latitude, posicion.longitude)
    }
}
