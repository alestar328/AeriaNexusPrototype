package com.delta.aeria_nexus_prototype.data.upload

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OrigenDeSubidaTest {

    private val base = "https://nexus.aeriaone.com/files/"

    private fun acepta(destino: String, conBase: String = base) =
        OrigenDeSubida.resolver(conBase, destino)?.toString()

    @Test
    fun `acepta una Location relativa o absoluta del mismo origen`() {
        assertEquals("https://nexus.aeriaone.com/files/abc", acepta("/files/abc"))
        assertEquals("https://nexus.aeriaone.com/files/abc", acepta("abc"))
        assertEquals("https://nexus.aeriaone.com/otra/abc", acepta("https://nexus.aeriaone.com/otra/abc"))
    }

    @Test
    fun `el host no distingue mayusculas y el puerto por defecto es el mismo escrito o no`() {
        assertEquals("https://NEXUS.AeriaOne.com/files/a", acepta("https://NEXUS.AeriaOne.com/files/a"))
        assertEquals("https://nexus.aeriaone.com:443/a", acepta("https://nexus.aeriaone.com:443/a"))
        assertEquals("http://10.0.0.2/a", acepta("http://10.0.0.2/a", "http://10.0.0.2:80/files/"))
        assertEquals("http://[::1]:1080/a", acepta("http://[::1]:1080/a", "http://[::1]:1080/files/"))
    }

    @Test
    fun `rechaza otro esquema, host, subdominio o puerto`() {
        listOf(
            "http://nexus.aeriaone.com/files/a",
            "http://nexus.aeriaone.com:443/files/a",
            "https://nexus.aeriaone.com:8443/files/a",
            "https://otro.test/files/a",
            "https://aeriaone.com/files/a",
            "https://a.nexus.aeriaone.com/files/a",
            "https://nexus.aeriaone.com.otro.test/files/a",
            "//otro.test/files/a",
            "ftp://nexus.aeriaone.com/files/a",
            "javascript:alert(1)",
        ).forEach { assertNull(it, acepta(it)) }
    }

    @Test
    fun `rechaza usuario o contrasena, tambien en la base`() {
        listOf(
            "https://u@nexus.aeriaone.com/a",
            "https://u:p@nexus.aeriaone.com/a",
            "https://@nexus.aeriaone.com/a",
            "https://nexus.aeriaone.com@otro.test/a",
        ).forEach { assertNull(it, acepta(it)) }
        assertNull(acepta("/files/a", "https://u:p@nexus.aeriaone.com/files/"))
    }

    @Test
    fun `rechaza lo que cada cliente podria leer de otra manera`() {
        listOf(
            "",
            "   ",
            "https:///files/a",
            "https://nexus.aeriaone.com\\@otro.test/a",
            "\\\\otro.test\\a",
            "https://otro.test\\.nexus.aeriaone.com/a",
            "/files\\a",
            "https://nexus.aeriaone.com/a\r\nX: 1",
            "https://nexus.aeriaone.com /a",
            "https://[::1/a",
            "https://nexus.aeriaone.com:puerto/a",
        ).forEach { assertNull(it, acepta(it)) }
        assertNull(acepta("/files/a", "no es una url"))
    }
}
