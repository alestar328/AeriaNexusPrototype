package com.delta.aeria_nexus_prototype.data.upload

import android.util.Base64
import android.util.Log
import com.delta.aeria_nexus_prototype.data.red.ConexionBackend
import org.json.JSONObject
import java.io.File
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.ProtocolException
import java.net.URL

private const val TAG = "FalconChunk"

/**
 * Subida de evidencia por bloques, reanudable.
 *
 * **Port del `ChunkedUploader` de BodyCamServer**, validado en la unidad el 2026-08-26.
 * El transporte es idéntico a propósito: las dos apps hablan el mismo protocolo contra el
 * mismo servidor, igual que ya comparten el formato del `.fev`. El contrato está en
 * `docs/UPLOAD-PROTOCOL.md` del repo de la bodycam — tus 1.0.0 core + Creation más una
 * extensión propia de verificación. Si aquí y allí divergen, el servidor deja de poder
 * tratar la evidencia igual venga de donde venga.
 *
 * ── Cuatro operaciones ────────────────────────────────────────────────────────
 *
 *   crear      POST base/          → 201 + Location: URL de la sesión
 *   preguntar  HEAD sesión         → 200 + Upload-Offset: por dónde va el servidor
 *   mandar     PATCH sesión        → 204 + Upload-Offset: nuevo punto de reanudación
 *   verificar  GET sesión/status   → 200 + JSON con complete/verified y el recibo firmado
 *
 * La verificación no es decorativa: el `.fev` viaja cifrado, así que el hash es lo **único**
 * que el servidor puede comprobar sin tener ninguna clave.
 *
 * ── Dos decisiones de transporte ──────────────────────────────────────────────
 *
 * 1. Cada PATCH lleva **`Content-Length` real** (`setFixedLengthStreamingMode`), no
 *    `Transfer-Encoding: chunked` con `Expect: 100-continue`, que es la combinación que
 *    rompen proxies y WAF en redes corporativas.
 * 2. El cuerpo se lee del fichero con `RandomAccessFile.seek` y un buffer pequeño, nunca
 *    cargando el bloque entero en memoria.
 *
 * Todos los métodos son **bloqueantes**: quien llame debe estar ya en `Dispatchers.IO`.
 * Lo garantiza [EvidenceUploader], que es el único llamante.
 */
class ChunkedUploader(
    private val config: UploadConfig,
    private val sessions: UploadSessions,
    // Los tests pasan una conexion falsa y no esperan entre reintentos.
    private val abrirConexion: (URL) -> HttpURLConnection = ConexionBackend::abrir,
    private val dormir: (Long) -> Unit = Thread::sleep,
) {

    /**
     * Resultado de un intento completo de subida.
     *
     * [verified] es tri-estado a propósito: `true` el servidor confirmó el hash, `false` lo
     * contradijo —eso es un incidente de integridad, no un fallo de red— y `null` no se
     * pronunció, que es lo que hará un backend que aún no implemente la verificación.
     *
     * [receipt] es el recibo firmado por el servidor (receipt-schema.md), o null si no
     * llegó. Es lo único que autoriza a borrar una copia local, no [verified].
     */
    data class Outcome(
        val delivered: Boolean,
        val verified: Boolean?,
        val sessionUrl: String?,
        val bytesSent: Long,
        val error: String? = null,
        val receipt: JSONObject? = null,
    )

    /** Lo que contesta `GET sesión/status`: la verificación y el recibo, si los hay. */
    data class Status(val verified: Boolean?, val receipt: JSONObject?)

    /**
     * Sube [file] y no vuelve hasta entregarlo o agotar los reintentos.
     *
     * [fingerprint] identifica el **contenido** (SHA-256 del ciphertext), no la ruta.
     */
    fun upload(
        file: File,
        fingerprint: String,
        metadata: Map<String, String>,
        onProgress: (sent: Long, total: Long) -> Unit = { _, _ -> },
    ): Outcome {
        if (!file.isFile) return Outcome(false, null, null, 0, "no existe ${file.name}")
        if (!config.enabled()) return Outcome(false, null, null, 0, "subida no configurada")
        if (config.token() == null) return Outcome(false, null, null, 0, SIN_SESION)

        val base = config.baseUrl()
        if (OrigenDeSubida.resolver(base, base) == null) {
            return Outcome(false, null, null, 0, "la base_url de subida no es valida")
        }

        val total = file.length()
        val chunk = config.chunkBytes()
        var url = sessions.urlFor(fingerprint, total)
        // null = no sabemos por dónde va el servidor y hay que preguntárselo. Se invalida
        // ante cualquier fallo, que es cuando deja de ser fiable.
        var offset: Long? = null
        var sent = 0L
        var failures = 0
        var cambiosDeOrigen = 0

        Log.d(TAG, "subiendo ${file.name} (${total / 1024} KB) — ${config.describe()}" +
            if (url != null) " — reanudando sesión existente" else "")

        while (failures < MAX_CONSECUTIVE_FAILURES) {
            // La sesion puede cerrarse o ser rechazada a mitad de subida: sin token no
            // tiene sentido gastar los reintentos, se retoma al abrir la siguiente.
            if (config.token() == null) return Outcome(false, null, url, sent, SIN_SESION)
            try {
                if (url == null) {
                    url = create(total, metadata)
                        ?: throw UploadException("el servidor no devolvió Location")
                    sessions.remember(fingerprint, url, total)
                    offset = 0L
                    Log.d(TAG, "sesión abierta: $url")
                }

                // Se pregunta al empezar y después de cada fallo, no antes de cada bloque:
                // tras un corte a mitad de PATCH el servidor pudo quedarse con una parte
                // que nunca llegó a responderse, y ahí su offset es la única verdad.
                val at = offset ?: head(url).also { offset = it }
                if (at < 0) {
                    Log.w(TAG, "la sesión ya no existe en el servidor — se abre otra")
                    sessions.forget(fingerprint)
                    url = null
                    offset = null
                    failures++
                    sleep(failures)
                    continue
                }

                if (at >= total) {
                    val status = status(url)
                    sessions.forget(fingerprint)
                    Log.d(TAG, "${file.name} entregado — verificación: ${describe(status.verified)}" +
                        ", recibo: ${status.receipt?.optString("status") ?: "ninguno"}")
                    return Outcome(true, status.verified, url, sent, receipt = status.receipt)
                }

                val end = minOf(at + chunk, total)
                offset = patch(url, file, at, end - at)
                sent += end - at
                failures = 0
                sessions.touch(fingerprint)
                onProgress(offset ?: end, total)
            } catch (e: LocationAjenaException) {
                // Sin reintentos ahora: cada POST abriria otra sesion en el servidor.
                // Sale en la siguiente reanudacion.
                return Outcome(false, null, null, sent, e.message)
            } catch (e: OrigenAjenoException) {
                // base_url ha cambiado con la subida en marcha: se empieza en el nuevo.
                // El tope es aparte porque failures se reinicia con cada bloque.
                Log.w(TAG, "${file.name}: ${e.message} — se descarta la sesión")
                sessions.forget(fingerprint)
                url = null
                offset = null
                cambiosDeOrigen++
                if (cambiosDeOrigen >= MAX_CAMBIOS_DE_ORIGEN) {
                    return Outcome(false, null, null, sent, e.message)
                }
            } catch (e: OffsetConflict) {
                // 409: el servidor está en otro sitio. No hay que esperar —basta con adoptar
                // su offset—, pero cuenta como fallo: si ese offset no avanza, esto sería un
                // bucle infinito.
                offset = e.serverOffset.takeIf { it >= 0 }
                failures++
                Log.w(TAG, "conflicto de offset, el servidor va por ${e.serverOffset}")
            } catch (e: Exception) {
                offset = null
                failures++
                Log.w(TAG, "fallo $failures/$MAX_CONSECUTIVE_FAILURES en ${file.name}: ${e.message}")
                if (failures >= MAX_CONSECUTIVE_FAILURES) {
                    return Outcome(false, null, url, sent, e.message)
                }
                sleep(failures)
            }
        }
        return Outcome(false, null, url, sent, "reintentos agotados")
    }

    // ── Las cuatro operaciones ────────────────────────────────────────────────

    /** POST base/ → 201 con la URL de la sesión en `Location`. */
    private fun create(length: Long, metadata: Map<String, String>): String? {
        val base = config.baseUrl()
        val conn = open(base, "POST").apply {
            setRequestProperty("Upload-Length", length.toString())
            setRequestProperty("Upload-Metadata", encodeMetadata(metadata))
            setFixedLengthStreamingMode(0)
            doOutput = true
        }
        return try {
            conn.outputStream.close()
            val code = conn.responseCode
            if (code != 201) {
                config.avisarSiRechazo(conn, code)
                throw UploadException("create devolvió $code ${errorBody(conn)}")
            }
            val location = conn.getHeaderField("Location")
                ?: throw UploadException("create sin cabecera Location")
            // Puede ser relativa o absoluta, pero siempre del origen de la base.
            OrigenDeSubida.resolver(base, location)?.toString() ?: throw LocationAjenaException()
        } finally {
            conn.disconnect()
        }
    }

    /** HEAD sesión → offset del servidor, o -1 si la sesión ya no existe. */
    private fun head(url: String): Long {
        val conn = open(url, "HEAD")
        return try {
            when (val code = conn.responseCode) {
                200, 204 -> conn.getHeaderField("Upload-Offset")?.toLongOrNull()
                    ?: throw UploadException("HEAD sin Upload-Offset")
                404, 410 -> -1L
                else -> {
                    config.avisarSiRechazo(conn, code)
                    throw UploadException("HEAD devolvió $code")
                }
            }
        } finally {
            conn.disconnect()
        }
    }

    /**
     * PATCH sesión → manda [length] bytes de [file] desde [offset]; devuelve el nuevo
     * offset del servidor.
     *
     * El `HttpURLConnection` de Android admite PATCH (va sobre OkHttp). El fallback a POST
     * con `X-HTTP-Method-Override` cubre los proxies que filtran verbos poco comunes.
     */
    private fun patch(url: String, file: File, offset: Long, length: Long): Long {
        val conn = try {
            open(url, "PATCH")
        } catch (_: ProtocolException) {
            open(url, "POST").apply {
                setRequestProperty("X-HTTP-Method-Override", "PATCH")
            }
        }.apply {
            setRequestProperty("Upload-Offset", offset.toString())
            setRequestProperty("Content-Type", OFFSET_CONTENT_TYPE)
            setFixedLengthStreamingMode(length)
            doOutput = true
        }

        return try {
            RandomAccessFile(file, "r").use { raf ->
                raf.seek(offset)
                conn.outputStream.use { out ->
                    val buf = ByteArray(IO_BUFFER)
                    var remaining = length
                    while (remaining > 0) {
                        val read = raf.read(buf, 0, minOf(buf.size.toLong(), remaining).toInt())
                        if (read <= 0) throw UploadException("el fichero se acabó antes de tiempo")
                        out.write(buf, 0, read)
                        remaining -= read
                    }
                }
            }

            when (val code = conn.responseCode) {
                // El Upload-Offset de la respuesta es el nuevo punto de reanudación. Si el
                // servidor no lo manda —el spec lo exige, pero no cuesta nada ser tolerante—
                // se asume que aceptó el bloque entero.
                204, 200 -> conn.getHeaderField("Upload-Offset")?.toLongOrNull()
                    ?: (offset + length)
                409 -> throw OffsetConflict(
                    conn.getHeaderField("Upload-Offset")?.toLongOrNull() ?: -1L
                )
                else -> {
                    config.avisarSiRechazo(conn, code)
                    throw UploadException("PATCH devolvió $code ${errorBody(conn)}")
                }
            }
        } finally {
            conn.disconnect()
        }
    }

    /**
     * GET sesión/status → ¿el servidor confirma el hash, y con qué recibo?
     *
     * Extensión propia, no forma parte de tus. Sin respuesta útil devuelve todo a null:
     * un backend que solo hable tus estándar sigue funcionando, solo que sin confirmación
     * de integridad y sin recibo, y entonces no se borra nada.
     *
     * Pública porque el recibo puede no llegar con la subida (red, servidor antiguo) y
     * hay que volver a pedirlo más tarde con la URL guardada.
     *
     * Con una URL de otro origen lanza [OrigenAjenoException], y no un [Status] vacío:
     * un Status vacío en plena subida cuenta como entregado.
     */
    fun status(url: String): Status {
        val conn = open("$url/status", "GET")
        return try {
            val code = conn.responseCode
            if (code != 200) {
                config.avisarSiRechazo(conn, code)
                Log.w(TAG, "el servidor no implementa /status ($code)")
                return Status(null, null)
            }
            val json = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
            Status(
                verified = if (json.isNull("verified")) null else json.getBoolean("verified"),
                receipt = json.optJSONObject("receipt"),
            )
        } catch (e: Exception) {
            Log.w(TAG, "no se pudo leer el estado de la subida: ${e.message}")
            Status(null, null)
        } finally {
            conn.disconnect()
        }
    }

    // ── Internos ──────────────────────────────────────────────────────────────

    /**
     * Toda petición de subida pasa por aquí. El origen se comprueba antes de abrir la
     * conexión: a otro servidor no llegan ni el token ni los datos.
     */
    private fun open(url: String, method: String): HttpURLConnection {
        val destino = OrigenDeSubida.resolver(config.baseUrl(), url) ?: throw OrigenAjenoException()
        return abrirConexion(destino).apply {
            requestMethod = method
            useCaches = false
            instanceFollowRedirects = false
            connectTimeout = CONNECT_TIMEOUT
            readTimeout = READ_TIMEOUT
            setRequestProperty("Tus-Resumable", TUS_VERSION)
            // Si la sesion se cierra a mitad de subida el token desaparece, el backend
            // contesta 401 y la subida se retoma en la sesion siguiente.
            setRequestProperty("Authorization", "Bearer ${config.token().orEmpty()}")
        }
    }

    /** `Upload-Metadata: clave <valor en base64>, clave <valor en base64>` */
    private fun encodeMetadata(metadata: Map<String, String>): String =
        metadata.entries.joinToString(",") { (key, value) ->
            "$key ${Base64.encodeToString(value.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)}"
        }

    private fun errorBody(conn: HttpURLConnection): String = try {
        conn.errorStream?.bufferedReader()?.use { it.readText() }?.take(200).orEmpty()
    } catch (_: Exception) { "" }

    private fun sleep(failures: Int) {
        val wait = BACKOFF_MILLIS[minOf(failures - 1, BACKOFF_MILLIS.lastIndex).coerceAtLeast(0)]
        try {
            dormir(wait)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }
    }

    private fun describe(verified: Boolean?): String = when (verified) {
        true -> "hash confirmado"
        false -> "HASH NO COINCIDE"
        null -> "el servidor no verifica"
    }

    private class UploadException(message: String) : Exception(message)

    private class LocationAjenaException :
        Exception("el servidor devolvió una sesión de otro origen")

    private class OffsetConflict(val serverOffset: Long) :
        Exception("el servidor va por $serverOffset")

    private companion object {
        /** Lectura de fichero a socket. Nada que ver con el tamaño del bloque. */
        const val IO_BUFFER = 64 * 1024

        /** Fallos consecutivos tolerados. El contador se reinicia con cada avance. */
        const val MAX_CONSECUTIVE_FAILURES = 6

        /** Veces que se puede descartar la sesión por un cambio de base_url en una subida. */
        const val MAX_CAMBIOS_DE_ORIGEN = 2

        /** Espera entre reintentos; el último valor se repite. */
        val BACKOFF_MILLIS = longArrayOf(1_000, 2_000, 4_000, 8_000, 15_000, 30_000)

        const val CONNECT_TIMEOUT = 15_000
        const val READ_TIMEOUT = 120_000

        const val SIN_SESION = "sin sesion con AeriaOne: se sube al abrirla"

        const val TUS_VERSION = "1.0.0"
        const val OFFSET_CONTENT_TYPE = "application/offset+octet-stream"
    }
}
