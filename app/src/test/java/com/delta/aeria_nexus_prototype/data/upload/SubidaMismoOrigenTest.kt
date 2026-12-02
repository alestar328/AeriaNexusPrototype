package com.delta.aeria_nexus_prototype.data.upload

import com.delta.aeria_nexus_prototype.data.local.IncidentDao
import java.io.File
import java.lang.reflect.Proxy
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SubidaMismoOrigenTest {

    @get:Rule
    val temporal = TemporaryFolder()

    private lateinit var falsa: SubidaFalsa
    private lateinit var fichero: File

    @Before
    fun preparar() {
        falsa = SubidaFalsa(temporal.root)
        falsa.ponerBase(BASE)
        fichero = temporal.newFile("pieza.fev").apply { writeText(CONTENIDO) }
        falsa.responder = ::servidorNormal
    }

    private fun subir() = falsa.uploader.upload(fichero, HUELLA, emptyMap())

    private fun hosts() = falsa.peticiones.map { it.url.host }.toSet()

    private fun hechas() = falsa.peticiones.map { "${it.url.host} ${it.metodo}" }

    private fun servidorNormal(peticion: Peticion): Respuesta = when {
        peticion.url.path.endsWith("/status") -> Respuesta(200, texto = """{"verified":true}""")
        peticion.metodo == "POST" -> Respuesta(201, mapOf("Location" to "/files/nueva"))
        peticion.metodo == "HEAD" -> Respuesta(200, mapOf("Upload-Offset" to "0"))
        else -> Respuesta(204, mapOf("Upload-Offset" to CONTENIDO.length.toString()))
    }

    /** Responde con normalidad y pasa a otro servidor tras la primera peticion [metodo]. */
    private fun cambiarBaseTras(metodo: String) {
        falsa.responder = { peticion ->
            if (peticion.url.host == "nexus.test" && peticion.metodo == metodo) falsa.ponerBase(BASE_NUEVA)
            servidorNormal(peticion)
        }
    }

    @Test
    fun `con una Location relativa la subida normal no cambia`() {
        val resultado = subir()

        assertTrue(resultado.delivered)
        assertEquals(true, resultado.verified)
        assertEquals(listOf("nexus.test POST", "nexus.test PATCH", "nexus.test GET"), hechas())
        assertTrue(falsa.peticiones.all { it.token == "Bearer tok-1" && !it.sigueRedirecciones })
        assertEquals(CONTENIDO, falsa.peticiones[1].cuerpo.toString())
    }

    @Test
    fun `una sesion guardada del mismo origen se reanuda`() {
        falsa.sesiones.remember(HUELLA, "${BASE}vieja", fichero.length())

        assertTrue(subir().delivered)
        assertEquals(listOf("nexus.test HEAD", "nexus.test PATCH", "nexus.test GET"), hechas())
        assertEquals("/files/vieja", falsa.peticiones.first().url.path)
    }

    @Test
    fun `una Location de otro origen termina el intento sin guardar nada`() {
        falsa.responder = { Respuesta(201, mapOf("Location" to "$AJENO/files/x")) }

        val resultado = subir()

        assertFalse(resultado.delivered)
        assertNull(resultado.sessionUrl)
        assertFalse(resultado.error.orEmpty().contains("otro.test"))
        assertEquals(listOf("nexus.test POST"), hechas())
        assertNull(falsa.sesiones.urlFor(HUELLA, fichero.length()))
        assertEquals("tok-1", falsa.config.token())
    }

    @Test
    fun `una sesion guardada de otro origen se cambia por una nueva`() {
        falsa.sesiones.remember(HUELLA, "$AJENO/files/x", fichero.length())

        assertTrue(subir().delivered)
        assertEquals(listOf("nexus.test POST", "nexus.test PATCH", "nexus.test GET"), hechas())
    }

    @Test
    fun `si base_url cambia antes del PATCH no se mandan datos al anterior`() {
        cambiarBaseTras("POST")

        assertTrue(subir().delivered)
        assertEquals(
            listOf("nexus.test POST", "nuevo.test POST", "nuevo.test PATCH", "nuevo.test GET"),
            hechas(),
        )
    }

    @Test
    fun `lo mismo con el POST que sustituye al PATCH`() {
        falsa.admitePatch = false
        cambiarBaseTras("POST")

        assertTrue(subir().delivered)
        assertEquals(
            listOf("nexus.test POST", "nuevo.test POST", "nuevo.test PATCH por POST", "nuevo.test GET"),
            hechas(),
        )
    }

    @Test
    fun `si cambia tras el HEAD no se manda el PATCH al anterior`() {
        falsa.sesiones.remember(HUELLA, "${BASE}vieja", fichero.length())
        cambiarBaseTras("HEAD")

        assertTrue(subir().delivered)
        assertEquals(
            listOf("nexus.test HEAD", "nuevo.test POST", "nuevo.test PATCH", "nuevo.test GET"),
            hechas(),
        )
    }

    @Test
    fun `si cambia antes de un HEAD de reintento no se pregunta al anterior`() {
        falsa.responder = { peticion ->
            if (peticion.url.host == "nexus.test" && peticion.metodo == "PATCH") {
                falsa.ponerBase(BASE_NUEVA)
                Respuesta(500)
            } else {
                servidorNormal(peticion)
            }
        }

        assertTrue(subir().delivered)
        assertEquals(
            listOf("nexus.test POST", "nexus.test PATCH", "nuevo.test POST", "nuevo.test PATCH", "nuevo.test GET"),
            hechas(),
        )
    }

    @Test
    fun `un status rechazado por el origen no cuenta como entrega`() {
        // Tras el PATCH el servidor anterior tiene todos los bytes y solo falta /status.
        falsa.responder = { peticion ->
            if (peticion.metodo == "PATCH") falsa.ponerBase(BASE_NUEVA)
            if (peticion.url.host == "nuevo.test") {
                Respuesta(201, mapOf("Location" to "$AJENO/x"))
            } else {
                servidorNormal(peticion)
            }
        }

        assertFalse(subir().delivered)
        assertEquals(listOf("nexus.test POST", "nexus.test PATCH", "nuevo.test POST"), hechas())
        assertEquals("tok-1", falsa.config.token())
    }

    @Test
    fun `si base_url no para de cambiar la subida se rinde`() {
        var vuelta = 0
        falsa.responder = { peticion ->
            vuelta++
            // AssertionError y no Exception: la subida se la tragaria como un fallo de red.
            if (vuelta > 10) throw AssertionError("la subida esta en bucle")
            falsa.ponerBase("https://nexus$vuelta.test/files/")
            servidorNormal(peticion)
        }

        assertFalse(subir().delivered)
        assertEquals(2, falsa.peticiones.size)
    }

    @Test
    fun `una redireccion no se sigue`() {
        falsa.responder = { Respuesta(307, mapOf("Location" to "$AJENO/files/")) }

        assertFalse(subir().delivered)
        assertEquals(setOf("nexus.test"), hosts())
        assertTrue(falsa.peticiones.none { it.sigueRedirecciones })
    }

    @Test
    fun `una base con usuario y contrasena no abre ninguna conexion`() {
        falsa.ponerBase("https://u:p@nexus.test/files/")

        assertFalse(subir().delivered)
        assertTrue(falsa.peticiones.isEmpty())
    }

    @Test
    fun `status de otro origen lanza en vez de devolver un estado vacio`() {
        assertThrows(OrigenAjenoException::class.java) { falsa.uploader.status("$AJENO/files/x") }
        assertTrue(falsa.peticiones.isEmpty())
    }

    /** Procesa un proxy ya entregado sin recibo; el servidor daria uno que deja borrarlo. */
    private fun procesarProxyEntregado(sesion: String): Pair<File, File> {
        val proxy = File(temporal.newFolder("proxies"), "video_proxy.mp4.fev").apply { writeText("proxy") }
        val registro = File(proxy.path + ".upload.json")
        registro.writeText(JSONObject().put("delivered", true).put("session_url", sesion).toString())
        falsa.responder = {
            Respuesta(200, texto = """{"verified":true,"receipt":{"status":"accepted","sha256_received":"$HUELLA"}}""")
        }
        val dao = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(IncidentDao::class.java)) { _, _, _ ->
            error("el proxy no toca la base de datos")
        } as IncidentDao
        val evidencias = EvidenceUploader(
            falsa.contexto, falsa.config, falsa.sesiones, dao, agenteActual = { null }, uploader = falsa.uploader,
        )
        runBlocking { evidencias.deliverProxy(proxy, HUELLA) }
        return proxy to registro
    }

    @Test
    fun `con session_url de otro origen se conservan el proxy y su registro`() {
        val (proxy, registro) = procesarProxyEntregado("$AJENO/files/x")

        assertTrue(falsa.peticiones.isEmpty())
        assertTrue(proxy.isFile)
        val guardado = JSONObject(registro.readText())
        assertTrue(guardado.getBoolean("delivered"))
        assertEquals("$AJENO/files/x", guardado.getString("session_url"))
        assertFalse(guardado.has("server_receipt"))
    }

    @Test
    fun `con session_url del mismo origen se recupera el recibo y se borra el proxy`() {
        val (proxy, _) = procesarProxyEntregado("${BASE}x")

        assertEquals(listOf("nexus.test GET"), hechas())
        assertFalse(proxy.exists())
    }

    private companion object {
        const val BASE = "https://nexus.test/files/"
        const val BASE_NUEVA = "https://nuevo.test/files/"
        const val AJENO = "https://otro.test"
        const val HUELLA = "abc123"
        const val CONTENIDO = "datos cifrados"
    }
}
