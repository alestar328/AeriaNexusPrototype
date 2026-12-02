package com.delta.aeria_nexus_prototype.data

import com.delta.aeria_nexus_prototype.data.identity.CanalCifrado
import java.io.IOException
import java.io.OutputStream
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Una conexion Bluetooth concreta con una camara. Se compara por identidad (`===`):
 * reconectar con la misma camara es otra conexion. Hace falta porque los incidentes se
 * repiten de una camara a otra: un INC_000032 lo tienen todas.
 */
class ConexionBodycam(private val nombre: String) {

    /** `BWC-7D6F`, del primer STATUS de esta conexion. Dos camaras pueden llamarse igual. */
    @Volatile var unidad: String? = null

    val camara: String get() = unidad?.let { "$nombre ($it)" } ?: nombre
}

/** La lista de subidas y la conexion por la que llego. */
class ListaDeSubidas(val conexion: ConexionBodycam, val subidas: List<SubidaDeEvidencia>)

enum class AccionDeSubida(val comando: String) {
    CANCELAR("UPLOAD_CANCEL"),
    REANUDAR("UPLOAD_RESUME"),
}

/** Lo que el agente pide sobre una fila. Solo vale en la conexion de su lista. */
class OrdenDeSubida(
    val conexion: ConexionBodycam,
    val incidente: String,
    val accion: AccionDeSubida,
) {
    /** Se fija al preguntar: el texto que se confirma no cambia con el dialogo abierto. */
    val camara: String = conexion.camara

    val comando: String get() = "${accion.comando}:$incidente"
}

/**
 * La lista de la conexion en curso, o null si aun no ha llegado. Null no es una lista
 * vacia: la camara puede tener evidencia y no haber contestado todavia.
 */
internal class SubidasDeLaConexion {

    private val _lista = MutableStateFlow<ListaDeSubidas?>(null)
    val lista: StateFlow<ListaDeSubidas?> = _lista.asStateFlow()

    private var conexion: ConexionBodycam? = null

    @Synchronized
    fun empezar(nueva: ConexionBodycam) {
        conexion = nueva
        _lista.value = null
    }

    @Synchronized
    fun terminar() {
        conexion = null
        _lista.value = null
    }

    /** Un cambio de progreso de una fila; false si llega de otra conexion. */
    @Synchronized
    fun actualizar(de: ConexionBodycam, progreso: ProgresoDeSubida): Boolean {
        if (de !== conexion) return false
        val actual = _lista.value ?: return true
        val subidas = actual.subidas.map { if (it.id == progreso.incidente) LineasDeSubida.aplicar(it, progreso) else it }
        _lista.value = ListaDeSubidas(actual.conexion, subidas)
        return true
    }

    /** Una respuesta tardia de una conexion anterior se descarta. */
    @Synchronized
    fun recibir(nueva: ListaDeSubidas) {
        if (nueva.conexion === conexion) _lista.value = nueva
    }
}

/** Un comando. Con [conexion], solo puede escribirse en ella. */
internal class ComandoDeBodycam(val texto: String, val conexion: ConexionBodycam? = null)

/**
 * Lo que se escribe en el enlace. La salida, el canal cifrado, la conexion y los
 * comandos en espera cambian bajo el mismo cerrojo que cada escritura: asi una orden no
 * puede comprobarse con una camara y escribirse en otra.
 */
internal class SalidaDeBodycam(private val estaEmparejando: () -> Boolean) {

    // Propio de la escritura: no es el cerrojo que coordina connect y disconnect.
    private val cerrojo = Any()

    private var salida: OutputStream? = null
    private var conexion: ConexionBodycam? = null

    /**
     * Comandos que llegaron mientras se emparejaba. No pueden salir en claro justo
     * antes de que el canal se cifre (la camara ya los rechazaria), asi que esperan
     * al resultado y salen despues por el canal que toque. STATUS no se guarda: el
     * poll manda otro enseguida.
     */
    private val enEspera = mutableListOf<ComandoDeBodycam>()

    /**
     * Canal cifrado con la camara (workflow 31 v2). Con el puesto, todo lo que se
     * manda va cifrado y una linea en claro de la camara se descarta. Null sin
     * emparejamiento, o con una camara que no lo completa (modo transicion: se
     * sigue hablando en claro, como antes).
     */
    @Volatile var canal: CanalCifrado? = null
        private set

    fun abrir(nuevaSalida: OutputStream, nuevaConexion: ConexionBodycam) = synchronized(cerrojo) {
        salida = nuevaSalida
        conexion = nuevaConexion
    }

    fun cifrarCon(nuevoCanal: CanalCifrado?) = synchronized(cerrojo) { canal = nuevoCanal }

    fun cerrar() {
        val anterior = synchronized(cerrojo) {
            canal = null
            enEspera.clear()
            conexion = null
            salida.also { salida = null }
        }
        try { anterior?.close() } catch (_: IOException) {}
    }

    @Throws(IOException::class)
    fun escribir(comando: ComandoDeBodycam) {
        // Un solo escritor a la vez: sin esto, comandos concurrentes
        // podrian entrelazar sus bytes dentro de la misma linea. Con el
        // canal cifrado, ademas, el contador del IV tiene que avanzar en el
        // mismo orden en que salen los bytes: se cifra aqui dentro.
        synchronized(cerrojo) {
            if (comando.conexion != null && comando.conexion !== conexion) return
            val activo = canal
            if (activo == null && estaEmparejando() && !comando.texto.startsWith("AUTH_")) {
                if (comando.texto != "STATUS") enEspera += comando
                return
            }
            val linea = activo?.cifrar(comando.texto) ?: comando.texto
            salida?.write("$linea\n".toByteArray(Charsets.UTF_8))
            salida?.flush()
        }
    }

    /** Vacia la espera. Cada comando conserva su conexion, que se comprueba al escribirlo. */
    fun sacarEnEspera(): List<ComandoDeBodycam> =
        synchronized(cerrojo) { enEspera.toList().also { enEspera.clear() } }
}
