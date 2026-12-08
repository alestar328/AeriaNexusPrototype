package com.delta.aeria_nexus_prototype.data

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.os.Build
import android.os.SystemClock
import android.util.Log
import androidx.core.content.ContextCompat
import com.delta.aeria_nexus_prototype.BodycamService
import java.io.BufferedInputStream
import java.io.BufferedReader
import java.io.IOException
import java.io.InputStreamReader
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import com.delta.aeria_nexus_prototype.data.audit.TipoEvento
import com.delta.aeria_nexus_prototype.data.identity.BindingActivo
import com.delta.aeria_nexus_prototype.data.identity.BindingPeriferico
import com.delta.aeria_nexus_prototype.data.identity.ClaveEnKeystore
import com.delta.aeria_nexus_prototype.data.identity.IamClient
import com.delta.aeria_nexus_prototype.data.identity.CanalCifrado
import com.delta.aeria_nexus_prototype.data.identity.EmparejamientoDelTelefono
import com.delta.aeria_nexus_prototype.data.identity.IamException
import com.delta.aeria_nexus_prototype.data.identity.OficialRotulado
import com.delta.aeria_nexus_prototype.data.identity.ResultadoEmparejamiento
import com.delta.aeria_nexus_prototype.data.identity.SesionBackend
import com.delta.aeria_nexus_prototype.data.red.HttpEnRedLocal
import java.util.Base64
import org.json.JSONArray
import org.json.JSONObject

/** Estado de la conexion Bluetooth con la bodycam. */
enum class BodycamState { DISCONNECTED, CONNECTING, CONNECTED, ERROR }

/**
 * Una evidencia de la bodycam y como va su subida a Nexus.
 *
 * [pendiente] no se deduce aqui: lo manda la propia bodycam, que es quien sabe si
 * un incidente sigue en su cola de reintentos. Es lo unico sobre lo que tiene
 * sentido ofrecer un boton de cancelar.
 */
data class SubidaDeEvidencia(
    val id: String,
    val entregada: Boolean,
    val cancelada: Boolean,
    val pendiente: Boolean,
    /** `none`, `working`, `ready` o `failed` (TRANSCRIPT-FORMAT.md §7 de BodyCamServer). */
    val transcripcion: String = "none",
    /** Como va la subida (§5.3 y §5.4); null si la camara no lo sabe. */
    val progreso: ProgresoDeSubida? = null,
)

/**
 * Si sabemos con QUIEN estamos hablando (workflow 31).
 *
 * Estar conectado y estar autenticado son dos cosas distintas, y hasta hoy la app
 * solo distinguia la primera. El canal es un RFCOMM sin cifrado con un UUID que
 * esta publicado en nuestra propia documentacion: conectar no prueba nada.
 */
enum class EnlaceAutenticado {
    /** Sin enlace, o enlace recien abierto y todavia sin intentar el intercambio. */
    DESCONOCIDO,

    /** Intercambio en curso. */
    COMPROBANDO,

    /** La bodycam demostro su identidad y nosotros la nuestra ante ella. */
    SI,

    /**
     * El intercambio no se pudo completar: firmware sin el workflow 31, o este
     * telefono sin ancla de confianza para perifericos. No es que mienta: es que
     * todavia no hay con que comprobarlo.
     */
    NO_SOPORTADO,

    /** El intercambio se completo y algo no cuadro. Este enlace NO es de fiar. */
    RECHAZADO,
}

/**
 * Conexion y control de la bodycam W1 por Bluetooth RFCOMM (fase 4 del port
 * de Falcon One). El telefono es el cliente; la bodycam corre BodyCamServer,
 * que escucha con el UUID custom de Falcon.
 *
 * El protocolo es texto delimitado por saltos de linea (ver
 * docs/bodycam-contexto.md): comandos como STATUS o PING reciben respuesta,
 * y los botones fisicos de la bodycam llegan como notificaciones BTN_*.
 *
 * El enlace BT con la W1 sufre micro-cortes (atenuacion corporal, WiFi 2.4 GHz
 * del livestream compartiendo radio). Por eso la conexion es un DESEO
 * persistente: mientras el usuario la quiera, un unico bucle reintenta con
 * backoff, un watchdog descarta enlaces muertos que no llegan a fallar la
 * escritura, y BodycamService mantiene el proceso vivo en segundo plano.
 */
class BodycamRepository(
    private val context: Context,
    private val sesionBackend: SesionBackend,
    private val ajustesSos: AjustesSos,
) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private var socket: BluetoothSocket? = null

    private val _enlaceAutenticado = MutableStateFlow(EnlaceAutenticado.DESCONOCIDO)
    val enlaceAutenticado: StateFlow<EnlaceAutenticado> = _enlaceAutenticado.asStateFlow()

    private val _motivoDelEnlace = MutableStateFlow<String?>(null)
    val motivoDelEnlace: StateFlow<String?> = _motivoDelEnlace.asStateFlow()

    /**
     * AeriaOne tiene esta camara en cuarentena (credential-lifecycle.md §3): no la deja
     * atar ni le da token de Agora. La unidad no puede contarselo al agente; lo ensena
     * el telefono. Se vuelve a saber en cada conexion.
     */
    private val _camaraEnCuarentena = MutableStateFlow(false)
    val camaraEnCuarentena: StateFlow<Boolean> = _camaraEnCuarentena.asStateFlow()

    /** Atadura agente-camara en vigor (workflow 33). Null si la camara no sirve a nadie. */
    private val _binding = MutableStateFlow<BindingActivo?>(null)
    val binding: StateFlow<BindingActivo?> = _binding.asStateFlow()

    /** Intercambio en curso, si lo hay. Vive lo que dure una conexion. */
    private var emparejamiento: EmparejamientoDelTelefono? = null
    private var inicioDelEmparejamientoMillis = 0L

    private val salida = SalidaDeBodycam(estaEmparejando = { emparejamiento != null })

    /** Declaracion enviada a la camara mientras se espera su BIND_OK. */
    private var pendienteDeAtar: BindingPeriferico.Declaracion? = null

    // Coordina connect/disconnect con el ciclo de vida del bucle de conexion.
    private val lock = Any()

    // True mientras el usuario quiera el enlace; el bucle reintenta hasta
    // que vuelva a false (desconexion manual) o el Bluetooth no este.
    @Volatile private var linkWanted = false
    private var connectionJob: Job? = null

    // Ultimo dato recibido; el watchdog cierra el socket si se queda viejo.
    @Volatile private var lastRxMillis = 0L

    private val _state = MutableStateFlow(BodycamState.DISCONNECTED)
    val state: StateFlow<BodycamState> = _state.asStateFlow()

    val isConnected: Boolean get() = _state.value == BodycamState.CONNECTED

    /** True con el enlace vivo. Lo vigila la radio: con la camara conectada suena ella. */
    val conectada: StateFlow<Boolean> = _state
        .map { it == BodycamState.CONNECTED }
        .stateIn(scope, SharingStarted.Eagerly, false)

    // Aqui y no antes: los collectors corren en otro hilo y leen flows declarados
    // arriba; lanzados antes de su declaracion los encuentran a null y la app cae.
    init {
        prestarToken()
        prestarAccesoAgora()
        pasarTonoSos()
        registrarAtaduraEnBackend()
    }

    // La MAC no es secreta (la W1 la anuncia a cualquiera que busque), por eso
    // basta con preferencias en claro.
    private val prefs = context.getSharedPreferences(FICHERO_PREFS, Context.MODE_PRIVATE)

    private val _bodycamElegida = MutableStateFlow(leerBodycamElegida())
    val bodycamElegida: StateFlow<DispositivoCercano?> = _bodycamElegida.asStateFlow()

    // Bateria de la bodycam (no la del telefono), del campo battery del STATUS.
    private val _batteryPercent = MutableStateFlow(0)
    val batteryPercent: StateFlow<Int> = _batteryPercent.asStateFlow()

    // Grabacion local y livestream de la bodycam. Las respuestas OK:* y los
    // botones fisicos BTN_* adelantan el valor al instante; el STATUS de cada
    // 5 segundos es la fuente de verdad que corrige cualquier desvio.
    private val _isRecording = MutableStateFlow(false)
    val isRecording: StateFlow<Boolean> = _isRecording.asStateFlow()

    // Segundos que le quedan a la post-grabacion de la W1 (TOR 91, transport.md §4.4): tras
    // parar sigue grabando 30 s con recording=false. Null fuera de ella. La sigue ReleGafas.
    private val _postGrabacionS = MutableStateFlow<Int?>(null)
    val postGrabacionS: StateFlow<Int?> = _postGrabacionS.asStateFlow()

    private val _isStreaming = MutableStateFlow(false)
    val isStreaming: StateFlow<Boolean> = _isStreaming.asStateFlow()

    // PTT: el agente abrio el microfono de la bodycam con el boton fisico F2. No
    // es un livestream — la bodycam entra en el canal de Agora solo con audio, sin
    // video, y por eso no dispara SOS. Este flag es para la interfaz: quien lleva
    // la voz es el canal de Agora, no el enlace Bluetooth.
    private val _isPttOn = MutableStateFlow(false)
    val isPttOn: StateFlow<Boolean> = _isPttOn.asStateFlow()

    // Visor remoto de foto: la bodycam mantiene su camara abierta y sirve
    // frames JPEG por HTTP mientras este flag sea true.
    private val _isPreviewing = MutableStateFlow(false)
    val isPreviewing: StateFlow<Boolean> = _isPreviewing.asStateFlow()

    // Direccion del servidor HTTP de la bodycam (visor y descarga de
    // grabaciones); llega en cada STATUS cuando la W1 tiene WiFi.
    @Volatile private var fileServerIp: String? = null
    @Volatile private var fileServerPort = DEFAULT_FILE_SERVER_PORT

    // Numero con el que la bodycam enlazada entra en el canal de Agora, del campo
    // stream_uid del STATUS. Cada unidad tiene el suyo: es lo que permite saber si
    // un SOS o un PTT del canal viene de la bodycam propia o de la de otro agente.
    // Null hasta el primer STATUS de la camara elegida.
    @Volatile var uidAgoraBodycam: Int? = null
        private set

    // Lineas BTN_* de los botones fisicos, para el flujo SOS de fases siguientes.
    private val _buttonEvents = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val buttonEvents: SharedFlow<String> = _buttonEvents.asSharedFlow()

    // Respuestas OK:/ERROR: a los comandos, para dar feedback puntual en la UI.
    private val _commandResponses = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val commandResponses: SharedFlow<String> = _commandResponses.asSharedFlow()

    // Lineas TRANSCRIPT_READY:, TRANSCRIPT: y TRANSCRIPT_ERROR: (TRANSCRIPT-FORMAT.md
    // §7). Las atiende TranscripcionesDeBodycam; una sola puede pesar decenas de KB.
    private val _lineasDeTranscripcion = MutableSharedFlow<String>(extraBufferCapacity = 16)

    // PREVIEW_TOKEN:<token>:<segundos> o PREVIEW_TOKEN_FAIL:<motivo>, ver pedirTokenDelVisor.
    private val _respuestasTokenVisor = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val lineasDeTranscripcion: SharedFlow<String> = _lineasDeTranscripcion.asSharedFlow()

    // LIVE_OK:, LIVE_FAIL: y LIVE_ENDED: del directo de supervision (live-view.md §5).
    // Las atiende DirectoDeSupervision.
    private val _lineasDeDirecto = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val lineasDeDirecto: SharedFlow<String> = _lineasDeDirecto.asSharedFlow()

    /**
     * Unidad conectada (`BWC-896E`), del campo unit_id del STATUS. Null si la camara
     * aun no lo manda: sin ella, un INC_000032 no distingue de que camara es.
     */
    @Volatile var unidadConectada: String? = null
        private set

    // Subidas de evidencia de la bodycam, de la respuesta UPLOADS: a UPLOAD_LIST.
    // No llega en el STATUS periodico a proposito: la lista puede tener decenas de
    // incidentes y no cambia sola cada 5 segundos, asi que se pide cuando se mira.
    private val subidasDeLaConexion = SubidasDeLaConexion()
    val subidas: StateFlow<ListaDeSubidas?> = subidasDeLaConexion.lista

    // Cada cambio de estado de una subida, con la unidad: alimenta los avisos (§5.4).
    private val _cambiosDeSubida = MutableSharedFlow<Pair<String, ProgresoDeSubida>>(extraBufferCapacity = 16)
    val cambiosDeSubida: SharedFlow<Pair<String, ProgresoDeSubida>> = _cambiosDeSubida.asSharedFlow()

    // Ultimo GPS de la camara (TOR linea 10). Se borra con el enlace y con un STATUS sin gps.
    @Volatile private var fixGps: FixDeBodycam? = null

    // Ultimo estado de la camara (TOR linea 110), con las mismas reglas que el GPS.
    @Volatile private var saludDeLaCamara: InformeDeSalud? = null
    @Volatile private var conexionEnCurso: ConexionBodycam? = null

    // Perfil de grabacion que pide Nexus en la respuesta del latido (TOR 1, presence.md
    // «Recording settings»): unidad y perfil. Se manda a la W1 con REC_PROFILE al quedar
    // atada y cada vez que cambie. [perfilEnviado] es lo ya mandado en esta conexion.
    @Volatile private var perfilPedido: Pair<String, String>? = null
    @Volatile private var perfilEnviado: String? = null

    // Uid de Agora de este telefono, para que la W1 no suene su PTT (PHONE_UID, TOR 186).
    @Volatile private var uidDelTelefono: Int? = null
    @Volatile private var uidEnviado: Int? = null

    // Login de la W1 (transport.md §4.5, TOR 124/150): ver LoginDeBodycam.
    private val _login = MutableStateFlow<EstadoDelLogin>(EstadoDelLogin.Ninguno)
    val login: StateFlow<EstadoDelLogin> = _login.asStateFlow()

    // Cuando dio el agente el PIN para conectar (reloj monotono). Una reconexion sola no lo trae.
    @Volatile private var pinDadoEnMillis = 0L

    // Ultima sesion abierta en una W1: camara (MAC), agente y hasta cuando. Con ella, volver a
    // conectar la misma camara no vuelve a pedir el PIN (la W1 contestara LOGIN_NOT_NEEDED).
    @Volatile private var sesionRecordada: Triple<String, String, Long>? = null

    // Camara y nonce del AUTH de esta conexion, guardados hasta que el login deje atar.
    @Volatile private var atarDespues: Pair<String, ByteArray>? = null
    @Volatile private var nonceDeLaConexion: Pair<String, ByteArray>? = null
    private var esperaDelLogin: Job? = null

    // UPLOAD_LIST pedido antes del BIND_OK: sale en cuanto llegue.
    @Volatile private var subidasPedidasSinAtar = false

    /** True si los permisos Bluetooth de runtime ya estan concedidos. */
    fun hasBluetoothPermission(): Boolean {
        // Antes de Android 12 el permiso BLUETOOTH es de instalacion, no de runtime.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        // CONNECT para el socket y SCAN para cancelDiscovery() antes de conectar.
        return BLUETOOTH_RUNTIME_PERMISSIONS.all { permiso ->
            ContextCompat.checkSelfPermission(context, permiso) ==
                PackageManager.PERMISSION_GRANTED
        }
    }

    /**
     * Activa el enlace con la bodycam: conecta ahora y reintenta solo ante
     * cualquier caida, hasta que se llame a [disconnect].
     */
    fun connect() {
        if (_bodycamElegida.value == null) {
            Log.w(TAG, "No hay bodycam elegida: primero hay que buscarla")
            return
        }
        if (!hasBluetoothPermission()) {
            _state.value = BodycamState.ERROR
            return
        }
        // Con el Bluetooth apagado se avisa de inmediato, sin bucle ni servicio.
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
        if (adapter == null || !adapter.isEnabled) {
            _state.value = BodycamState.ERROR
            return
        }
        BodycamService.start(context)
        synchronized(lock) {
            linkWanted = true
            if (connectionJob == null) {
                connectionJob = scope.launch { connectionLoop() }
            }
        }
    }

    /**
     * Guarda la bodycam con la que conectara este telefono a partir de ahora. Corta
     * el enlace actual: seguir hablando con la camara anterior confundiria al agente.
     */
    fun elegirBodycam(dispositivo: DispositivoCercano) {
        disconnect()
        prefs.edit()
            .putString(CLAVE_MAC, dispositivo.mac)
            .putString(CLAVE_NOMBRE, dispositivo.nombre)
            .apply()
        // El numero era de la camara anterior; el de la nueva llega en su STATUS.
        uidAgoraBodycam = null
        unidadConectada = null
        _bodycamElegida.value = dispositivo
    }

    private fun leerBodycamElegida(): DispositivoCercano? {
        val mac = prefs.getString(CLAVE_MAC, null) ?: return null
        val nombre = prefs.getString(CLAVE_NOMBRE, null) ?: mac
        return DispositivoCercano(nombre = nombre, mac = mac, pareceBodycam = true)
    }

    /** Desconexion manual: cierra el socket y detiene los reintentos. */
    fun disconnect() {
        synchronized(lock) { linkWanted = false }
        closeQuietly()
        BodycamService.stop(context)
        _state.value = BodycamState.DISCONNECTED
    }

    /**
     * Unico bucle de conexion: intenta, mantiene y reintenta el enlace
     * mientras [linkWanted] siga true. Solo existe una instancia a la vez.
     */
    @SuppressLint("MissingPermission")
    private suspend fun connectionLoop() {
        var intentosFallidos = 0
        while (true) {
            // Salida y limpieza del job bajo el mismo lock que usa connect(),
            // para que un connect() simultaneo no se quede sin bucle.
            val seguir = synchronized(lock) {
                if (!linkWanted) connectionJob = null
                linkWanted
            }
            if (!seguir) break

            val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
            if (adapter == null || !adapter.isEnabled) {
                // Sin adaptador o con el Bluetooth apagado no se reintenta:
                // el usuario debe encenderlo y volver a tocar el icono.
                synchronized(lock) {
                    linkWanted = false
                    connectionJob = null
                }
                BodycamService.stop(context)
                _state.value = BodycamState.ERROR
                return
            }

            // Se lee en cada intento: si el agente cambia de bodycam con el bucle
            // vivo, el siguiente intento ya va a la nueva.
            val elegida = _bodycamElegida.value
            if (elegida == null) {
                synchronized(lock) {
                    linkWanted = false
                    connectionJob = null
                }
                break
            }

            _state.value = BodycamState.CONNECTING
            val nuevoSocket = try {
                adapter.cancelDiscovery()
                createSocket(adapter.getRemoteDevice(elegida.mac))
                    .also { it.connect() }
            } catch (e: Exception) {
                Log.w(TAG, "Intento de conexion fallido: ${e.message}")
                null
            }
            if (nuevoSocket == null) {
                intentosFallidos++
                delay(reconnectDelayMillis(intentosFallidos))
                continue
            }

            // El nombre sale de la camara a la que se ha llamado: la elegida puede
            // haber cambiado mientras se conectaba.
            val conexion = ConexionBodycam(elegida.nombre)
            socket = nuevoSocket
            salida.abrir(nuevoSocket.outputStream, conexion)
            subidasDeLaConexion.empezar(conexion)
            conexionEnCurso = conexion
            perfilEnviado = null
            uidEnviado = null
            _login.value = EstadoDelLogin.Ninguno
            atarDespues = null
            nonceDeLaConexion = null
            lastRxMillis = System.currentTimeMillis()
            val abiertaEnMillis = SystemClock.elapsedRealtime()
            // Emparejar ANTES de anunciar CONNECTED: quien espera ese estado manda
            // enseguida UPLOAD_LIST o SOS_TONE, y sin emparejamiento en curso saldrian en
            // claro. Con el en marcha, esos comandos esperan al canal cifrado.
            iniciarEmparejamiento()
            _state.value = BodycamState.CONNECTED
            Log.i(TAG, "Bodycam conectada")

            // El poll de STATUS y el watchdog viven solo mientras dura esta
            // conexion; readUntilClosed bloquea hasta que el enlace se cae.
            val vigilantes = scope.launch {
                launch { statusPollLoop() }
                launch { watchdogLoop() }
            }
            readUntilClosed(nuevoSocket, conexion)
            vigilantes.cancel()
            // Se mira antes de cerrar, que deja el enlace en DESCONOCIDO. Una camara que
            // corta enseguida y sin autenticar (o un equipo falso) no se reintenta cada segundo.
            val fueEstable = _enlaceAutenticado.value == EnlaceAutenticado.SI ||
                SystemClock.elapsedRealtime() - abiertaEnMillis >= CONEXION_ESTABLE_MILLIS
            closeQuietly()
            intentosFallidos = if (fueEstable) 0 else intentosFallidos + 1

            if (linkWanted) {
                Log.i(TAG, "Enlace con la bodycam perdido, reintentando…")
                delay(if (fueEstable) RETRY_AFTER_DROP_MILLIS else reconnectDelayMillis(intentosFallidos))
            }
        }
        _state.value = BodycamState.DISCONNECTED
    }

    /**
     * Socket RFCOMM insecure con el UUID custom de Falcon (BodyCamServer
     * escucha sin cifrado de enlace). Si el SDP de la W1 no responde, se cae
     * al canal 1 por reflexion, igual que hacia la app Flutter original.
     */
    private fun createSocket(device: BluetoothDevice): BluetoothSocket =
        try {
            device.createInsecureRfcommSocketToServiceRecord(FALCON_UUID)
        } catch (e: Exception) {
            Log.w(TAG, "SDP fallido, probando canal 1: ${e.message}")
            device.javaClass
                .getMethod("createInsecureRfcommSocket", Int::class.javaPrimitiveType)
                .invoke(device, 1) as BluetoothSocket
        }

    /** Backoff de reconexion: rapido al principio, con techo de 10 segundos. */
    private fun reconnectDelayMillis(intento: Int): Long = when (intento) {
        1 -> 1_000L
        2 -> 2_000L
        3 -> 5_000L
        else -> 10_000L
    }

    /** Envia un comando del protocolo; el salto de linea se agrega aqui. */
    fun sendCommand(command: String) = enviar(ComandoDeBodycam(command))

    private fun enviar(comando: ComandoDeBodycam) {
        scope.launch { escribir(comando) }
    }

    private fun escribir(command: String) = escribir(ComandoDeBodycam(command))

    /**
     * Escribe [comando] en el hilo que llama. Cada sendCommand va en su propia
     * corrutina y no garantiza el orden; quien necesita que varias ordenes salgan
     * una detras de otra (ver [soltar]) usa esto directamente.
     */
    private fun escribir(comando: ComandoDeBodycam) {
        try {
            salida.escribir(comando)
        } catch (e: IOException) {
            // El cierre despierta a readUntilClosed y dispara el reintento.
            closeQuietly()
        }
    }

    /** Lee lineas del socket hasta que la conexion se pierda o se cierre. */
    private fun readUntilClosed(activeSocket: BluetoothSocket, conexion: ConexionBodycam) {
        try {
            val reader = BufferedReader(InputStreamReader(activeSocket.inputStream))
            var linea: String?
            while (reader.readLine().also { linea = it } != null) {
                lastRxMillis = System.currentTimeMillis()
                linea?.trim()?.takeIf { it.isNotEmpty() }?.let(::abrir)?.let { handleLine(it, conexion) }
            }
        } catch (e: IOException) {
            // Fin normal de la conexion: el bucle decide si reintenta.
        }
    }

    /**
     * La linea en claro, o null si se descarta.
     *
     * Con el canal cifrado, una linea en claro no la ha mandado la camara (ella ya
     * cifra todo) y se ignora; una trama que no descifra es manipulacion o un
     * contador desincronizado, y se corta el enlace para volver a emparejar.
     */
    private fun abrir(linea: String): String? {
        val activo = salida.canal
        if (activo == null) {
            if (linea.startsWith(CanalCifrado.PREFIJO)) Log.w(TAG, "Trama cifrada sin canal acordado: ignorada")
            return linea.takeUnless { it.startsWith(CanalCifrado.PREFIJO) }
        }
        if (!linea.startsWith(CanalCifrado.PREFIJO)) {
            Log.w(TAG, "Linea en claro con el canal cifrado: ignorada")
            return null
        }
        return activo.descifrar(linea) ?: run {
            Log.e(TAG, "Trama de la bodycam que no descifra: se corta el enlace")
            marcarEnlace(EnlaceAutenticado.RECHAZADO, "Trama cifrada manipulada o desincronizada")
            closeQuietly()
            null
        }
    }

    /** Pide STATUS cada 5 segundos; ademas de la bateria, sirve de keepalive. */
    private suspend fun statusPollLoop() {
        while (true) {
            sendCommand("STATUS")
            delay(STATUS_POLL_MILLIS)
        }
    }

    /**
     * Un enlace BT puede morir sin que la escritura falle (los bytes quedan en
     * el buffer). Si en [STALE_LINK_MILLIS] no llego ni una linea —el poll
     * garantiza al menos dos STATUS en ese lapso—, se fuerza el cierre para
     * que el bucle reconecte ya, sin esperar el timeout de supervision BT.
     */
    private suspend fun watchdogLoop() {
        while (true) {
            delay(WATCHDOG_CHECK_MILLIS)
            vigilarEmparejamiento()
            if (System.currentTimeMillis() - lastRxMillis > STALE_LINK_MILLIS) {
                Log.w(TAG, "Sin datos de la bodycam hace ${STALE_LINK_MILLIS / 1000} s: enlace muerto")
                closeQuietly()
                return
            }
        }
    }

    /**
     * Arranca el intercambio del workflow 31 en cuanto hay enlace.
     *
     * Se hace lo primero, antes del primer STATUS: cuanto mas tarde se autentique
     * el canal, mas comandos habran viajado por un enlace del que no sabemos nada.
     */
    private fun iniciarEmparejamiento() {
        _motivoDelEnlace.value = null
        val certificado = ClaveEnKeystore.terminal.certificado()
        if (certificado == null) {
            marcarEnlace(
                EnlaceAutenticado.NO_SOPORTADO,
                "Este telefono no esta dado de alta: no tiene certificado que presentar",
            )
            return
        }

        emparejamiento = EmparejamientoDelTelefono(
            deviceId = ClaveEnKeystore.terminal.commonNameDelCertificado() ?: "DESCONOCIDO",
            certificadoDelTelefono = certificado,
            firmar = { datos -> ClaveEnKeystore.terminal.firmarReto(datos) },
            anclasDePerifericos = AppContainer.enrollmentRepository.anclasDePerifericos(),
        )
        inicioDelEmparejamientoMillis = System.currentTimeMillis()
        _enlaceAutenticado.value = EnlaceAutenticado.COMPROBANDO
        sendCommand(emparejamiento!!.saludo())
    }

    /** Cada linea AUTH_* del intercambio, en el orden en que llegan. */
    private fun continuarEmparejamiento(linea: String) {
        val enCurso = emparejamiento ?: return
        if (linea.startsWith("AUTH_ID")) {
            val prueba = enCurso.responderA(linea)
            if (prueba == null) {
                marcarEnlace(EnlaceAutenticado.RECHAZADO, "La bodycam se identifico de forma ilegible")
                return
            }
            sendCommand(prueba)
            return
        }

        when (val resultado = enCurso.comprobar(linea)) {
            is ResultadoEmparejamiento.Autenticado -> {
                // El canal ANTES de marcar el enlace: marcarlo dispara prestarToken
                // en otra corrutina, y el token no puede salir en claro. Mismo
                // cerrojo que las escrituras, para que ninguna quede a medias.
                salida.cifrarCon(resultado.canal)
                // La unidad y su uid de Agora salen del certificado: el SOS de la W1 no
                // depende de que haya llegado antes un STATUS.
                AgoraRepository.uidDeBwc(resultado.bwcId)?.let { uidAgoraBodycam = it }
                if (unidadConectada == null) unidadConectada = resultado.bwcId
                marcarEnlace(EnlaceAutenticado.SI, "${resultado.bwcId} · ${resultado.sujeto} · canal cifrado")
                // El emparejamiento dice QUE camara es; la atadura dice A QUIEN
                // sirve. Son dos cosas distintas y esta es la segunda, que va
                // despues del login de la W1 (§4.5).
                nonceDeLaConexion = resultado.bwcId to resultado.nonceDeLaSesion
                atarDespues = resultado.bwcId to resultado.nonceDeLaSesion
                pedirLogin()
            }

            is ResultadoEmparejamiento.Rechazado ->
                marcarEnlace(EnlaceAutenticado.RECHAZADO, resultado.motivo)

            is ResultadoEmparejamiento.NoSoportado ->
                marcarEnlace(EnlaceAutenticado.NO_SOPORTADO, resultado.motivo)
        }
        emparejamiento = null
        soltarEnEspera()
    }

    /**
     * Lo que se guardo durante el emparejamiento sale ahora, por el canal cifrado. Si el
     * AUTH tardo o fallo NO sale en claro (revision del 1-dic, aprobada el 7-dic): ahi
     * puede haber un token o una clave, y la W1 con canal v2 lo rechazaria igual.
     */
    private fun soltarEnEspera() {
        val enEspera = salida.sacarEnEspera()
        if (salida.canal == null) {
            if (enEspera.isNotEmpty()) Log.w(TAG, "sin canal cifrado: se descartan ${enEspera.size} orden(es) en espera")
            return
        }
        enEspera.forEach(::enviar)
    }

    // ---- Login de la W1 (transport.md §4.5, TOR 124/150) ----

    /** El agente acaba de dar su PIN, en primer plano, para conectar o repetir el login. */
    fun aprobarPinParaConectar() {
        pinDadoEnMillis = SystemClock.elapsedRealtime()
    }

    /**
     * Si hay que pedir el PIN antes de conectar. No, sin agente con sesion (no habra BIND) o
     * si esta misma camara tiene abierta la sesion de este agente: la W1 no repetira el login.
     */
    fun necesitaPinParaConectar(): Boolean {
        val agente = AppContainer.identityRepository.status.value.identity?.userId ?: return false
        val elegida = _bodycamElegida.value ?: return true
        val recordada = sesionRecordada ?: return true
        return !(recordada.first == elegida.mac && recordada.second == agente &&
            recordada.third > SystemClock.elapsedRealtime())
    }

    /** El codigo que el agente ha leido en la pantalla de la W1. False si no tiene 6 digitos. */
    fun enviarCodigoDeLogin(codigo: String): Boolean {
        if (!LoginDeBodycam.codigoValido(codigo) || salida.canal == null) return false
        if (_login.value !is EstadoDelLogin.CodigoEnPantalla) return false
        cambiarLogin(EstadoDelLogin.Comprobando)
        sendCommand("LOGIN_CODE:$codigo")
        return true
    }

    /** Sin exigencia, el agente puede seguir sin login: la camara se ata igual. */
    fun saltarLogin() {
        if (LoginDeBodycam.EXIGIDO) return
        cambiarLogin(EstadoDelLogin.SinLogin("skipped"))
    }

    /** Pide otro codigo (caducado, demasiados intentos, sesion caducada). Antes, el PIN. */
    fun repetirLogin() {
        if (!isConnected || salida.canal == null) return
        pedirLogin()
    }

    private fun pedirLogin() {
        esperaDelLogin?.cancel()
        if (AppContainer.identityRepository.status.value.identity == null) {
            // Sin agente no hay BIND que hacer: el login no serviria de nada.
            cambiarLogin(EstadoDelLogin.SinLogin("no_agent"))
            return
        }
        cambiarLogin(EstadoDelLogin.Pidiendo)
        sendCommand(LoginDeBodycam.LOGIN_START)
        // Una W1 vieja que no contesta nada: se sigue sin login, como hasta ahora.
        esperaDelLogin = scope.launch {
            delay(ESPERA_RESPUESTA_LOGIN_MILLIS)
            if (_login.value == EstadoDelLogin.Pidiendo) cambiarLogin(EstadoDelLogin.SinLogin("not_supported"))
        }
    }

    private fun conPin(): Boolean =
        pinDadoEnMillis > 0 && SystemClock.elapsedRealtime() - pinDadoEnMillis < LoginDeBodycam.VALIDEZ_DEL_PIN_MILLIS

    private fun atenderLogin(respuesta: RespuestaDeLogin) {
        val ahora = SystemClock.elapsedRealtime()
        val estabaAtada = _binding.value != null
        Log.i(TAG, "login de la camara: $respuesta")
        cambiarLogin(LoginDeBodycam.tras(_login.value, respuesta, conPin(), ahora))
        when (respuesta) {
            is RespuestaDeLogin.Mostrado -> {
                esperaDelLogin?.cancel()
                // Reconexion sola, sin el agente delante: sin exigencia se ata ya y el
                // codigo queda para cuando abra la app (le pedira antes el PIN).
                if (!conPin() && !LoginDeBodycam.EXIGIDO) atarSiToca(forzar = true)
                // Sin exigencia, un codigo que nadie teclea no deja la camara sin atar.
                if (!LoginDeBodycam.EXIGIDO) {
                    esperaDelLogin = scope.launch {
                        delay(respuesta.caducaEnS * 1_000L + MARGEN_CADUCIDAD_CODIGO_MILLIS)
                        val estado = _login.value
                        if (estado is EstadoDelLogin.CodigoEnPantalla || estado == EstadoDelLogin.Comprobando) {
                            cambiarLogin(EstadoDelLogin.SinLogin("expired"))
                        }
                    }
                }
            }
            // Login repetido con la camara ya atada: la sesion de la W1 es del agente del
            // primer BIND que sigue al LOGIN_OK, asi que se vuelve a atar.
            is RespuestaDeLogin.Ok -> if (estabaAtada && atarDespues == null) {
                _binding.value?.let(::terminarAtaduraEnBackend)
                atarDespues = nonceDeLaConexion
                atarSiToca()
            }
            RespuestaDeLogin.Caducado ->
                // La W1 sigue grabando; el telefono no corta nada, solo avisa (§4.5).
                Log.w(TAG, "la sesion de la camara ha caducado: hay que repetir el login")
            else -> Unit
        }
    }

    private fun atenderErrorDuranteElLogin(linea: String) {
        if (linea == "ERROR:login_required") {
            Log.w(TAG, "la camara exige el login para esa orden")
            if (_login.value is EstadoDelLogin.Abierto) cambiarLogin(EstadoDelLogin.SinLogin("login_required"))
            return
        }
        // Un ERROR mientras se espera la respuesta a LOGIN_START: W1 sin login. Se sigue sin el.
        if (_login.value == EstadoDelLogin.Pidiendo) cambiarLogin(EstadoDelLogin.SinLogin("not_supported"))
    }

    private fun cambiarLogin(nuevo: EstadoDelLogin) {
        val anterior = _login.value
        _login.value = nuevo
        if (nuevo is EstadoDelLogin.Abierto) {
            esperaDelLogin?.cancel()
            val agente = AppContainer.identityRepository.status.value.identity?.userId
            val mac = _bodycamElegida.value?.mac
            if (agente != null && mac != null) sesionRecordada = Triple(mac, agente, nuevo.hastaMillis)
        } else if (nuevo is EstadoDelLogin.SinLogin) {
            sesionRecordada = null
        }
        if (anterior::class != nuevo::class && (nuevo is EstadoDelLogin.Abierto || nuevo is EstadoDelLogin.SinLogin)) {
            val resultado = if (nuevo is EstadoDelLogin.SinLogin) "LOGIN_NONE:${nuevo.motivo}" else "LOGIN_OK"
            AppContainer.auditoria.registrar(TipoEvento.BODYCAM_ENLACE, listOf("result" to resultado))
        }
        atarSiToca()
    }

    /** Manda el BIND guardado si el login ya lo permite (o si [forzar], sin exigencia). */
    private fun atarSiToca(forzar: Boolean = false) {
        val (bwcId, nonce) = atarDespues ?: return
        if (!forzar && !LoginDeBodycam.puedeAtar(_login.value)) return
        atarDespues = null
        atarAlAgente(bwcId, nonce)
    }

    /**
     * Una bodycam sin el workflow 31 no contesta al saludo: no responde nada, o
     * responde un error de comando desconocido. Se le da un plazo y se sigue.
     */
    private fun vigilarEmparejamiento() {
        if (_enlaceAutenticado.value != EnlaceAutenticado.COMPROBANDO) return
        if (System.currentTimeMillis() - inicioDelEmparejamientoMillis < PLAZO_EMPAREJAMIENTO_MILLIS) return

        emparejamiento = null
        marcarEnlace(
            EnlaceAutenticado.NO_SOPORTADO,
            "La bodycam no respondio al emparejamiento: firmware sin el workflow 31",
        )
        soltarEnEspera()
    }

    /**
     * QUE PASA CUANDO NO ESTA AUTENTICADO, dicho aqui para que se vea al leerlo:
     * hoy **no se corta el enlace**. Ninguna bodycam implementa todavia su mitad
     * —es el workflow 13 y vive en otro repositorio—, asi que cortar dejaria la
     * camara inservible sin haber ganado nada. Se marca, se registra y se ensena.
     *
     * En cuanto exista una W1 con identidad propia, esto tiene que invertirse:
     * un enlace RECHAZADO se cierra, y un NO_SOPORTADO deja de permitir grabar.
     */
    private fun marcarEnlace(estado: EnlaceAutenticado, motivo: String) {
        _enlaceAutenticado.value = estado
        _motivoDelEnlace.value = motivo
        AppContainer.auditoria.registrar(
            TipoEvento.BODYCAM_ENLACE,
            listOf("result" to estado.name, "detail" to motivo),
        )
        when (estado) {
            EnlaceAutenticado.SI -> Log.i(TAG, "Enlace autenticado con $motivo")
            EnlaceAutenticado.RECHAZADO -> Log.e(TAG, "ENLACE NO FIABLE: $motivo")
            else -> Log.w(TAG, "Enlace sin autenticar: $motivo")
        }
        // Fase 1 del plan del PIN: el corte esta programado pero APAGADO hasta que el
        // usuario lo active (fase 4). Cerrar el socket hace que el bucle reintente con espera.
        if (estado == EnlaceAutenticado.RECHAZADO && CORTAR_ENLACE_NO_FIABLE) {
            try { socket?.close() } catch (_: IOException) {}
        }
    }

    /**
     * Presta a la camara el token de la sesion del agente, para que suba su evidencia.
     *
     * El backend solo da sesion al telefono, y la subida exige un token con alcance
     * `video.upload`. Decision del 2026-09-25 para la demo: la camara usa el MISMO token
     * que el telefono. Lo que se acepta con ello, dicho donde se ve: la camara lleva
     * todos los alcances del agente hasta que caduque o se cierre la sesion; y en el
     * backend sus subidas figuran con el terminal del agente como dispositivo. Desde
     * el 2026-09-28 el token viaja por el canal cifrado: la camara rechaza un TOKEN
     * sin el (TOKEN_FAIL).
     *
     * Solo por un enlace AUTENTICADO (workflow 31): a una camara que no ha demostrado
     * quien es no se le da una credencial. Se reenvia al reconectar y al abrir otra
     * sesion, y al cerrarla se le manda retirar.
     */
    private fun prestarToken() {
        scope.launch {
            // Despues del BIND_OK (§4.5): antes, la W1 no sabe aun de que agente es.
            combine(_enlaceAutenticado, sesionBackend.actual, _binding) { enlace, sesion, atadura ->
                Triple(enlace, sesion, atadura != null)
            }
                .distinctUntilChanged()
                .collectLatest { (enlace, sesion, atada) ->
                    if (enlace != EnlaceAutenticado.SI || !atada) return@collectLatest
                    if (sesion == null) {
                        sendCommand("TOKEN_CLEAR")
                    } else {
                        // Segundos que le quedan, no la hora de caducidad: la W1 ha llegado
                        // a ir 6 h desfasada y tiraria un token valido.
                        val quedan = (sesion.caducaEnMillis - System.currentTimeMillis()) / 1_000
                        sendCommand("TOKEN:${sesion.token}:$quedan")
                        Log.i(TAG, "token de la sesion prestado a la camara")
                    }
                }
        }
    }

    /**
     * Pasa a la camara su acceso al canal de Agora (sos-and-proxy.md §2.7): el token
     * que AeriaOne emite para su BWC y las claves de la semana.
     *
     * Tres condiciones, todas a la vez: enlace AUTENTICADO, porque la clave del canal no
     * puede viajar en claro (en modo transicion no se manda); sesion, porque el token lo
     * pide el agente; y atadura registrada en AeriaOne, que sin ella contesta
     * `403 binding_invalid`. Se repite antes de que caduque el token y cuando empieza a
     * valer la clave siguiente, que es cuando AeriaOne ya tiene la nueva "next".
     */
    private fun prestarAccesoAgora() {
        scope.launch {
            combine(_enlaceAutenticado, _binding, sesionBackend.actual) { enlace, atadura, sesion ->
                atadura?.takeIf { enlace == EnlaceAutenticado.SI && sesion != null && it.idEnBackend != null }?.bwcId
            }
                .distinctUntilChanged()
                .collectLatest { bwcId ->
                    if (bwcId == null) return@collectLatest
                    while (true) {
                        val acceso = AppContainer.accesoAgora.paraLaCamara(bwcId) { marcarCamaraEnCuarentena(bwcId) }
                        if (acceso == null) {
                            delay(REINTENTO_ACCESO_AGORA_MILLIS)
                            continue
                        }
                        enviarAccesoAgora(acceso)
                        delay(hastaElSiguienteAcceso(acceso))
                    }
                }
        }
    }

    /**
     * `AGTOKEN:<token>:<expires_in_s>` y una `AGKEY:<key_id>:<key_hex>:<salt_b64>:<starts_in_s>:<ends_in_s>`
     * por clave. Los tiempos van en segundos desde ahora y no como hora: la W1 ha llegado
     * a ir 6 h desfasada. Token vacio = proyecto sin certificado; sin AGKEY, en claro.
     */
    private fun enviarAccesoAgora(acceso: AccesoAgora) {
        val ahora = System.currentTimeMillis()
        val dura = if (acceso.tokenHastaMillis > ahora) (acceso.tokenHastaMillis - ahora) / 1_000 else DURACION_TOKEN_AGORA_S
        sendCommand("AGTOKEN:${acceso.token.orEmpty()}:$dura")
        acceso.clavesPendientes(ahora).forEach { clave ->
            val empieza = maxOf(0L, (clave.desdeMillis - ahora) / 1_000)
            val acaba = (clave.hastaMillis - ahora) / 1_000
            sendCommand("AGKEY:${clave.keyId}:${clave.keyHex}:${clave.saltB64}:$empieza:$acaba")
        }
        Log.i(TAG, "acceso a Agora pasado a la camara (${acceso.clavesPendientes(ahora).size} clave(s))")
    }

    private fun marcarCamaraEnCuarentena(bwcId: String) {
        if (_camaraEnCuarentena.value) return
        _camaraEnCuarentena.value = true
        Log.w(TAG, "AeriaOne tiene la camara $bwcId en cuarentena")
        AppContainer.auditoria.registrar(
            TipoEvento.BODYCAM_ENLACE,
            listOf("result" to "QUARANTINED", "bwc" to bwcId),
        )
    }

    /** Diez minutos antes de que caduque el token, o al empezar la clave siguiente. */
    private fun hastaElSiguienteAcceso(acceso: AccesoAgora): Long {
        val ahora = System.currentTimeMillis()
        val porElToken = if (acceso.tokenHastaMillis > ahora) acceso.tokenHastaMillis - MARGEN_TOKEN_AGORA_MILLIS else Long.MAX_VALUE
        val porLaClave = acceso.clavesPendientes(ahora).map { it.desdeMillis }.filter { it > ahora }.minOrNull() ?: Long.MAX_VALUE
        val cuando = minOf(porElToken, porLaClave, ahora + DURACION_TOKEN_AGORA_S * 1_000)
        return maxOf(cuando - ahora, REINTENTO_ACCESO_AGORA_MILLIS)
    }

    /**
     * La W1 hace sonar su propio tono al entrar en SOS, y tiene que ser el que el
     * agente eligio en su perfil: se le manda en cada conexion y en cada cambio.
     * No espera al enlace autenticado como el token porque no es secreto; si se
     * esta emparejando, sendCommand lo deja en espera y sale por el canal cifrado.
     */
    private fun pasarTonoSos() {
        scope.launch {
            // Tras el BIND_OK, como el resto de ordenes (§4.5).
            combine(_binding, ajustesSos.tono) { atadura, tono -> (atadura != null) to tono }
                .distinctUntilChanged()
                .collectLatest { (atada, tono) ->
                    if (atada && isConnected) sendCommand("SOS_TONE:${tono.name}")
                }
        }
    }

    /**
     * Ata la camara al agente que tiene la sesion abierta (workflow 33).
     *
     * La atadura es una declaracion firmada CON LA CLAVE DEL AGENTE, no con la del
     * telefono, y ahi esta el sentido: quien autoriza a la camara a operar en su
     * nombre es la persona, no el aparato. Por eso solo se puede crear con la
     * sesion abierta —la clave del agente esta autorizada solo entonces— y por eso
     * cerrar sesion la deshace.
     */
    private fun atarAlAgente(bwcId: String, nonceDeLaSesion: ByteArray) {
        val identidad = AppContainer.identityRepository.status.value.identity
        val credential = AppContainer.credentialRepository
        if (identidad == null || !credential.puedeFirmarComoElAgente) {
            Log.w(TAG, "camara autenticada pero sin sesion de agente: no se ata a nadie")
            return
        }
        val certificado = ClaveEnKeystore.agente.certificado()
        if (certificado == null) {
            Log.w(TAG, "no hay certificado del agente que presentar a la camara")
            return
        }

        val ahora = System.currentTimeMillis()
        // Lo que la camara rotula sale de AeriaOne, no de la app. Sin perfil recibido
        // (telefono dado de alta antes del 9-oct-2026 y aun sin sesion acreditada) se
        // rotula el identificador del agente: mejor eso que el nombre de otra persona.
        val perfil = AppContainer.perfilDelAgente.actual()
        val oficial = OficialRotulado(
            nombre = perfil?.nombre ?: identidad.userId,
            rango = perfil?.rango.orEmpty(),
            placa = perfil?.placa.orEmpty(),
        )
        val declaracion = BindingPeriferico.declaracion(
            bindingId = BindingPeriferico.nuevoId(),
            userId = identidad.userId,
            // El mismo que el AUTH_HELLO (CN del certificado): la camara compara los dos.
            deviceId = ClaveEnKeystore.terminal.commonNameDelCertificado() ?: identidad.deviceId,
            bwcId = bwcId,
            tenant = identidad.tenant,
            oficial = oficial,
            nonceDeLaSesion = nonceDeLaSesion,
            emitidoEn = ahora,
            caducaEn = ahora + BindingPeriferico.VALIDEZ_POR_DEFECTO_MILLIS,
        )
        val firma = credential.firmarRetoDeSesion(declaracion.toByteArray(Charsets.UTF_8))
        val codificador = Base64.getEncoder()
        pendienteDeAtar = BindingPeriferico.leer(declaracion)
        sendCommand(
            listOf(
                "BIND",
                codificador.encodeToString(declaracion.toByteArray(Charsets.UTF_8)),
                codificador.encodeToString(firma),
                codificador.encodeToString(certificado.encoded),
            ).joinToString(":"),
        )
    }

    /**
     * Deja escrito en AeriaOne que camara lleva el agente (iam-session.md §6.1). Sin
     * esto el backend no sabe a quien atribuir lo que sube la unidad.
     *
     * Se registra cuando hay atadura aceptada por la camara Y sesion: si el token
     * llega despues (sin cobertura al desbloquear), se hace entonces. Un intento por
     * atadura y por sesion; si falla por red, la siguiente lo repite.
     */
    private fun registrarAtaduraEnBackend() {
        scope.launch {
            combine(_binding, sesionBackend.actual) { atadura, _ -> atadura }
                .collectLatest { atadura ->
                    if (atadura == null || atadura.idEnBackend != null) return@collectLatest
                    // Con un token nuevo se repetiria el mismo id y la misma respuesta.
                    if (atadura.bindingId in declaracionesDescartadas) return@collectLatest
                    // La sesion restringida de un suspendido no trae el alcance de
                    // emparejar: token() la oculta y no se llega a pedir.
                    val token = sesionBackend.token() ?: return@collectLatest
                    try {
                        val id = AppContainer.iamClient.registrarAtadura(token, atadura)
                        // Solo si sigue siendo la misma: el enlace pudo caerse entretanto.
                        _binding.update { if (it?.bindingId == atadura.bindingId) it.copy(idEnBackend = id) else it }
                        Log.i(TAG, "atadura de ${atadura.bwcId} registrada en AeriaOne: $id")
                        _camaraEnCuarentena.value = false
                    } catch (e: IamException) {
                        Log.w(TAG, "AeriaOne no registro la atadura de ${atadura.bwcId}: ${e.message}")
                        if (e.codigo in CODIGOS_DE_DECLARACION_DESCARTADA) {
                            declaracionesDescartadas += atadura.bindingId
                            return@collectLatest
                        }
                        // Con device_id el rechazo es de la camara, no de este telefono:
                        // no se le pasa a la sesion, que cortaria al agente sin motivo.
                        if (e.dispositivo != null) {
                            if (e.codigo == AccesoAgoraRepository.CODIGO_CUARENTENA) marcarCamaraEnCuarentena(atadura.bwcId)
                            return@collectLatest
                        }
                        // Un perfil suspendido o revocado se trata como en la subida;
                        // cualquier otro code (insufficient_scope...) no toca el token.
                        sesionBackend.rechazada(e.codigo)
                    }
                }
        }
    }

    // Declaraciones que AeriaOne rechazo por ser de otro (409) o ya no estar activas.
    private val declaracionesDescartadas = java.util.Collections.synchronizedSet(mutableSetOf<String>())

    /** Avisa a AeriaOne de que la atadura ha terminado (§6.2). Si no llega, caduca sola. */
    private fun terminarAtaduraEnBackend(atadura: BindingActivo) {
        val id = atadura.idEnBackend ?: return
        // El token se lee ya: quien cierra la sesion lo olvida justo despues.
        val token = sesionBackend.token() ?: return
        scope.launch {
            try {
                AppContainer.iamClient.terminarAtadura(token, id)
            } catch (e: IamException) {
                Log.w(TAG, "AeriaOne no cerro la atadura de ${atadura.bwcId}: ${e.message}")
            }
        }
    }

    /**
     * Deshace la atadura (workflow 34): fin de turno, cierre de sesion, caducidad,
     * reasignacion o revocacion.
     *
     * Va firmada igual que la creacion. Si cualquiera pudiera deshacerla, bastaria
     * con acercarse a la camara para dejar al agente sin atribucion en mitad de un
     * incidente, y la evidencia de ese rato no podria decir quien la grabo.
     */
    /**
     * El agente ha terminado con la camara (se cierra su sesion): se desata, se le
     * retira el token prestado y se corta el enlace, por este orden.
     *
     * Cortar es lo que permite rotar la camara entre agentes: la W1 solo acepta un
     * telefono a la vez, y el bucle de reconexion del telefono saliente la volveria
     * a coger tras cualquier caida. Despues de esto no se vuelve a conectar sola:
     * hace falta que un agente con sesion pulse conectar en el controlador.
     *
     * Lo que este grabando o emitiendo la camara sigue: vive en la W1, no en el
     * enlace. La firma del fin se prepara aqui, en el hilo que llama, porque quien
     * cierra la sesion retira la clave del agente justo despues.
     */
    fun soltar(motivo: BindingPeriferico.MotivoDeFin) {
        val ordenDeFin = ordenDeDesatar(motivo)
        val teniaToken = _enlaceAutenticado.value == EnlaceAutenticado.SI
        scope.launch {
            ordenDeFin?.let(::escribir)
            if (teniaToken) escribir("TOKEN_CLEAR")
            // Unos ms para que las dos lineas salgan del buffer antes de cerrar. Si
            // se pierden, la W1 retira atadura y token igual al caerse el enlace.
            delay(MARGEN_ANTES_DE_SOLTAR_MILLIS)
            disconnect()
            Log.i(TAG, "bodycam soltada al cerrar la sesion: ${motivo.name}")
        }
    }

    /**
     * Quita la atadura en vigor y devuelve la orden UNBIND firmada que hay que
     * mandar a la camara, o null si no habia atadura o ya no se puede firmar.
     */
    private fun ordenDeDesatar(motivo: BindingPeriferico.MotivoDeFin): String? {
        val activo = _binding.value ?: return null
        val credential = AppContainer.credentialRepository
        _binding.value = null
        terminarAtaduraEnBackend(activo)

        if (!credential.puedeFirmarComoElAgente) {
            // Sin sesion no se puede firmar el fin. La atadura muere igual por
            // caducidad y al reconectar no se recrea, asi que el efecto se produce;
            // lo que se pierde es el aviso inmediato a la camara.
            Log.w(TAG, "sesion ya cerrada: la atadura de ${activo.bwcId} caducara sola")
            auditarDesatado(activo, motivo, firmado = false)
            return null
        }
        val declaracion = BindingPeriferico.declaracionDeFin(
            bindingId = activo.bindingId,
            motivo = motivo,
            momento = System.currentTimeMillis(),
        )
        val firma = credential.firmarRetoDeSesion(declaracion.toByteArray(Charsets.UTF_8))
        val codificador = Base64.getEncoder()
        Log.i(TAG, "atadura de ${activo.bwcId} deshecha: ${motivo.name}")
        auditarDesatado(activo, motivo, firmado = true)
        return listOf(
            "UNBIND",
            codificador.encodeToString(declaracion.toByteArray(Charsets.UTF_8)),
            codificador.encodeToString(firma),
        ).joinToString(":")
    }

    /** Si el fin no va firmado, la camara no se entera hasta que caduque: queda escrito. */
    private fun auditarDesatado(activo: BindingActivo, motivo: BindingPeriferico.MotivoDeFin, firmado: Boolean) {
        AppContainer.auditoria.registrar(
            TipoEvento.ATADURA_DESHECHA,
            listOf(
                "binding" to activo.bindingId,
                "bwc" to activo.bwcId,
                "reason" to motivo.name,
                "signed_notice_sent" to firmado.toString(),
            ),
        )
    }

    private fun atenderRespuestaDeAtadura(linea: String) {
        when {
            linea.startsWith("BIND_OK") -> {
                val declaracion = pendienteDeAtar
                if (declaracion == null) {
                    Log.w(TAG, "BIND_OK sin atadura pendiente")
                    return
                }
                _binding.value = BindingActivo(
                    bindingId = declaracion.bindingId,
                    userId = declaracion.userId,
                    bwcId = declaracion.bwcId,
                    caducaEn = declaracion.caducaEn,
                )
                Log.i(TAG, "camara ${declaracion.bwcId} atada a ${declaracion.userId}")
                enviarPerfilSiToca()
                enviarUidSiToca()
                if (subidasPedidasSinAtar) {
                    subidasPedidasSinAtar = false
                    sendCommand("UPLOAD_LIST")
                }
                AppContainer.auditoria.registrar(
                    TipoEvento.ATADURA_CREADA,
                    listOf(
                        "binding" to declaracion.bindingId,
                        "bwc" to declaracion.bwcId,
                        "expires" to Instant.ofEpochMilli(declaracion.caducaEn).toString(),
                    ),
                )
            }

            linea.startsWith("BIND_FAIL") -> {
                _binding.value = null
                Log.e(TAG, "la camara rechazo la atadura: $linea")
                // Sesion de la W1 de otro agente (§4.5): hay que repetir el login y atar despues.
                if (linea.substringAfter(':', "") == "login_required") {
                    atarDespues = nonceDeLaConexion
                    _login.value = EstadoDelLogin.SinLogin("login_required")
                }
                AppContainer.auditoria.registrar(
                    TipoEvento.ATADURA_RECHAZADA,
                    listOf("bwc" to pendienteDeAtar?.bwcId, "detail" to linea.substringAfter(":", "")),
                )
            }

            linea.startsWith("UNBIND_OK") -> Log.i(TAG, "la camara confirmo el desatado")
        }
        pendienteDeAtar = null
    }

    private fun handleLine(line: String, conexion: ConexionBodycam) {
        // El intercambio del workflow 31 viaja por el mismo canal de texto, asi
        // que se atiende aqui antes que nada: si se hiciera con lecturas
        // bloqueantes aparte, competiria con este bucle por las mismas lineas.
        if (line.startsWith("AUTH_")) {
            continuarEmparejamiento(line)
            return
        }
        if (line.startsWith("BIND_") || line.startsWith("UNBIND_")) {
            atenderRespuestaDeAtadura(line)
            return
        }
        LoginDeBodycam.leer(line)?.let {
            atenderLogin(it)
            return
        }
        when {
            line.startsWith("PREVIEW_TOKEN") -> _respuestasTokenVisor.tryEmit(line)
            // SOS_POS:{gps} — posicion de la W1 al abrir un SOS (TOR 92). Como la del
            // STATUS, solo por el canal cifrado.
            line.startsWith(GpsDeBodycam.PREFIJO_SOS_POS) -> if (salida.canal != null) {
                GpsDeBodycam.leerSosPos(line, unidadConectada, conexion, SystemClock.elapsedRealtime())
                    ?.let { fixGps = it }
            }
            // REC_PROFILE_OK:<perfil> / REC_PROFILE_FAIL:<motivo>, respuesta a enviarPerfilDeGrabacion().
            // PHONE_UID_OK:<uid> / PHONE_UID_FAIL:<motivo>, respuesta a enviarUidSiToca().
            line.startsWith("PHONE_UID_OK") -> Log.i(TAG, "camara: $line")
            line.startsWith("PHONE_UID_FAIL") -> {
                Log.w(TAG, "la camara rechazo el uid del telefono: $line")
                uidEnviado = null
            }
            line.startsWith("REC_PROFILE_OK") -> Log.i(TAG, "camara: $line")
            line.startsWith("REC_PROFILE_FAIL") -> {
                Log.w(TAG, "la camara rechazo el perfil de grabacion: $line")
                perfilEnviado = null
            }
            // STATUS:{json} — estado periodico de la bodycam.
            line.startsWith("STATUS:") -> {
                try {
                    val estado = JSONObject(line.removePrefix("STATUS:"))
                    _batteryPercent.value = estado.optInt("battery", _batteryPercent.value)
                    _isRecording.value = estado.optBoolean("recording", _isRecording.value)
                    _postGrabacionS.value = estado.optInt("post_roll_s", 0).takeIf { it > 0 }
                    _isStreaming.value = estado.optBoolean("streaming", _isStreaming.value)
                    _isPreviewing.value = estado.optBoolean("preview", _isPreviewing.value)
                    _isPttOn.value = estado.optBoolean("ptt", _isPttOn.value)
                    fileServerIp = estado.optString("file_server_ip").takeIf { it.isNotEmpty() }
                    fileServerPort = estado.optInt("file_server_port", fileServerPort)
                    // Sin stream_uid se queda el del certificado (AUTH): el SOS no depende del STATUS.
                    estado.optInt("stream_uid").takeIf { it > 0 }?.let { uidAgoraBodycam = it }
                    unidadConectada = estado.optString("unit_id").takeIf { it.isNotEmpty() }
                    conexion.unidad = unidadConectada
                    // Solo por el canal cifrado: en claro cualquiera podria colar una posicion.
                    val cifrado = salida.canal != null
                    val ahora = SystemClock.elapsedRealtime()
                    fixGps = if (cifrado) GpsDeBodycam.leer(estado, conexion, ahora) else null
                    saludDeLaCamara = if (cifrado) SaludDeBodycam.leer(estado, conexion, ahora) else null
                    if (cifrado && estado.has("login")) {
                        cambiarLogin(
                            LoginDeBodycam.segunStatus(_login.value, estado.optString("login"), estado.optInt("login_s", 0), ahora),
                        )
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "STATUS ilegible de la bodycam")
                }
            }
            // UPLOADS:[...] — estado de subida de cada incidente de la unidad.
            // Respuesta a UPLOAD_LIST. Cancelar o reanudar contesta OK:, no una
            // lista nueva: quien lo pida vuelve a llamar a pedirSubidas().
            line.startsWith("UPLOADS:") -> atenderListaDeSubidas(line, conexion)
            line.startsWith("UPLOAD_PROGRESS:") ->
                LineasDeSubida.leerProgreso(line)?.let { atenderProgreso(it, conexion) }
            line.startsWith("UPLOAD_REJECTED:") ->
                LineasDeSubida.leerRechazo(line)?.let { atenderProgreso(it, conexion) }
            // Va antes que OK:/ERROR: a proposito: TRANSCRIPT_ERROR lleva el incidente
            // y no es la respuesta generica de ningun otro comando.
            line.startsWith("TRANSCRIPT") -> _lineasDeTranscripcion.tryEmit(line)
            line.startsWith("LIVE_") -> _lineasDeDirecto.tryEmit(line)
            // TOKEN_OK / TOKEN_FAIL:<motivo> — respuesta a prestarToken().
            // AGTOKEN_OK / AGKEY_OK / *_FAIL:<motivo>, respuesta a enviarAccesoAgora().
            // El motivo es texto libre: se registra tal cual, no se interpreta.
            line.startsWith("AGTOKEN_FAIL") || line.startsWith("AGKEY_FAIL") ->
                Log.e(TAG, "la camara rechazo el acceso a Agora: $line")
            line.startsWith("AGTOKEN_OK") || line.startsWith("AGKEY_OK") -> Log.i(TAG, "camara: $line")
            line.startsWith("TOKEN_FAIL") -> Log.e(TAG, "la camara rechazo el token: $line")
            line.startsWith("TOKEN_OK") -> Log.i(TAG, "la camara tiene el token")
            // Botones fisicos (BTN_STREAM_*, BTN_REC_*, BTN_PTT_ON/OFF).
            line.startsWith("BTN_") -> {
                // Queda en el log porque es lo unico que dice, a posteriori, cuando
                // se abrio o se cerro cada cosa en la camara (SOS, micro, grabacion).
                Log.i(TAG, "Aviso de la camara: $line")
                applyStateChange(line)
                _buttonEvents.tryEmit(line)
            }
            // OK:x / ERROR:x — respuestas a los comandos enviados.
            line.startsWith("OK:") || line.startsWith("ERROR:") -> {
                if (line.startsWith("ERROR:")) atenderErrorDuranteElLogin(line)
                applyStateChange(line)
                _commandResponses.tryEmit(line)
            }
        }
    }

    /**
     * Lo que pide Nexus para la camara [bwcId]: `1080p` o `720p`. Se manda en cuanto haya
     * una W1 atada con ese id por el canal cifrado; si no, espera a que la haya.
     */
    fun pedirPerfilDeGrabacion(bwcId: String, perfil: String) {
        if (perfil !in PERFILES_DE_GRABACION) return
        perfilPedido = bwcId to perfil
        enviarPerfilSiToca()
    }

    // Solo v2 y con atadura: en claro la W1 lo rechaza, y sin BIND_OK no es la camara del agente.
    private fun enviarPerfilSiToca() {
        val (bwcId, perfil) = perfilPedido ?: return
        val atada = _binding.value ?: return
        if (!isConnected || salida.canal == null || atada.bwcId != bwcId || perfil == perfilEnviado) return
        perfilEnviado = perfil
        sendCommand("REC_PROFILE:$perfil")
    }

    /**
     * El uid con el que este telefono acaba de entrar al canal de Agora. La W1 silencia ese
     * uid: es la voz de su propio agente (transport.md §4.3). Se manda al quedar atada y
     * cada vez que cambie.
     */
    fun anunciarUidDelTelefono(uid: Int) {
        uidDelTelefono = uid
        enviarUidSiToca()
    }

    private fun enviarUidSiToca() {
        val uid = uidDelTelefono ?: return
        if (_binding.value == null || !isConnected || salida.canal == null || uid == uidEnviado) return
        uidEnviado = uid
        // Agora trata el uid como entero sin signo de 32 bits.
        sendCommand("PHONE_UID:${Integer.toUnsignedString(uid)}")
    }

    /** Pide a la bodycam la lista de subidas. La respuesta llega en [subidas]. */
    fun pedirSubidas() {
        // Tras el BIND_OK (§4.5); si aun no hay atadura, sale en cuanto llegue.
        if (_binding.value == null) {
            subidasPedidasSinAtar = true
            return
        }
        sendCommand("UPLOAD_LIST")
    }

    /**
     * Cancela la subida de un incidente o la devuelve a la cola de la bodycam. Cancelar
     * **no borra el video**: sigue en la unidad y se puede reanudar sin repetir un solo
     * byte. Si la conexion de la orden ya no es la actual, la orden se descarta.
     */
    fun ordenarSubida(orden: OrdenDeSubida) = enviar(ComandoDeBodycam(orden.comando, orden.conexion))

    private fun atenderListaDeSubidas(linea: String, conexion: ConexionBodycam) {
        try {
            val array = JSONArray(linea.removePrefix("UPLOADS:"))
            val subidas = (0 until array.length()).map { i ->
                val o = array.getJSONObject(i)
                SubidaDeEvidencia(
                    id = o.optString("id"),
                    entregada = o.optBoolean("delivered"),
                    cancelada = o.optBoolean("cancelled"),
                    pendiente = o.optBoolean("pending"),
                    transcripcion = o.optString("transcript", "none"),
                    progreso = LineasDeSubida.deLaFila(o),
                )
            }
            subidasDeLaConexion.recibir(ListaDeSubidas(conexion, subidas))
            // La lista pone al dia lo que no llego con el enlace caido (un rechazo, un fallo).
            subidas.forEach { s -> s.progreso?.let { _cambiosDeSubida.tryEmit(claveDeUnidad(conexion) to it) } }
        } catch (e: Exception) {
            Log.w(TAG, "UPLOADS ilegible de la bodycam")
        }
    }

    private fun atenderProgreso(progreso: ProgresoDeSubida, conexion: ConexionBodycam) {
        if (!subidasDeLaConexion.actualizar(conexion, progreso)) return
        _cambiosDeSubida.tryEmit(claveDeUnidad(conexion) to progreso)
    }

    private fun claveDeUnidad(conexion: ConexionBodycam): String = conexion.unidad ?: conexion.camara

    /** La posicion de la camara para el latido: solo si es de [bwcId] y de esta conexion. */
    fun posicionParaElLatido(bwcId: String?): PosicionDeBodycam? =
        GpsDeBodycam.paraElLatido(fixGps, bwcId, conexionEnCurso, SystemClock.elapsedRealtime())

    /** La posicion de la camara conectada ahora mismo, con las mismas reglas que la del latido. */
    fun posicionDeLaUnidadConectada(): PosicionDeBodycam? =
        posicionParaElLatido(_binding.value?.bwcId ?: unidadConectada)

    /** El estado de la camara para el latido: solo si es de [bwcId] y de esta conexion. */
    fun saludParaElLatido(bwcId: String?): JSONObject? =
        SaludDeBodycam.paraElLatido(saludDeLaCamara, bwcId, conexionEnCurso, SystemClock.elapsedRealtime())

    /**
     * Adelanta el estado de grabacion/streaming sin esperar al siguiente
     * STATUS. La camara de la bodycam es exclusiva: iniciar el livestream
     * detiene la grabacion local en el dispositivo, por eso se apaga aqui.
     */
    private fun applyStateChange(line: String) {
        when (line) {
            "OK:REC_START", "BTN_REC_START" -> {
                _isRecording.value = true
                _isPreviewing.value = false
            }
            "OK:REC_STOP", "BTN_REC_STOP" -> _isRecording.value = false
            "OK:STREAM_STOP", "BTN_STREAM_STOP" -> _isStreaming.value = false
            "OK:STREAM_START", "BTN_STREAM_START" -> {
                _isStreaming.value = true
                _isRecording.value = false
                _isPreviewing.value = false
            }
            "OK:PREVIEW_START" -> _isPreviewing.value = true
            "OK:PREVIEW_STOP" -> _isPreviewing.value = false
            // El PTT no toca grabacion ni livestream: la bodycam solo abre o
            // cierra su microfono en el canal, sin cederle la camara a nadie.
            "BTN_PTT_ON" -> _isPttOn.value = true
            "BTN_PTT_OFF" -> _isPttOn.value = false
        }
    }

    private fun closeQuietly() {
        // Lo primero, para que la pantalla deje de ofrecer botones aunque el cierre tarde.
        subidasDeLaConexion.terminar()
        fixGps = null
        saludDeLaCamara = null
        conexionEnCurso = null
        esperaDelLogin?.cancel()
        _login.value = EstadoDelLogin.Ninguno
        emparejamiento = null
        salida.cerrar()
        // La atadura NO sobrevive al enlace: un corte de Bluetooth es rutinario y
        // se recrea al reconectar, pero mientras no hay enlace la camara no esta
        // sirviendo a nadie y la interfaz no debe decir lo contrario.
        pendienteDeAtar = null
        _binding.value = null
        _enlaceAutenticado.value = EnlaceAutenticado.DESCONOCIDO
        _motivoDelEnlace.value = null
        _camaraEnCuarentena.value = false
        try { socket?.close() } catch (_: IOException) {}
        socket = null
        _batteryPercent.value = 0
        // Sin enlace no se conoce el estado real de la bodycam: se muestra
        // apagado hasta que el primer STATUS de la reconexion lo confirme.
        _isRecording.value = false
        _postGrabacionS.value = null
        _isStreaming.value = false
        // La bodycam tambien apaga su visor al perder el telefono.
        _isPreviewing.value = false
    }

    /**
     * Frames del visor en vivo: abre GET /preview/stream (MJPEG) y emite cada
     * frame ya enderezado. El flujo termina cuando la bodycam apaga su visor,
     * la red se cae o aun no llego la IP en el STATUS; quien colecta decide
     * si reintenta.
     */
    fun streamPreviewFrames(rotationDegrees: Float): Flow<Bitmap> = flow {
        val ip = fileServerIp ?: return@flow
        if (!HttpEnRedLocal.esIpPrivada(ip)) {
            Log.w(TAG, "La bodycam anuncia una IP que no es de red local: no se abre el visor")
            return@flow
        }
        try {
            val ruta = pedirTokenDelVisor()?.let { "/preview/stream?token=$it" } ?: "/preview/stream"
            val conexion = HttpEnRedLocal.get(
                ip, fileServerPort, ruta,
                FRAME_TIMEOUT_MILLIS, STREAM_READ_TIMEOUT_MILLIS,
            ) ?: return@flow
            conexion.use {
                val entrada = BufferedInputStream(it.cuerpo)
                while (true) {
                    val bytes = leerFrameMultipart(entrada) ?: break
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                        ?.let { frame -> emit(rotarFrame(frame, rotationDegrees)) }
                }
            }
        } catch (e: IOException) {
            Log.w(TAG, "Stream del visor cortado: ${e.message}")
        }
    }.flowOn(Dispatchers.IO)

    /**
     * Token de un solo uso para abrir el visor (iam-session.md §6.3, AUTH-002): sin el,
     * cualquiera en la misma wifi podria ver la camara. Se pide uno por conexion.
     *
     * Null si no hay canal cifrado (la camara solo lo da por el) o no contesta a tiempo.
     * Entonces se abre sin token: la camara lo acepta mientras no lo exija, y cuando lo
     * exija contestara 401 y el visor no abrira, que es lo correcto.
     */
    private suspend fun pedirTokenDelVisor(): String? {
        if (salida.canal == null || _binding.value == null) return null
        val linea = coroutineScope {
            // Escuchando antes de pedir: la respuesta puede llegar antes de que first() empiece.
            val respuesta = async(start = CoroutineStart.UNDISPATCHED) {
                withTimeoutOrNull(ESPERA_TOKEN_VISOR_MILLIS) { _respuestasTokenVisor.first() }
            }
            sendCommand("PREVIEW_TOKEN")
            respuesta.await()
        }
        val token = linea?.takeIf { it.startsWith("PREVIEW_TOKEN:") }
            ?.removePrefix("PREVIEW_TOKEN:")
            ?.substringBefore(':')
            ?.takeIf { it.matches(Regex("[0-9a-fA-F]{32}")) }
        // El token no va al log: vale para abrir el visor durante 60 s.
        if (token == null) Log.w(TAG, "la camara no dio token del visor: ${linea?.substringBefore(':') ?: "sin respuesta"}")
        return token
    }

    /**
     * Lee un frame del stream MJPEG: cabeceras de la parte (de donde sale
     * Content-Length) y despues exactamente esos bytes de JPEG. Devuelve null
     * al terminar el stream.
     */
    private fun leerFrameMultipart(entrada: BufferedInputStream): ByteArray? {
        var tamano = -1
        while (true) {
            val linea = HttpEnRedLocal.leerLinea(entrada) ?: return null
            if (linea.startsWith("Content-Length:", ignoreCase = true)) {
                tamano = linea.substringAfter(":").trim().toIntOrNull() ?: return null
            }
            // La linea vacia separa cabeceras de datos dentro de cada parte.
            if (linea.isEmpty() && tamano > 0) break
        }
        val datos = ByteArray(tamano)
        var leidos = 0
        while (leidos < tamano) {
            val n = entrada.read(datos, leidos, tamano - leidos)
            if (n < 0) return null
            leidos += n
        }
        return datos
    }

    // Cada fuente de la bodycam entrega el frame con su propia orientacion;
    // el que colecta pasa los grados ajustados en campo para su fuente.
    private fun rotarFrame(frame: Bitmap, grados: Float): Bitmap {
        if (grados == 0f) return frame
        val matriz = Matrix().apply { postRotate(grados) }
        return Bitmap.createBitmap(frame, 0, 0, frame.width, frame.height, matriz, true)
    }

    companion object {
        private const val TAG = "BodycamRepository"

        /** Los que admite la W1 en REC_PROFILE (presence.md «Recording settings»). */
        val PERFILES_DE_GRABACION = setOf("1080p", "720p")

        // Espera entre las ultimas ordenes al soltar la camara y el cierre del socket.
        private const val MARGEN_ANTES_DE_SOLTAR_MILLIS = 300L

        private const val FICHERO_PREFS = "aeria_bodycam"
        private const val CLAVE_MAC = "mac"
        private const val CLAVE_NOMBRE = "nombre"

        // Permisos de runtime que exige Android 12+ para conectar por Bluetooth;
        // la UI los pide juntos en un solo dialogo ("Dispositivos cercanos").
        val BLUETOOTH_RUNTIME_PERMISSIONS = arrayOf(
            Manifest.permission.BLUETOOTH_CONNECT,
            Manifest.permission.BLUETOOTH_SCAN,
        )

        // Mismo UUID que BodyCamServer en la bodycam (RFCOMM custom de Falcon).
        private val FALCON_UUID: UUID = UUID.fromString("FA1C0000-1337-4242-CAFE-DEADBEEF0001")

        /** Lo que se espera a que la bodycam conteste al saludo antes de seguir sin el. */
        private const val PLAZO_EMPAREJAMIENTO_MILLIS = 6_000L

        // Plan del PIN, fase 1: false hasta que el usuario active el corte (fase 4).
        private const val CORTAR_ENLACE_NO_FIABLE = false

        // Una conexion que dura esto se da por buena aunque la camara no se autentique.
        private const val CONEXION_ESTABLE_MILLIS = 30_000L

        private val CODIGOS_DE_DECLARACION_DESCARTADA =
            setOf(IamClient.CODIGO_DECLARACION_EN_USO, IamClient.CODIGO_ATADURA_INACTIVA)

        // Acceso de la camara a Agora (sos-and-proxy.md §2.7).
        private const val REINTENTO_ACCESO_AGORA_MILLIS = 5 * 60_000L
        private const val MARGEN_TOKEN_AGORA_MILLIS = 10 * 60_000L
        private const val DURACION_TOKEN_AGORA_S = 12 * 60 * 60L

        private const val STATUS_POLL_MILLIS = 5_000L
        private const val WATCHDOG_CHECK_MILLIS = 3_000L
        private const val STALE_LINK_MILLIS = 12_000L
        private const val RETRY_AFTER_DROP_MILLIS = 1_000L

        private const val DEFAULT_FILE_SERVER_PORT = 8080
        private const val FRAME_TIMEOUT_MILLIS = 3_000
        // La W1 empuja un frame cada ~150 ms; si en 5 s no llega nada, el
        // enlace esta muerto y conviene cortar para que el visor reintente.
        private const val STREAM_READ_TIMEOUT_MILLIS = 5_000

        // La camara contesta al momento; si tarda mas, se abre el visor sin token.
        private const val ESPERA_TOKEN_VISOR_MILLIS = 3_000L

        // Lo que se espera la respuesta a LOGIN_START antes de dar la W1 por vieja.
        private const val ESPERA_RESPUESTA_LOGIN_MILLIS = 10_000L

        // Tras caducar el codigo, unos segundos por si el LOGIN_CODE ya iba de camino.
        private const val MARGEN_CADUCIDAD_CODIGO_MILLIS = 3_000L

        // Rotacion de los frames segun la fuente, ajustadas en campo. El giro se hace en el
        // telefono, nunca en la W1 (acordado el 1-dic con el directo del panel). Visor de foto:
        // desde el 8-dic la W1 sirve los frames de su GPU, que llegan girados; el usuario pidio
        // 90 a la derecha (9-dic-2026). createBitmap intercambia ancho y alto: no se estira.
        const val PREVIEW_ROTATION_DEGREES = 90f
        // Monitor de grabacion. Era -90 (2026-07-12, TextureView girado). El 9-dic-2026 el
        // usuario lo vio en horizontal y pidio 90 mas a la derecha: el giro neto queda en 0.
        const val MONITOR_ROTATION_DEGREES = 0f
    }
}
