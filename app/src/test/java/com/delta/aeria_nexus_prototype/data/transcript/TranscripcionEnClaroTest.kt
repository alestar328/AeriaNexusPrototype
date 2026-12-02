package com.delta.aeria_nexus_prototype.data.transcript

import java.io.File
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class TranscripcionEnClaroTest {

    @get:Rule
    val temporal = TemporaryFolder()

    private val enClaro = TranscripcionEnClaro()

    @Test
    fun `la limpieza solo borra los part de su carpeta`() = runBlocking {
        val huerfano = temporal.newFile("bodycam_BWC-7D6F_INC_000032.transcript.json.part")
        val cifrada = temporal.newFile("bodycam_BWC-7D6F_INC_000032.transcript.json.fev")
        val enOtraCarpeta = File(temporal.newFolder("otra"), "otro.part").apply { writeText("x") }

        enClaro.limpiar(temporal.root)

        assertFalse(huerfano.exists())
        assertTrue(cifrada.exists())
        assertTrue(enOtraCarpeta.exists())
    }

    @Test
    fun `la limpieza sin carpeta no falla`() = runBlocking {
        enClaro.limpiar(File(temporal.root, "no_existe"))
    }

    @Test
    fun `la limpieza espera y no borra el part que se esta cifrando`() = runBlocking {
        val huerfano = temporal.newFile("viejo.part")
        val cifrando = CompletableDeferred<File>()
        val seguir = CompletableDeferred<Unit>()
        var leido = ""
        val escritura = launch {
            enClaro.usar(temporal.root, "nuevo", "texto") { claro ->
                cifrando.complete(claro)
                seguir.await()
                leido = claro.readText()
            }
        }
        val enUso = cifrando.await()

        val limpieza = launch { enClaro.limpiar(temporal.root) }
        delay(50)
        assertTrue(enUso.exists())
        assertTrue(limpieza.isActive)

        seguir.complete(Unit)
        escritura.join()
        limpieza.join()
        assertEquals("texto", leido)
        assertFalse(enUso.exists())
        assertFalse(huerfano.exists())
    }

    @Test
    fun `si el cifrado falla el part tampoco se queda`() = runBlocking {
        val resultado = runCatching {
            enClaro.usar(temporal.root, "nuevo", "texto") { throw IOException("sin espacio") }
        }

        assertTrue(resultado.isFailure)
        assertFalse(File(temporal.root, "nuevo.part").exists())
    }
}
