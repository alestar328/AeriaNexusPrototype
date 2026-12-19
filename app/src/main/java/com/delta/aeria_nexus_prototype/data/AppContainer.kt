package com.delta.aeria_nexus_prototype.data

import com.delta.aeria_nexus_prototype.ui.textos.Textos
import android.content.Context
import com.delta.aeria_nexus_prototype.data.audit.AuditoriaLocal
import com.delta.aeria_nexus_prototype.data.audit.ContextoDeAuditoria
import com.delta.aeria_nexus_prototype.data.audit.TipoEvento
import com.delta.aeria_nexus_prototype.data.crypto.EvidenceVault
import com.delta.aeria_nexus_prototype.data.crypto.NexusKeyWrapper
import com.delta.aeria_nexus_prototype.data.identity.AlmacenDeInvitacion
import com.delta.aeria_nexus_prototype.data.identity.ClaveEnKeystore
import com.delta.aeria_nexus_prototype.data.identity.CredentialRepository
import com.delta.aeria_nexus_prototype.data.identity.EnrollmentRepository
import com.delta.aeria_nexus_prototype.data.identity.IamClient
import com.delta.aeria_nexus_prototype.data.identity.IdentityRepository
import com.delta.aeria_nexus_prototype.data.identity.PerfilDelAgente
import com.delta.aeria_nexus_prototype.data.identity.PinLocal
import com.delta.aeria_nexus_prototype.data.identity.RenovacionDeCertificados
import com.delta.aeria_nexus_prototype.data.identity.SesionBackend
import com.delta.aeria_nexus_prototype.data.identity.VigilanteDeCaducidad
import com.delta.aeria_nexus_prototype.data.local.BaseCifrada
import com.delta.aeria_nexus_prototype.data.local.IncidentDatabase
import com.delta.aeria_nexus_prototype.data.transcript.MotorWhisper
import com.delta.aeria_nexus_prototype.data.transcript.TranscripcionRepository
import com.delta.aeria_nexus_prototype.data.transcript.TranscripcionesDeBodycam
import com.delta.aeria_nexus_prototype.data.upload.AutoriaDeEvidencia
import com.delta.aeria_nexus_prototype.data.upload.EvidenceUploader
import com.delta.aeria_nexus_prototype.data.upload.ManifestUploader
import com.delta.aeria_nexus_prototype.data.upload.UploadConfig
import com.delta.aeria_nexus_prototype.data.upload.UploadSessions
import com.delta.aeria_nexus_prototype.data.video.ProxyEncoder
import com.delta.aeria_nexus_prototype.data.actualizacion.ActualizacionDeLaApp
import com.delta.aeria_nexus_prototype.data.actualizacion.ActualizacionesRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine

/**
 * Contenedor de dependencias manual del proyecto. Se inicializa una sola vez
 * en AeriaNexusApp; no se usa ningun framework de inyeccion.
 */
object AppContainer {
    private val _avisoBaseEnCuarentena = MutableStateFlow(false)

    /**
     * La base local no se pudo abrir y se aparto (ver BaseCifrada): el agente tiene que
     * saber que los incidentes que hubiera en este telefono ya no estan. Sigue en true
     * en cada arranque hasta que lo confirma.
     */
    val avisoBaseEnCuarentena: StateFlow<Boolean> = _avisoBaseEnCuarentena.asStateFlow()

    fun confirmarAvisoBaseEnCuarentena(context: Context) {
        BaseCifrada.avisoVisto(context.applicationContext)
        _avisoBaseEnCuarentena.value = false
    }

    lateinit var incidentRepository: IncidentRepository
        private set
    lateinit var locationRepository: LocationRepository
    lateinit var incidentesDeBodycam: IncidentesDeBodycamRepository
        private set
    lateinit var batteryRepository: BatteryRepository
        private set
    lateinit var agoraRepository: AgoraRepository
    lateinit var historialSos: HistorialSos

    // Nombre, rango y placa de cada marcador del Map (GET officers/on-duty).
    lateinit var agentesEnTurno: AgentesEnTurno
        private set
    lateinit var bodycamRepository: BodycamRepository
        private set
    lateinit var ajustesSos: AjustesSos
        private set
    lateinit var buscadorBodycam: BuscadorBodycam
        private set
    lateinit var gafasRepository: GafasRepository
        private set
    lateinit var gafasMediaRepository: GafasMediaRepository
        private set
    lateinit var gafasCommandRepository: GafasCommandRepository
        private set
    lateinit var gafasPendientesRepository: GafasPendientesRepository
        private set
    lateinit var releGafas: ReleGafas
        private set
    lateinit var descargaDeGafas: DescargaDeGafas
        private set
    lateinit var rawEvidenceRepository: RawEvidenceRepository
        private set
    lateinit var localEvidenceRepository: LocalEvidenceRepository
        private set
    lateinit var vaultRepository: VaultRepository
        private set
    lateinit var identityRepository: IdentityRepository
        private set
    lateinit var enrollmentRepository: EnrollmentRepository
        private set
    lateinit var perfilDelAgente: PerfilDelAgente
        private set
    lateinit var accesoAgora: AccesoAgoraRepository
        private set
    lateinit var credentialRepository: CredentialRepository
        private set
    lateinit var pinLocal: PinLocal
        private set
    lateinit var iamClient: IamClient
        private set
    lateinit var almacenDeInvitacion: AlmacenDeInvitacion
        private set
    lateinit var evidenceUploader: EvidenceUploader
        private set
    lateinit var manifestUploader: ManifestUploader
        private set
    lateinit var proxyRepository: ProxyRepository
        private set
    lateinit var transcripcionRepository: TranscripcionRepository
        private set
    lateinit var transcripcionesDeBodycam: TranscripcionesDeBodycam
        private set
    lateinit var vigilanteDeCaducidad: VigilanteDeCaducidad
        private set
    lateinit var latidoDePresencia: LatidoDePresencia

    // Actualizaciones de la app que anuncia Nexus en el latido (app-updates.md, TOR 128).
    lateinit var actualizaciones: ActualizacionesRepository
        private set

    /** Diario de auditoria local (workflow 61). Lo primero en crearse: todos registran en el. */
    lateinit var auditoria: AuditoriaLocal

    fun init(context: Context) {
        val appContext = context.applicationContext
        Textos.iniciar(appContext)
        auditoria = AuditoriaLocal(appContext)
        // Antes que cualquier repositorio de identidad: dice que generacion de cada clave vale.
        ClaveEnKeystore.iniciar(appContext)
        // La boveda va primero: sin ella cargada, una captura que se cierre antes de
        // abrir la pantalla de evidencia se cifraria solo para el servidor y el
        // agente no podria volver a verla en el telefono.
        EvidenceVault.init(appContext)
        // Una sola instancia de Room: build() no es singleton, y abrir dos sobre el
        // mismo fichero significa dos pools de conexiones y dos rastreadores de
        // invalidacion peleandose por el mismo WAL.
        val db = IncidentDatabase.build(appContext) { apartada ->
            auditoria.registrar(TipoEvento.BASE_EN_CUARENTENA, listOf("file" to apartada.name))
        }
        _avisoBaseEnCuarentena.value = BaseCifrada.hayAvisoPendiente(appContext)
        val dao = db.incidentDao()
        // Un solo destino para la subida, los avisos del SOS y el IAM: el del QR de alta
        // (o upload.conf en depuracion). El token lo pone la sesion que se abre con el PIN.
        val sesionBackend = SesionBackend()
        almacenDeInvitacion = AlmacenDeInvitacion(appContext)
        val uploadConfig = UploadConfig(appContext, sesionBackend, almacenDeInvitacion)
        iamClient = IamClient(uploadConfig)
        locationRepository = LocationRepository(appContext)
        // Antes que los incidentes: cada uno guarda el nombre y la placa del agente al crearse.
        perfilDelAgente = PerfilDelAgente(appContext)
        incidentRepository = IncidentRepository(
            dao,
            locationRepository,
            perfilDelAgente,
            InformeBackend(uploadConfig),
        )
        // Material que entra de un periferico y todavia no es de ningun incidente.
        rawEvidenceRepository = RawEvidenceRepository(db.rawEvidenceDao(), incidentRepository)
        batteryRepository = BatteryRepository(appContext)
        ajustesSos = AjustesSos(appContext)
        bodycamRepository = BodycamRepository(appContext, sesionBackend, ajustesSos)
        historialSos = HistorialSos(appContext, HistorialSosBackend(uploadConfig))
        agentesEnTurno = AgentesEnTurno(uploadConfig)
        accesoAgora = AccesoAgoraRepository(appContext, uploadConfig, sesionBackend)
        agoraRepository = AgoraRepository(
            context = appContext,
            locationRepository = locationRepository,
            sosNotifier = SosNotifier(uploadConfig),
            ajustesSos = ajustesSos,
            historialSos = historialSos,
            // Solo con el enlace vivo: una bodycam de la que no llega nada no se
            // puede ofrecer como la camara de este agente.
            uidBodycamPropia = {
                bodycamRepository.uidAgoraBodycam.takeIf { bodycamRepository.isConnected }
            },
            uidBodycamDelAgente = { bodycamRepository.uidAgoraBodycam },
            bodycamConectada = bodycamRepository.conectada,
            alEntrarConUid = bodycamRepository::anunciarUidDelTelefono,
            posicionBodycamPropia = { bodycamRepository.posicionDeLaUnidadConectada() },
            placaDelAgente = { incidentRepository.agenteDeLaSesion().placa },
            accesoAgora = accesoAgora,
        )
        buscadorBodycam = BuscadorBodycam(appContext)
        gafasRepository = GafasRepository(appContext)
        // Canal de mando de las gafas. No abre nada al construirse: el GATT se abre
        // desde la pantalla de control y se cierra al salir de ella.
        gafasCommandRepository = GafasCommandRepository(appContext)
        // Los videos que se quedan en la tarjeta de las gafas esperando descarga.
        // Va en disco: entre que se graban y alguien los trae pueden pasar horas.
        gafasPendientesRepository = GafasPendientesRepository(appContext)
        // Grabar y parar con la bodycam hace grabar y parar a las gafas, sin que el
        // oficial toque el telefono. Construirlo no vigila nada todavia: lo arranca
        // BodycamService, que es quien mantiene vivo el proceso en segundo plano.
        releGafas = ReleGafas(
            bodycam = bodycamRepository,
            gafas = gafasCommandRepository,
            pendientes = gafasPendientesRepository,
            aviso = AvisoDeGafas(appContext),
        )
        localEvidenceRepository = LocalEvidenceRepository(appContext)
        // Una sola instancia de UploadSessions para los dos: sincroniza por
        // instancia y guarda en un unico fichero.
        val uploadSessions = UploadSessions(appContext)
        evidenceUploader = EvidenceUploader(
            context = appContext,
            config = uploadConfig,
            sessions = uploadSessions,
            dao = dao,
            agenteActual = ::agenteActual,
        )
        // Lo que se cifra al reintentar (el cifrado fallo al capturar) sale con su incidente.
        localEvidenceRepository.alCifrarTarde = { sellada, p ->
            evidenceUploader.enqueue(sellada, p.evidenceId, p.incidentId, p.label, p.type)
        }
        manifestUploader = ManifestUploader(appContext, uploadConfig, uploadSessions, ::agenteActual)
        // Antes que las gafas: lo que se baja de ellas tambien se transcribe.
        transcripcionRepository = TranscripcionRepository(
            motor = MotorWhisper(appContext),
            evidencia = localEvidenceRepository,
            uploader = evidenceUploader,
        )
        transcripcionesDeBodycam = TranscripcionesDeBodycam(bodycamRepository, localEvidenceRepository)
        proxyRepository = ProxyRepository(
            evidencia = localEvidenceRepository,
            encoder = ProxyEncoder(appContext),
            uploader = evidenceUploader,
            transcripciones = transcripcionRepository,
        )
        // Trae de las gafas a la boveda. Lo usa DescargaDeGafas, que es quien
        // orquesta encender el AP, unirse, listar y bajar. Construirlo aqui no
        // abre red ni consume nada.
        gafasMediaRepository = GafasMediaRepository(
            context = appContext,
            evidencia = localEvidenceRepository,
            enBruto = rawEvidenceRepository,
            transcripciones = transcripcionRepository,
        )
        // Trae a la boveda lo que las gafas dejaron en su tarjeta. Necesita el
        // repositorio de medios, que se construye mas arriba con la boveda ya viva.
        descargaDeGafas = DescargaDeGafas(
            media = gafasMediaRepository,
            pendientes = gafasPendientesRepository,
            mando = gafasCommandRepository,
            bodycam = bodycamRepository,
        )
        vaultRepository = VaultRepository(appContext, auditoria)
        // Decide si la app llega siquiera a la pantalla de operaciones, asi que
        // tiene que estar lista antes de que se componga nada (ver TrustGate).
        pinLocal = PinLocal(appContext)
        enrollmentRepository = EnrollmentRepository(appContext)
        credentialRepository = CredentialRepository(appContext)
        // Va detras de los anteriores: el desbloqueo autoriza la clave del agente y
        // firma el reto del backend, asi que los necesita ya construidos.
        identityRepository = IdentityRepository(
            context = appContext,
            pinLocal = pinLocal,
            credential = credentialRepository,
            iam = iamClient,
            sesionBackend = sesionBackend,
            perfilDelAgente = perfilDelAgente,
            auditoria = auditoria,
        )
        // Quien actua y desde donde, para cada evento. Se lee en el momento de
        // registrar, asi que siempre es la identidad y la sesion de ese instante.
        auditoria.contexto = {
            val identidad = identityRepository.status.value.identity
            ContextoDeAuditoria(
                actor = identidad?.userId,
                tenant = identidad?.tenant,
                dispositivo = identidad?.deviceId,
                instancia = identidad?.appInstanceId,
                release = identidad?.release,
                sesion = identityRepository.sesionActual,
            )
        }
        incidentRepository.onIncidentSaved = { incidente ->
            evidenceUploader.reconcile()
            // El expediente sale cada vez que el incidente se guarda: al cerrarlo y
            // al anadirle evidencia despues (manifest-schema.md §5).
            manifestUploader.enqueue(incidente)
        }
        // Lo capturado sin sesion con AeriaOne —sin cobertura al desbloquear, o antes
        // de que llegase el token— sale en cuanto hay token.
        identityRepository.alAcreditarSesion = ::reanudarSubidas
        // Ciclo de vida de las credenciales (credential-lifecycle.md): lo que trae cada
        // sesion se guarda, y si un certificado esta por caducar se renueva con clave nueva.
        val renovacion = RenovacionDeCertificados(
            context = appContext,
            iam = iamClient,
            credential = credentialRepository,
            enrollment = enrollmentRepository,
            auditoria = auditoria,
        )
        identityRepository.alRecibirSesion = { sesion ->
            enrollmentRepository.guardarCas(sesion.cas)
            sesion.claveDeEvidencia?.let(enrollmentRepository::guardarClaveDeEvidencia)
            // Esta sesion ya se abrio con la clave nueva: la anterior sobra.
            renovacion.limpiarAnteriores()
            renovacion.renovarSiToca(sesion.credenciales)
        }
        // Se cifra para la clave de evidencia que manda AeriaOne; sin ella, la compilada.
        NexusKeyWrapper.recibida = { enrollmentRepository.claveDeEvidencia()?.let { it.kid to it.publicaPem } }
        identityRepository.alRetirarTerminal = ::destruirIdentidadLocal
        // Workflow 34: cerrar sesion deshace las ataduras con los perifericos. Sin
        // esto, una camara emparejada seguiria operando en nombre de un agente que
        // ya no esta de servicio.
        identityRepository.alCerrarSesion = { motivo ->
            // Soltar y no solo desatar: si el enlace sigue abierto, el telefono del
            // agente que se va retiene la W1 y el siguiente no puede cogerla.
            bodycamRepository.soltar(motivo)
            // Workflow 30: la boveda se sella con la sesion. Si no, quien coja el
            // telefono despues de desbloquearlo veria la evidencia abierta del agente
            // anterior, y sus copias descifradas seguirian en la cache.
            if (EvidenceVault.desbloqueada.value) {
                auditoria.registrar(TipoEvento.BOVEDA_CERRADA, listOf("reason" to motivo.name))
            }
            EvidenceVault.bloquear()
            vaultRepository.clearDecrypted()
        }
        // Lo hace latir RadioService mientras dure la sesion de turno (presence.md).
        val directo = DirectoDeSupervision(uploadConfig, bodycamRepository, agoraRepository).also { it.arrancar() }
        AvisoDeSubidasBodycam(appContext, bodycamRepository, agoraRepository.sosActive).arrancar()
        incidentesDeBodycam = IncidentesDeBodycamRepository(AnotacionesBackend(uploadConfig), locationRepository)
        actualizaciones = ActualizacionesRepository(appContext, algoEnMarcha())
        latidoDePresencia = LatidoDePresencia(
            appContext, uploadConfig, locationRepository, bodycamRepository, directo, actualizaciones,
        )
        vigilarCaducidad()
    }

    /**
     * Workflow 53: con la credencial caducada el telefono se bloquea, pero no en
     * mitad de una grabacion. Cuenta cualquier captura, la del telefono y la de los
     * perifericos: bloquear deshace la atadura con la bodycam.
     */
    private fun vigilarCaducidad() {
        val grabando = combine(
            incidentRepository.activeIncident,
            localEvidenceRepository.grabandoAudio,
            agoraRepository.sosActive,
            bodycamRepository.isRecording,
            gafasCommandRepository.grabando,
        ) { incidente, audio, sos, bodycam, gafas ->
            incidente?.isRecording == true || audio || sos || bodycam || gafas
        }
        vigilanteDeCaducidad = VigilanteDeCaducidad(identityRepository, auditoria, grabando)
        vigilanteDeCaducidad.arrancar()
    }

    /**
     * Grabacion, SOS, PTT o directo en marcha, aqui o en un periferico: entonces no se ofrece
     * instalar una actualizacion, que reinicia la app (app-updates.md §4).
     */
    private fun algoEnMarcha(): StateFlow<Boolean> {
        val capturando = combine(
            incidentRepository.activeIncident,
            localEvidenceRepository.grabandoAudio,
            gafasCommandRepository.grabando,
            bodycamRepository.isRecording,
            bodycamRepository.postGrabacionS,
        ) { incidente, audio, gafas, bodycam, postGrabacion ->
            incidente?.isRecording == true || audio || gafas || bodycam || postGrabacion != null
        }
        return combine(
            capturando,
            agoraRepository.sosActive,
            agoraRepository.pttPropioActivo,
            bodycamRepository.isStreaming,
        ) { captura, sos, ptt, directo ->
            !ActualizacionDeLaApp.puedeOfrecerse(captura, sos, ptt, directo)
        }.stateIn(CoroutineScope(SupervisorJob() + Dispatchers.Default), SharingStarted.Eagerly, true)
    }

    /**
     * El agente de la credencial instalada, para sellar la autoria de lo que se guarda.
     * Sus dos piezas se crean mas abajo en init(); solo se lee al guardar evidencia.
     */
    private fun agenteActual(): AutoriaDeEvidencia? {
        val userId = credentialRepository.agenteProvisionado() ?: return null
        return AutoriaDeEvidencia(userId, perfilDelAgente.actual()?.placa)
    }

    /** Reintenta la evidencia y los manifiestos que quedaron sin entregar. */
    fun reanudarSubidas() {
        evidenceUploader.resumePending()
        manifestUploader.resumePending()
    }

    /**
     * Destruye TODA la identidad local: la del terminal y la del agente.
     *
     * Van juntas siempre. El §13 lo exige al resetear ("reset must destroy /
     * invalidate old local identity") y dejarse una a medias es peor que no
     * borrar ninguna: el alta siguiente reutilizaria una clave vieja y no
     * probaria nada.
     */
    fun destruirIdentidadLocal() {
        enrollmentRepository.deshacerAlta()
        credentialRepository.borrarCredencial()
        pinLocal.borrar()
        // Tambien los identificadores: si se quedasen, un volcado de las
        // preferencias seguiria mostrando a que agente y a que terminal pertenecio
        // este telefono despues de haber destruido su identidad.
        identityRepository.deshacerAlta()
        // El QR apunta al servidor y al agente de la identidad que se acaba de destruir.
        almacenDeInvitacion.borrar()
        // El uid y la clave del canal eran de este alta.
        accesoAgora.olvidar()
    }
}
