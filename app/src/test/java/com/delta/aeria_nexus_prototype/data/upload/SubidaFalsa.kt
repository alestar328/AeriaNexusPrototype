package com.delta.aeria_nexus_prototype.data.upload

import android.content.Context
import android.content.ContextWrapper
import com.delta.aeria_nexus_prototype.data.identity.AlmacenDeInvitacion
import com.delta.aeria_nexus_prototype.data.identity.SesionBackend
import com.delta.aeria_nexus_prototype.data.identity.SesionEmitida
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.ProtocolException
import java.net.URL

/** Una peticion que ha llegado a abrir conexion, con lo que se habria enviado. */
class Peticion(val url: URL) {
    var metodo = "GET"
    var token: String? = null
    var sigueRedirecciones = true
    val cuerpo = ByteArrayOutputStream()
}

class Respuesta(val codigo: Int, val cabeceras: Map<String, String> = emptyMap(), val texto: String = "{}")

/** Clases reales de subida sobre una carpeta temporal y con conexiones falsas. */
class SubidaFalsa(private val carpeta: File) {

    val peticiones = mutableListOf<Peticion>()
    var responder: (Peticion) -> Respuesta = { error("peticion inesperada: ${it.metodo} ${it.url}") }
    var admitePatch = true

    val contexto: Context = object : ContextWrapper(null) {
        override fun getExternalFilesDir(type: String?): File = carpeta
        override fun getFilesDir(): File = carpeta
        override fun getNoBackupFilesDir(): File = carpeta
    }
    val sesion = SesionBackend().apply {
        guardar(SesionEmitida(token = "tok-1", caducaEnMillis = System.currentTimeMillis() + 3_600_000))
    }
    val config = UploadConfig(contexto, sesion, AlmacenDeInvitacion(contexto))
    val sesiones = UploadSessions(contexto)
    val uploader = ChunkedUploader(config, sesiones, abrirConexion = ::abrir, dormir = {})

    fun ponerBase(url: String) = File(carpeta, "upload.conf").writeText("base_url=$url\n")

    private fun abrir(url: URL): HttpURLConnection {
        val peticion = Peticion(url)
        peticiones += peticion
        return Conexion(peticion)
    }

    private inner class Conexion(private val peticion: Peticion) : HttpURLConnection(peticion.url) {

        private val respuesta by lazy {
            peticion.token = getRequestProperty("Authorization")
            peticion.sigueRedirecciones = instanceFollowRedirects
            getRequestProperty("X-HTTP-Method-Override")?.let { peticion.metodo = "$it por POST" }
            responder(peticion)
        }

        override fun setRequestMethod(metodo: String) {
            if (metodo == "PATCH" && !admitePatch) {
                // La app abandona esta conexion sin usarla y abre otra con POST.
                peticiones -= peticion
                throw ProtocolException("PATCH")
            }
            peticion.metodo = metodo
        }

        override fun getOutputStream(): OutputStream = peticion.cuerpo
        override fun getResponseCode(): Int = respuesta.codigo
        override fun getHeaderField(nombre: String?): String? = respuesta.cabeceras[nombre]
        override fun getInputStream(): InputStream = respuesta.texto.byteInputStream()
        override fun getErrorStream(): InputStream = respuesta.texto.byteInputStream()
        override fun connect() = Unit
        override fun disconnect() = Unit
        override fun usingProxy() = false
    }
}
