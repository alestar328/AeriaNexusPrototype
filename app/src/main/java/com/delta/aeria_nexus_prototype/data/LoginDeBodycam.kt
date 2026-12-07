package com.delta.aeria_nexus_prototype.data

/**
 * Login de la W1 (transport.md §4.5, TOR 124 y 150): el PIN del agente en el telefono, antes
 * de abrir el Bluetooth, y el codigo de 6 digitos que la W1 ensena en su pantalla. Despues va
 * el BIND. El PIN no sale del telefono y el codigo nunca viaja de la W1 al telefono.
 *
 * Los tiempos son del reloj monotono del telefono (SystemClock.elapsedRealtime).
 */
sealed interface EstadoDelLogin {
    /** No se ha pedido en esta conexion. */
    data object Ninguno : EstadoDelLogin

    /** LOGIN_START enviado, sin respuesta todavia. */
    data object Pidiendo : EstadoDelLogin

    /**
     * La W1 ensena el codigo hasta [caducaEnMillis]. [necesitaPin]: el agente no ha dado el
     * PIN en esta conexion (reconexion sola), y hay que pedirselo antes del codigo.
     */
    data class CodigoEnPantalla(
        val caducaEnMillis: Long,
        val necesitaPin: Boolean,
        val codigoIncorrecto: Boolean = false,
    ) : EstadoDelLogin

    /** LOGIN_CODE enviado, sin respuesta todavia. */
    data object Comprobando : EstadoDelLogin

    /** Sesion abierta en la W1 hasta [hastaMillis]. */
    data class Abierto(val hastaMillis: Long) : EstadoDelLogin

    /**
     * Sin login. [motivo]: el de la W1 (`too_many`, `expired`...) o uno del telefono:
     * `skipped` (el agente lo salto), `not_supported` (W1 sin login), `session_expired`.
     */
    data class SinLogin(val motivo: String) : EstadoDelLogin
}

/** Lo que contesta la W1 a LOGIN_*, o lo que avisa sin pedirlo. */
sealed interface RespuestaDeLogin {
    data class Mostrado(val caducaEnS: Int) : RespuestaDeLogin
    data class NoHaceFalta(val quedanS: Int) : RespuestaDeLogin
    data class Ok(val quedanS: Int) : RespuestaDeLogin
    data class Fallo(val motivo: String) : RespuestaDeLogin
    data object Caducado : RespuestaDeLogin
    data object LogoutOk : RespuestaDeLogin
}

object LoginDeBodycam {

    /**
     * Exigencia del login. APAGADA hasta que el usuario la active tras probarla en los aparatos
     * (decision del 7-dic-2026). Apagada, el telefono hace el login pero ata la camara igual si
     * no llega: no se queda nadie sin bodycam mientras se prueba.
     */
    const val EXIGIDO = false

    const val LOGIN_START = "LOGIN_START"
    const val LOGOUT = "LOGOUT"

    /** Lo que dura el PIN dado al pulsar CONNECT: lo que tarda en conectar y llegar el codigo. */
    const val VALIDEZ_DEL_PIN_MILLIS = 2 * 60_000L

    fun leer(linea: String): RespuestaDeLogin? {
        val valor = linea.substringAfter(':', "")
        val segundos = valor.toIntOrNull() ?: 0
        return when {
            linea.startsWith("LOGIN_SHOWN:") -> RespuestaDeLogin.Mostrado(segundos)
            linea.startsWith("LOGIN_NOT_NEEDED:") -> RespuestaDeLogin.NoHaceFalta(segundos)
            linea.startsWith("LOGIN_OK:") -> RespuestaDeLogin.Ok(segundos)
            linea.startsWith("LOGIN_FAIL") -> RespuestaDeLogin.Fallo(valor.ifEmpty { "unknown" })
            linea == "LOGIN_EXPIRED" -> RespuestaDeLogin.Caducado
            linea == "LOGOUT_OK" -> RespuestaDeLogin.LogoutOk
            else -> null
        }
    }

    fun codigoValido(codigo: String): Boolean = codigo.length == 6 && codigo.all { it in '0'..'9' }

    /** El estado tras [respuesta]. [conPin]: el agente dio el PIN para esta conexion. */
    fun tras(actual: EstadoDelLogin, respuesta: RespuestaDeLogin, conPin: Boolean, ahoraMillis: Long): EstadoDelLogin =
        when (respuesta) {
            is RespuestaDeLogin.Mostrado ->
                EstadoDelLogin.CodigoEnPantalla(ahoraMillis + respuesta.caducaEnS * 1_000L, necesitaPin = !conPin)
            is RespuestaDeLogin.NoHaceFalta -> EstadoDelLogin.Abierto(ahoraMillis + respuesta.quedanS * 1_000L)
            is RespuestaDeLogin.Ok -> EstadoDelLogin.Abierto(ahoraMillis + respuesta.quedanS * 1_000L)
            // Con bad_code el mismo codigo sigue en pantalla: se puede volver a teclear.
            is RespuestaDeLogin.Fallo ->
                if (respuesta.motivo == "bad_code" && actual is EstadoDelLogin.CodigoEnPantalla) {
                    actual.copy(codigoIncorrecto = true)
                } else if (respuesta.motivo == "bad_code" && actual == EstadoDelLogin.Comprobando) {
                    // El plazo exacto ya no se sabe: la W1 dira expired si se pasa.
                    EstadoDelLogin.CodigoEnPantalla(ahoraMillis + 30_000L, necesitaPin = false, codigoIncorrecto = true)
                } else {
                    EstadoDelLogin.SinLogin(respuesta.motivo)
                }
            RespuestaDeLogin.Caducado -> EstadoDelLogin.SinLogin("session_expired")
            RespuestaDeLogin.LogoutOk -> EstadoDelLogin.SinLogin("logout")
        }

    /**
     * Lo que dice el campo `login` del STATUS (solo por v2). Corrige al telefono si se perdio
     * una linea: `ok` con `login_s` alarga la sesion abierta, `none` cierra la que creia abierta.
     */
    fun segunStatus(actual: EstadoDelLogin, login: String?, loginS: Int, ahoraMillis: Long): EstadoDelLogin = when {
        login == "ok" && loginS > 0 && actual is EstadoDelLogin.Abierto -> EstadoDelLogin.Abierto(ahoraMillis + loginS * 1_000L)
        login == "none" && actual is EstadoDelLogin.Abierto -> EstadoDelLogin.SinLogin("session_expired")
        else -> actual
    }

    /**
     * Si ya se puede mandar el BIND. Con la sesion abierta, siempre. Sin exigencia, tambien
     * cuando el login no va a llegar (W1 vieja, saltado o fallido). Mientras haya un codigo
     * en pantalla se espera al agente.
     */
    fun puedeAtar(estado: EstadoDelLogin, exigido: Boolean = EXIGIDO): Boolean = when (estado) {
        is EstadoDelLogin.Abierto -> true
        is EstadoDelLogin.SinLogin, EstadoDelLogin.Ninguno -> !exigido
        is EstadoDelLogin.CodigoEnPantalla, EstadoDelLogin.Pidiendo, EstadoDelLogin.Comprobando -> false
    }
}
