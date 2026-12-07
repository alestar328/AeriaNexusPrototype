package com.delta.aeria_nexus_prototype.data

/** Donde se situa un SOS y de que aparato sale esa posicion (TOR 92). */
data class PosicionDelSos(
    val latitud: Double,
    val longitud: Double,
    val precisionM: Double?,
    /** `bodycam` (GNSS de la W1) o `phone`. */
    val fuente: String,
)

object PosicionesDelSos {

    /**
     * La del SOS de la bodycam: la de la W1 si tiene un fix valido (SOS_POS o el ultimo
     * STATUS, de menos de 10 min); si no, la del telefono que la lleva puesta. Null si
     * no hay ninguna: sin posicion se manda igual, nunca con un 0.0 inventado.
     */
    fun deBodycam(bodycam: PosicionDeBodycam?, latitudTelefono: Double?, longitudTelefono: Double?): PosicionDelSos? {
        if (bodycam != null) return PosicionDelSos(bodycam.latitud, bodycam.longitud, bodycam.precisionM, "bodycam")
        if (latitudTelefono == null || longitudTelefono == null) return null
        return PosicionDelSos(latitudTelefono, longitudTelefono, null, "phone")
    }
}
