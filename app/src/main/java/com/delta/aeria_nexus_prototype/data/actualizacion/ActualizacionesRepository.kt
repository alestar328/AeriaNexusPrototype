package com.delta.aeria_nexus_prototype.data.actualizacion

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import com.delta.aeria_nexus_prototype.data.AppContainer
import com.delta.aeria_nexus_prototype.data.red.ConexionBackend
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.security.MessageDigest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

private const val TAG = "Actualizaciones"

/** En que punto esta la actualizacion anunciada. */
sealed interface EstadoDeActualizacion {
    data object Ninguna : EstadoDeActualizacion
    data object Disponible : EstadoDeActualizacion
    data class Descargando(val porcentaje: Int) : EstadoDeActualizacion
    /** Android espera a que el agente confirme en su propia pantalla. */
    data object Instalando : EstadoDeActualizacion
    /** Falta activar «Instalar apps desconocidas» para AeriaNexus. */
    data object FaltaPermiso : EstadoDeActualizacion
    data class Fallida(val detalle: String) : EstadoDeActualizacion
}

/**
 * Actualizaciones centralizadas de la app (app-updates.md, TOR 128). Nexus anuncia la version
 * en la respuesta del latido; el agente decide cuando instalar, nunca con algo en marcha
 * ([ocupado]). Antes de instalar se comprueba el fichero (§3) y Android pide confirmacion:
 * el telefono no es device owner, no hay instalacion silenciosa.
 */
class ActualizacionesRepository(
    private val context: Context,
    val ocupado: StateFlow<Boolean>,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _anuncio = MutableStateFlow<AnuncioDeActualizacion?>(null)
    val anuncio: StateFlow<AnuncioDeActualizacion?> = _anuncio.asStateFlow()

    private val _estado = MutableStateFlow<EstadoDeActualizacion>(EstadoDeActualizacion.Ninguna)
    val estado: StateFlow<EstadoDeActualizacion> = _estado.asStateFlow()

    // Versiones que el agente aplazo: no se le vuelven a ofrecer en esta ejecucion.
    private val aplazadas = mutableSetOf<String>()

    // Resultado para el siguiente latido; se borra cuando el backend lo recibe.
    @Volatile private var pendienteDeContar: ResultadoDeActualizacion? = null
    private var trabajo: Job? = null

    /** Lo que trajo el latido. Sin anuncio, no hay nada que ofrecer. */
    fun alLatir(nuevo: AnuncioDeActualizacion?) {
        if (_estado.value is EstadoDeActualizacion.Descargando || _estado.value == EstadoDeActualizacion.Instalando) return
        if (nuevo == null || nuevo.releaseId in aplazadas || nuevo.versionCode <= instalada().versionCode) {
            _anuncio.value = null
            _estado.value = EstadoDeActualizacion.Ninguna
            return
        }
        if (nuevo.releaseId != _anuncio.value?.releaseId) _estado.value = EstadoDeActualizacion.Disponible
        _anuncio.value = nuevo
    }

    fun resultadoParaElLatido(): ResultadoDeActualizacion? = pendienteDeContar

    fun resultadoContado(resultado: ResultadoDeActualizacion) {
        if (pendienteDeContar == resultado) pendienteDeContar = null
    }

    /** El agente lo deja para luego: se cuenta como `deferred` y no se le insiste. */
    fun aplazar() {
        val anuncio = _anuncio.value ?: return
        aplazadas += anuncio.releaseId
        pendienteDeContar = ResultadoDeActualizacion(anuncio.releaseId, ResultadoDeActualizacion.APLAZADA, "later")
        _anuncio.value = null
        _estado.value = EstadoDeActualizacion.Ninguna
    }

    /** Descarga, comprueba e instala. Android pedira confirmacion al agente. */
    fun instalar() {
        val anuncio = _anuncio.value ?: return
        if (ocupado.value || trabajo?.isActive == true) return
        if (!context.packageManager.canRequestPackageInstalls()) {
            _estado.value = EstadoDeActualizacion.FaltaPermiso
            return
        }
        trabajo = scope.launch { descargarEInstalar(anuncio) }
    }

    /** Ajustes de Android donde se activa «Instalar apps desconocidas» para esta app. */
    fun intentDelPermiso(): Intent =
        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    private fun descargarEInstalar(anuncio: AnuncioDeActualizacion) {
        val fichero = File(File(context.cacheDir, "actualizacion").apply { mkdirs() }, "${anuncio.releaseId}.apk")
        try {
            _estado.value = EstadoDeActualizacion.Descargando(0)
            val sha256 = descargar(anuncio, fichero)
            val fallo = ActualizacionDeLaApp.comprobar(sha256, anuncio, leerApk(fichero), instalada())
            if (fallo != null) {
                fallar(anuncio, fallo.detalle, fichero)
                return
            }
            _estado.value = EstadoDeActualizacion.Instalando
            entregarAlInstalador(fichero)
        } catch (e: IOException) {
            // Una url caducada da 403: se espera al siguiente anuncio, que trae otra.
            fallar(anuncio, "download", fichero)
        } catch (e: Exception) {
            Log.e(TAG, "la instalacion no pudo empezar", e)
            fallar(anuncio, "session", fichero)
        }
    }

    private fun descargar(anuncio: AnuncioDeActualizacion, destino: File): String {
        val conexion = ConexionBackend.abrir(anuncio.url)
        try {
            conexion.connectTimeout = TIMEOUT_MILLIS
            conexion.readTimeout = TIMEOUT_MILLIS
            if (conexion.responseCode != HttpURLConnection.HTTP_OK) throw IOException("HTTP ${conexion.responseCode}")
            val resumen = MessageDigest.getInstance("SHA-256")
            var leidos = 0L
            conexion.inputStream.use { entrada ->
                destino.outputStream().use { salida ->
                    val bufer = ByteArray(64 * 1024)
                    while (true) {
                        val n = entrada.read(bufer)
                        if (n < 0) break
                        salida.write(bufer, 0, n)
                        resumen.update(bufer, 0, n)
                        leidos += n
                        if (anuncio.tamanoBytes > 0) {
                            _estado.value = EstadoDeActualizacion.Descargando((leidos * 100 / anuncio.tamanoBytes).toInt().coerceIn(0, 100))
                        }
                    }
                }
            }
            return resumen.digest().joinToString("") { "%02x".format(it) }
        } finally {
            conexion.disconnect()
        }
    }

    private fun entregarAlInstalador(fichero: File) {
        val instalador = context.packageManager.packageInstaller
        val parametros = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
            .apply { setAppPackageName(context.packageName) }
        val id = instalador.createSession(parametros)
        instalador.openSession(id).use { sesion ->
            sesion.openWrite("aerianexus.apk", 0, fichero.length()).use { salida ->
                fichero.inputStream().use { it.copyTo(salida) }
                sesion.fsync(salida)
            }
            val alTerminar = PendingIntent.getBroadcast(
                context,
                id,
                Intent(context, ResultadoDeInstalacionReceiver::class.java).setPackage(context.packageName),
                // Mutable: el instalador rellena el estado y la pantalla de confirmacion.
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
            )
            sesion.commit(alTerminar.intentSender)
        }
    }

    /** Respuesta del instalador. Si lo instala, Android reinicia la app y esto no llega. */
    internal fun alTerminarInstalacion(estado: Int, mensaje: String?) {
        val anuncio = _anuncio.value ?: return
        borrarDescargas()
        if (estado == PackageInstaller.STATUS_SUCCESS) return
        // Si el agente dice que no en la pantalla de Android, es un aplazamiento (como en la W1).
        val rechazada = estado == PackageInstaller.STATUS_FAILURE_ABORTED
        val detalle = if (rechazada) "declined" else mensaje?.take(120) ?: "install_failed:$estado"
        Log.w(TAG, "instalacion no hecha: $detalle")
        pendienteDeContar = ResultadoDeActualizacion(
            anuncio.releaseId,
            if (rechazada) ResultadoDeActualizacion.APLAZADA else ResultadoDeActualizacion.FALLIDA,
            detalle,
        )
        _estado.value = EstadoDeActualizacion.Fallida(detalle)
    }

    private fun fallar(anuncio: AnuncioDeActualizacion, detalle: String, fichero: File) {
        Log.w(TAG, "actualizacion ${anuncio.versionName} no instalada: $detalle")
        fichero.delete()
        pendienteDeContar = ResultadoDeActualizacion(anuncio.releaseId, ResultadoDeActualizacion.FALLIDA, detalle)
        _estado.value = EstadoDeActualizacion.Fallida(detalle)
    }

    private fun borrarDescargas() {
        File(context.cacheDir, "actualizacion").listFiles()?.forEach { it.delete() }
    }

    private fun leerApk(fichero: File): DatosDelPaquete? {
        val info = context.packageManager.getPackageArchiveInfo(fichero.path, banderasDeFirma()) ?: return null
        // Sin esto, en algunas versiones el APK de un fichero no trae su firma.
        info.applicationInfo?.let {
            it.sourceDir = fichero.path
            it.publicSourceDir = fichero.path
        }
        return datosDe(info)
    }

    private fun instalada(): DatosDelPaquete =
        datosDe(context.packageManager.getPackageInfo(context.packageName, banderasDeFirma()))

    private fun banderasDeFirma(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) PackageManager.GET_SIGNING_CERTIFICATES
        else @Suppress("DEPRECATION") PackageManager.GET_SIGNATURES

    private fun datosDe(info: PackageInfo): DatosDelPaquete {
        val firmas = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.signingInfo?.apkContentsSigners
        } else {
            @Suppress("DEPRECATION") info.signatures
        }
        val huella = firmas?.firstOrNull()?.toByteArray()
            ?.let { MessageDigest.getInstance("SHA-256").digest(it).joinToString(":") { b -> "%02X".format(b) } }
            .orEmpty()
        val version = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) info.longVersionCode
        else @Suppress("DEPRECATION") info.versionCode.toLong()
        return DatosDelPaquete(info.packageName, version, huella)
    }

    /** versionCode instalado, para `app_version_code` del latido. */
    fun versionInstalada(): Long = instalada().versionCode

    /** versionName instalado, para `app_version` del latido. */
    fun nombreDeVersionInstalada(): String? =
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull()

    private companion object {
        const val TIMEOUT_MILLIS = 30_000
    }
}

/** El instalador de Android avisa aqui: pide confirmacion al agente o da el resultado. */
class ResultadoDeInstalacionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val estado = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        if (estado == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            val confirmar = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
            } else {
                @Suppress("DEPRECATION") intent.getParcelableExtra(Intent.EXTRA_INTENT)
            }
            confirmar?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)?.let(context::startActivity)
            return
        }
        AppContainer.actualizaciones.alTerminarInstalacion(estado, intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE))
    }
}
