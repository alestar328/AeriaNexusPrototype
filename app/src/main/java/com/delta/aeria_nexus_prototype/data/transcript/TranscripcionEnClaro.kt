package com.delta.aeria_nexus_prototype.data.transcript

import java.io.File
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * El `.part` en claro que existe mientras se cifra una transcripcion de la bodycam. Si
 * la app muere en ese momento se queda en el telefono, y [limpiar] lo borra al arrancar.
 *
 * Las dos operaciones comparten cerrojo: la limpieza puede coincidir con la llegada de
 * una transcripcion y no debe borrar la que se esta cifrando.
 */
internal class TranscripcionEnClaro {

    private val cerrojo = Mutex()

    /** Escribe [texto] en claro, lo pasa a [cifrar] y lo borra siempre, tambien si falla. */
    suspend fun <T> usar(carpeta: File, nombre: String, texto: String, cifrar: suspend (File) -> T): T =
        cerrojo.withLock {
            val claro = File(carpeta, nombre + EXTENSION)
            try {
                claro.writeText(texto, Charsets.UTF_8)
                cifrar(claro)
            } finally {
                claro.delete()
            }
        }

    suspend fun limpiar(carpeta: File) {
        cerrojo.withLock {
            carpeta.listFiles { fichero -> fichero.isFile && fichero.name.endsWith(EXTENSION) }
                ?.forEach { it.delete() }
        }
    }

    private companion object {
        const val EXTENSION = ".part"
    }
}
