package com.delta.aeria_nexus_prototype.data

/**
 * A quien suena este telefono por la radio (TOR 186 y 93; requisitos del usuario del
 * 14-sep-2026): cada agente oye a los demas, nunca a su propia bodycam ni a su propio
 * telefono, y un solo aparato por agente. Con la bodycam conectada suena ella y el
 * telefono calla; sin ella, suena el telefono.
 *
 * Su propia voz el telefono ya no la oye: Agora no devuelve lo que publica uno mismo.
 */
object EscuchaDelPtt {

    /**
     * True si este telefono debe reproducir el audio de [uid].
     *
     * [uidBodycamPropia] es la camara del agente aunque el enlace Bluetooth este caido:
     * su voz es la del propio agente, que la tiene al lado. [viendoDirecto] es un directo
     * que el agente ha abierto a proposito: ese se oye siempre, salvo el de su camara.
     */
    fun debeSonar(
        uid: Int,
        esBodycam: Boolean,
        uidBodycamPropia: Int?,
        bodycamConectada: Boolean,
        viendoDirecto: Boolean,
    ): Boolean = when {
        esBodycam && uid == uidBodycamPropia -> false
        viendoDirecto -> true
        else -> !bodycamConectada
    }
}
