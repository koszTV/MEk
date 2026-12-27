package com.mek.app

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.security.KeyPairGenerator
import java.security.PublicKey
import java.security.cert.CertificateFactory
import java.util.Base64

/** Paczka podpisana prawdziwym skryptem wydania i kluczem z klucz.ps1 (jednorazowym). */
class PackTest {
    private lateinit var raw: ByteArray
    private lateinit var key: PublicKey

    @Before fun load() {
        val dir = System.getenv("MEK_FIXTURE")
        assumeTrue("Bez MEK_FIXTURE nie ma czego sprawdzać", dir != null)
        raw = File(dir, "pack.json").readBytes()
        key = CertificateFactory.getInstance("X.509").generateCertificate(File(dir, "cert.der").inputStream()).publicKey
    }

    @Test fun goodPackCarriesTheRealScripts() {
        val pack = Pack.open(raw, listOf(key))
        assertEquals(1, pack.find("messages").size)
        for (script in pack.scripts) assertEquals(File("../skrypty/${script.file}").readText(), script.code)
        assertTrue(pack.serial > 1_700_000_000L)
    }

    @Test fun foreignKeyIsRefused() {
        val other = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair().public
        assertThrows(IllegalArgumentException::class.java) { Pack.open(raw, listOf(other)) }
        assertThrows(IllegalArgumentException::class.java) { Pack.open(raw, emptyList()) }
    }

    @Test fun changedPackIsRefused() {
        val envelope = JSONObject(String(raw))
        val data = String(Base64.getDecoder().decode(envelope.getString("data"))).replaceFirst("use strict", "use Strict")
        envelope.put("data", Base64.getEncoder().encodeToString(data.toByteArray()))
        assertThrows(IllegalArgumentException::class.java) { Pack.open(envelope.toString().toByteArray(), listOf(key)) }
    }
}
