package com.delta.aeria_nexus_prototype.data.identity

import com.delta.aeria_nexus_prototype.data.red.ConexionBackend
import com.delta.aeria_nexus_prototype.data.upload.UploadConfig
import java.io.IOException
import java.net.HttpURLConnection
import java.util.Base64
import org.json.JSONArray
import org.json.JSONObject

/**
 * El backend ha contestado que no, o no ha contestado. El mensaje se puede ensenar tal cual.
 *
 * [codigo] es el `code` estable del contrato (§5.7), por ejemplo `profile_suspended`.
 * Es por lo que se decide: el texto de `detail` puede cambiar de redaccion.
 */
class IamException(
    message: String,
    val codigo: String? = null,
    /**
     * El aparato al que se refiere el rechazo, si no es este telefono: la unidad de
     * `bwc_id` en una atadura o en su token de Agora. Null = el rechazo es del telefono.
     */
    val dispositivo: String? = null,
    /** El `detail` del backend tal cual, para ensenarlo sin el «AeriaOne answered...». */
    val detalle: String? = null,
) : Exception(message)

/**
 * Lo que devuelve el alta del telefono: el identificador lo decide el backend, no nosotros.
 *
 * [anclaDePerifericosPem] es la CA de dispositivos (`device_ca_pem`): la que firma a
 * este terminal y a las bodycams. [caDeAgentesPem] es `user_ca_pem`. Null si el
 * backend no las manda.
 */
data class AltaDeTerminal(
    val deviceId: String,
    val cadenaPem: String,
    val anclaDePerifericosPem: String?,
    val caDeAgentesPem: String?,
    val cas: CasDeConfianza = CasDeConfianza(),
    val claveDeEvidencia: ClaveDeEvidencia? = null,
)

/** Lo que devuelve el alta del agente. Las anclas viajan tambien aqui (ver [AltaDeTerminal]). */
data class AltaDeAgente(
    val cadenaPem: String,
    val anclaDePerifericosPem: String?,
    val caDeAgentesPem: String?,
    val perfil: PerfilRecibido?,
    val cas: CasDeConfianza = CasDeConfianza(),
    val claveDeEvidencia: ClaveDeEvidencia? = null,
)

/**
 * Las CA de confianza del tenant (credential-lifecycle.md §2.3). Tras rotar una CA hay
 * dos: la que emite (`device_ca_pem` / `user_ca_pem`) y la vieja, que sigue valiendo
 * hasta que caduque lo que firmo. Las listas traen todas, la emisora incluida. Vacias
 * si contesta un backend anterior al 2-nov-2026.
 */
data class CasDeConfianza(
    val dispositivosEmisora: String? = null,
    val dispositivos: List<String> = emptyList(),
    val agentesEmisora: String? = null,
    val agentes: List<String> = emptyList(),
)

/** `evidence_key` (credential-lifecycle.md §2.4): la publica para la que se cifra la evidencia. */
data class ClaveDeEvidencia(val kid: String, val publicaPem: String)

/** `credentials.user` / `credentials.device` de la sesion (§1.4). */
data class EstadoDeCertificado(val serial: String, val renovarObligado: Boolean)

data class CredencialesDeSesion(val agente: EstadoDeCertificado?, val terminal: EstadoDeCertificado?)

/** Lo que devuelve `POST iam/certificates/renew` (§1.2). */
data class CertificadoRenovado(val cadenaPem: String, val cas: CasDeConfianza)

/** Reto emitido por el backend. Se devuelve con su id: el backend solo acepta la respuesta a SU reto. */
class RetoEmitido(val id: String, val nonce: ByteArray, val emisor: String)

/**
 * [perfil] es null solo si contesta un backend anterior al 9-oct-2026, que no lo manda.
 *
 * [soloSos] marca la sesion restringida de un agente suspendido (iam-session.md §5.8):
 * su token solo vale para los avisos de SOS, y con el no se sube nada.
 */
data class SesionEmitida(
    val token: String,
    val caducaEnMillis: Long,
    val perfil: PerfilRecibido? = null,
    val soloSos: Boolean = false,
    val credenciales: CredencialesDeSesion? = null,
    val cas: CasDeConfianza = CasDeConfianza(),
    val claveDeEvidencia: ClaveDeEvidencia? = null,
)

/**
 * Las llamadas al IAM de AeriaOne. Contrato: `aeria-contracts/iam-session.md` §4 y §5.
 *
 * Sustituye a los scripts `tools/alta-*.sh` y `tools/reto.sh`, que hacian de backend
 * por adb. Aqui solo hay transporte: quien firma es el Keystore y quien decide que se
 * firma son los repositorios de identidad.
 *
 * Todas las llamadas son **bloqueantes**: quien llame tiene que estar ya en
 * `Dispatchers.IO`.
 */
class IamClient(private val config: UploadConfig) {

    /** Sin `api_url` (del QR de alta, o de upload.conf en depuracion) no hay backend al que hablar. */
    fun configurado(): Boolean = config.apiUrl().isNotBlank()

    /** Solo en depuracion: el servidor lo fija upload.conf y se puede dar de alta sin QR. */
    fun servidorDesdeFichero(): Boolean = config.apiDesdeFichero()

    /** `POST iam/devices/enroll`. La postura se informa, no se decide: la valora el backend. */
    fun enrolarTerminal(
        csrPem: String,
        atributos: DeviceAttributes,
        postura: DevicePosture,
    ): AltaDeTerminal {
        val cuerpo = JSONObject()
            .put("csr_pem", csrPem)
            .put("device_kind", "phone")
            .put("attributes", atributosEnJson(atributos))
            .put("posture", posturaEnJson(postura))
        val respuesta = post("iam/devices/enroll", cuerpo, esperado = HttpURLConnection.HTTP_CREATED)
        return AltaDeTerminal(
            deviceId = respuesta.getString("device_id"),
            cadenaPem = cadenaPem(respuesta),
            anclaDePerifericosPem = anclaDePerifericos(respuesta),
            caDeAgentesPem = caDeAgentes(respuesta),
            cas = casDe(respuesta),
            claveDeEvidencia = claveDeEvidenciaDe(respuesta),
        )
    }

    /**
     * `POST iam/users/enroll`. Devuelve la cadena del certificado del agente en PEM.
     *
     * [firmaDelTerminal] tiene que ser la firma sobre los bytes UTF-8 de [csrPem] tal
     * cual se envia: el backend verifica ese texto exacto, no el DER del CSR.
     *
     * [codigoDeAlta] es el `code` del QR (§4.4). Null en el reintento idempotente,
     * que no lo necesita, y en las altas sin QR.
     */
    fun enrolarAgente(
        csrPem: String,
        userId: String,
        deviceId: String,
        firmaDelTerminal: ByteArray,
        codigoDeAlta: String? = null,
    ): AltaDeAgente {
        val cuerpo = JSONObject()
            .put("csr_pem", csrPem)
            .put("user_id", userId)
            .put("device_id", deviceId)
            .put("device_signature", Base64.getEncoder().encodeToString(firmaDelTerminal))
        codigoDeAlta?.let { cuerpo.put("enrollment_code", it) }
        // 200 es la misma credencial entregada otra vez: el 201 de un intento anterior
        // se perdio y se repite con el mismo par de claves (§4.2).
        val respuesta = post(
            "iam/users/enroll",
            cuerpo,
            esperado = HttpURLConnection.HTTP_CREATED,
            tambienVale = HttpURLConnection.HTTP_OK,
        )
        return AltaDeAgente(
            cadenaPem = cadenaPem(respuesta),
            anclaDePerifericosPem = anclaDePerifericos(respuesta),
            caDeAgentesPem = caDeAgentes(respuesta),
            perfil = perfilDe(respuesta),
            cas = casDe(respuesta),
            claveDeEvidencia = claveDeEvidenciaDe(respuesta),
        )
    }

    /** `POST iam/challenge`. El nonce lo genera el servidor, que es lo que da frescura a la firma. */
    fun pedirReto(proposito: PropositoDelReto, sujeto: String): RetoEmitido {
        val cuerpo = JSONObject()
            .put("purpose", proposito.name)
            .put("subject_id", sujeto)
        val respuesta = post("iam/challenge", cuerpo, esperado = HttpURLConnection.HTTP_OK)
        return RetoEmitido(
            id = respuesta.getString("challenge_id"),
            nonce = Base64.getDecoder().decode(respuesta.getString("challenge")),
            emisor = respuesta.optString("issuer", "AeriaOne"),
        )
    }

    /**
     * `POST iam/session`: cambia la firma del reto por el token de la sesion.
     *
     * Con [soloSos] se pide la sesion restringida que AeriaOne concede a un agente
     * suspendido. Si entretanto lo han reactivado, el backend ignora la peticion y
     * devuelve una sesion completa: por eso se mira la respuesta y no lo que se pidio.
     */
    fun abrirSesion(
        reto: RetoEmitido,
        firma: ByteArray,
        deviceId: String,
        appInstanceId: String,
        appVersion: String,
        soloSos: Boolean = false,
    ): SesionEmitida {
        val codificador = Base64.getEncoder()
        val cuerpo = JSONObject()
            .put("challenge_id", reto.id)
            .put("nonce", codificador.encodeToString(reto.nonce))
            .put("signature", codificador.encodeToString(firma))
            .put("device_id", deviceId)
            .put("app_instance_id", appInstanceId)
            .put("app_version", appVersion)
        if (soloSos) cuerpo.put("sos_only", true)
        val respuesta = post("iam/session", cuerpo, esperado = HttpURLConnection.HTTP_OK)
        val segundos = respuesta.getLong("expires_in")
        return SesionEmitida(
            token = respuesta.getString("access_token"),
            caducaEnMillis = System.currentTimeMillis() + segundos * 1_000,
            perfil = perfilDe(respuesta),
            soloSos = respuesta.optString("restricted").isNotBlank(),
            credenciales = credencialesDe(respuesta),
            cas = casDe(respuesta),
            claveDeEvidencia = claveDeEvidenciaDe(respuesta),
        )
    }

    /**
     * `POST iam/certificates/renew` (credential-lifecycle.md §1.2). Publico: lo autentica
     * [firma], hecha con la clave VIGENTE sobre `nonce || csr_der`; el CSR va firmado con
     * la nueva. Repetir la misma peticion devuelve el mismo certificado.
     */
    fun renovarCertificado(
        reto: RetoEmitido,
        tipo: String,
        sujeto: String,
        serieActual: String,
        csrPem: String,
        firma: ByteArray,
    ): CertificadoRenovado {
        val codificador = Base64.getEncoder()
        val cuerpo = JSONObject()
            .put("challenge_id", reto.id)
            .put("nonce", codificador.encodeToString(reto.nonce))
            .put("kind", tipo)
            .put("subject_cn", sujeto)
            .put("current_serial", serieActual)
            .put("csr_pem", csrPem)
            .put("signature", codificador.encodeToString(firma))
        val respuesta = post("iam/certificates/renew", cuerpo, esperado = HttpURLConnection.HTTP_OK)
        return CertificadoRenovado(cadenaPem = cadenaPem(respuesta), cas = casDe(respuesta))
    }

    /**
     * `POST iam/session/logout`: el backend invalida el token aunque aun no haya caducado.
     *
     * Con [cerrarAtaduras] cierra antes, en la misma peticion, las ataduras con camara
     * de este agente desde este terminal (§5.4). Solo al cerrar la sesion de verdad:
     * al renovar el token a mitad de turno la camara sigue siendo del agente.
     */
    fun cerrarSesion(token: String, cerrarAtaduras: Boolean = false) {
        val cuerpo = JSONObject()
        if (cerrarAtaduras) cuerpo.put("end_bindings", true)
        post("iam/session/logout", cuerpo, esperado = HttpURLConnection.HTTP_NO_CONTENT, token = token)
    }

    /**
     * `POST iam/bindings` (§6.1): deja escrito en AeriaOne que camara lleva el agente.
     * El agente y el terminal los saca el backend de la sesion, no del cuerpo.
     *
     * Devuelve el `binding_id` del backend: un UUID suyo, distinto del `BIND-…` de la
     * declaracion firmada, y el que pide [terminarAtadura]. Contesta 200 en vez de
     * 201 si esa misma atadura ya estaba registrada, y vale igual.
     */
    fun registrarAtadura(token: String, atadura: BindingActivo): String {
        val cuerpo = JSONObject()
            .put("peripheral_id", atadura.bwcId)
            .put("declaration_id", atadura.bindingId)
            .put("expires_at", atadura.caducaEn)
        val respuesta = post(
            "iam/bindings",
            cuerpo,
            esperado = HttpURLConnection.HTTP_CREATED,
            tambienVale = HttpURLConnection.HTTP_OK,
            token = token,
        )
        // Un 200 repite una declaracion ya registrada sin reactivarla: si ya no esta
        // activa, la atadura no vale y la camara no tendra acceso a Agora con ella.
        val estado = respuesta.optString("state")
        if (estado.isNotEmpty() && estado != "active") {
            throw IamException("Binding no longer active: $estado", codigo = CODIGO_ATADURA_INACTIVA)
        }
        return respuesta.getString("binding_id")
    }

    /** `POST iam/bindings/<id>/end` (§6.2). Repetirlo no falla. */
    fun terminarAtadura(token: String, idEnBackend: String) {
        post("iam/bindings/$idEnBackend/end", JSONObject(), esperado = HttpURLConnection.HTTP_OK, token = token)
    }

    /**
     * `PUT iam/me/bodycam-pin` (transport.md §4.6): el agente fija el PIN con el que entra en
     * la bodycam sin telefono. No es el PIN del telefono. 400 `weak_pin` si es debil.
     */
    fun fijarPinDeBodycam(pin: String): PinDeBodycam {
        val token = config.token() ?: throw IamException("No session with AeriaOne: unlock the app and try again")
        val respuesta = post(
            "iam/me/bodycam-pin",
            JSONObject().put("pin", pin),
            esperado = HttpURLConnection.HTTP_OK,
            token = token,
            metodo = "PUT",
        )
        return PinDeBodycam.desdeJson(respuesta)
    }

    private fun post(
        ruta: String,
        cuerpo: JSONObject,
        esperado: Int,
        token: String? = null,
        tambienVale: Int? = null,
        metodo: String = "POST",
    ): JSONObject {
        if (!configurado()) throw IamException("No AeriaOne server configured: scan the enrollment QR")
        val conexion = ConexionBackend.abrir(config.apiUrl() + ruta)
        try {
            conexion.requestMethod = metodo
            conexion.connectTimeout = TIMEOUT_MILLIS
            conexion.readTimeout = TIMEOUT_MILLIS
            conexion.doOutput = true
            conexion.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            conexion.setRequestProperty("Accept", "application/json")
            token?.let { conexion.setRequestProperty("Authorization", "Bearer $it") }
            conexion.outputStream.use { it.write(cuerpo.toString().toByteArray(Charsets.UTF_8)) }

            val codigo = conexion.responseCode
            val flujo = if (codigo < 400) conexion.inputStream else conexion.errorStream
            val texto = flujo?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (codigo != esperado && codigo != tambienVale) {
                val motivo = motivoDe(texto)
                throw IamException("AeriaOne answered $codigo: $motivo", codigoDeError(texto), dispositivoDe(texto), motivo)
            }
            return if (texto.isBlank()) JSONObject() else JSONObject(texto)
        } catch (e: IOException) {
            throw IamException("AeriaOne unreachable: ${e.message}")
        } finally {
            conexion.disconnect()
        }
    }

    /**
     * El `detail` del backend es lo que explica el rechazo ("Dispositivo no enrolado",
     * "Sujeto desconocido"...). Los errores de validacion de DRF no lo traen y llegan
     * como un objeto por campo; en ese caso se ensena el cuerpo recortado.
     */
    private fun motivoDe(texto: String): String {
        val detalle = runCatching { JSONObject(texto).optString("detail") }.getOrNull()
        return detalle?.takeIf { it.isNotBlank() } ?: texto.take(MAXIMO_MOTIVO)
    }

    /** `profile` (§5.3): nombre, rango, placa y unidad del agente, iguales en el alta y en la sesion. */
    private fun perfilDe(respuesta: JSONObject): PerfilRecibido? =
        respuesta.optJSONObject("profile")?.let(PerfilDelAgente::desdeJson)

    private fun dispositivoDe(texto: String): String? =
        runCatching { JSONObject(texto).optString("device_id") }.getOrNull()?.takeIf { it.isNotBlank() }

    private fun codigoDeError(texto: String): String? =
        runCatching { JSONObject(texto).optString("code") }.getOrNull()?.takeIf { it.isNotBlank() }

    /** Certificado emitido seguido de su cadena, que es lo que instala el Keystore. */
    private fun cadenaPem(respuesta: JSONObject): String {
        val cadena: JSONArray = respuesta.optJSONArray("chain_pem") ?: JSONArray()
        val intermedios = (0 until cadena.length()).map { cadena.getString(it) }
        return (listOf(respuesta.getString("certificate_pem")) + intermedios).joinToString("\n")
    }

    /**
     * `device_ca_pem`: la CA de dispositivos del tenant, la misma que firma a la W1
     * cuando se da de alta. Es la que el telefono necesita para aceptarla al emparejar.
     */
    private fun anclaDePerifericos(respuesta: JSONObject): String? =
        respuesta.optString("device_ca_pem").takeIf { it.isNotBlank() }

    /** `user_ca_pem`: la CA que firma las credenciales de los agentes. */
    private fun caDeAgentes(respuesta: JSONObject): String? =
        respuesta.optString("user_ca_pem").takeIf { it.isNotBlank() }

    private fun casDe(respuesta: JSONObject) = CasDeConfianza(
        dispositivosEmisora = anclaDePerifericos(respuesta),
        dispositivos = textos(respuesta.optJSONArray("device_ca_pems")),
        agentesEmisora = caDeAgentes(respuesta),
        agentes = textos(respuesta.optJSONArray("user_ca_pems")),
    )

    private fun textos(lista: JSONArray?): List<String> =
        if (lista == null) emptyList()
        else (0 until lista.length()).map { lista.optString(it) }.filter { it.isNotBlank() }

    private fun claveDeEvidenciaDe(respuesta: JSONObject): ClaveDeEvidencia? {
        val clave = respuesta.optJSONObject("evidence_key") ?: return null
        val kid = clave.optString("kid").takeIf { it.isNotBlank() } ?: return null
        val pem = clave.optString("public_key_pem").takeIf { it.isNotBlank() } ?: return null
        return ClaveDeEvidencia(kid, pem)
    }

    private fun credencialesDe(respuesta: JSONObject): CredencialesDeSesion? {
        val bloque = respuesta.optJSONObject("credentials") ?: return null
        fun estado(nombre: String) = bloque.optJSONObject(nombre)?.let {
            EstadoDeCertificado(serial = it.optString("serial"), renovarObligado = it.optBoolean("renew_required"))
        }
        return CredencialesDeSesion(agente = estado("user"), terminal = estado("device"))
    }

    /**
     * Solo el aparato y nuestra app: el `android_id` del contrato no se manda porque
     * identifica a la persona fuera de AeriaOne, y el §15 limita el alta a lo que hace
     * falta para proteger el servicio.
     */
    private fun atributosEnJson(atributos: DeviceAttributes) = JSONObject()
        .put("model", atributos.model)
        .put("manufacturer", atributos.manufacturer)
        .put("os_version", atributos.androidRelease)
        .put("sdk_int", atributos.sdkInt)
        .put("security_patch", atributos.securityPatch)
        .put("build_fingerprint", atributos.buildFingerprint)
        .put("app_package", atributos.appPackage)
        .put("app_version", atributos.appVersion)
        .put("app_signer_sha256", atributos.appSignerSha256)

    private fun posturaEnJson(postura: DevicePosture) = JSONObject()
        .put("keystore_available", postura.keystoreDisponible)
        .put("declared_key_protection", postura.capacidadDeclarada.name)
        .put("tampering_indicators", JSONArray(postura.indiciosDeManipulacion))
        .put("emulator", postura.esEmulador)

    companion object {
        /** El `declaration_id` ya es de otra atadura (409): reenviarlo no cambia nada. */
        const val CODIGO_DECLARACION_EN_USO = "declaration_id_in_use"

        /** Propio del telefono: el 200 trajo una atadura que ya no esta activa. */
        const val CODIGO_ATADURA_INACTIVA = "binding_not_active"

        private const val TIMEOUT_MILLIS = 15_000
        private const val MAXIMO_MOTIVO = 200
    }
}
