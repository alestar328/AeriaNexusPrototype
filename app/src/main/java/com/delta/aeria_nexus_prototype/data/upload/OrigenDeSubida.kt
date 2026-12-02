package com.delta.aeria_nexus_prototype.data.upload

import java.io.IOException
import java.net.MalformedURLException
import java.net.URISyntaxException
import java.net.URL

/**
 * El token de subida solo puede ir al origen de `base_url` (upload-protocol.md §3.1):
 * mismo esquema, host y puerto efectivo, y sin usuario ni contraseña en la URL.
 *
 * No se usa `URL.equals()`: puede consultar el DNS y dar por iguales dos hosts
 * distintos que comparten IP.
 */
object OrigenDeSubida {

    /**
     * [destino], relativo o absoluto, resuelto contra [base]. Null si no es del mismo
     * origen o si alguna de las dos URL no se puede interpretar sin dudas.
     */
    fun resolver(base: String, destino: String): URL? {
        val urlBase = leer(null, base) ?: return null
        val url = leer(urlBase, destino) ?: return null
        val mismoOrigen = url.protocol == urlBase.protocol &&
            url.host.equals(urlBase.host, ignoreCase = true) &&
            puertoDe(url) == puertoDe(urlBase)
        return url.takeIf { mismoOrigen }
    }

    private fun leer(contexto: URL?, texto: String): URL? {
        // Cada cliente interpreta a su manera las barras invertidas y los espacios: el
        // host que se comprueba podria no ser el host al que se conecta.
        if (texto.isBlank() || texto.any { it == '\\' || it.isWhitespace() || it.isISOControl() }) return null
        return try {
            URL(contexto, texto).takeIf(::sirve)
        } catch (_: MalformedURLException) {
            null
        } catch (_: URISyntaxException) {
            null
        }
    }

    private fun sirve(url: URL): Boolean =
        (url.protocol == "https" || url.protocol == "http") &&
            url.host.isNotEmpty() &&
            !url.authority.contains('@') &&
            // Segunda lectura, mas estricta: las dos tienen que ver el mismo host.
            url.toURI().host == url.host

    private fun puertoDe(url: URL): Int = if (url.port == -1) url.defaultPort else url.port
}

/** El mensaje no lleva la URL rechazada: acaba en el log y en el registro de subida. */
class OrigenAjenoException : IOException("la URL de subida no es del servidor configurado")
