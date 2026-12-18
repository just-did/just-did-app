package com.zhouyp.justdid.data.migration

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test

class MigrationPairingTest {
    private val task = "b0c2d174-5082-4d95-a5da-c221fe477ee5"
    private val hash = "a".repeat(64)
    private val token = "b".repeat(64)

    @Test
    fun acceptsCanonicalPrivateOriginsAndDoesNotRevealCredential() {
        for (host in listOf("10.20.30.40", "172.16.0.1", "172.31.4.5", "192.168.1.24")) {
            val pairing = MigrationPairing.parse(qr("https://" + host + ":56429"), MigrationRole.EXPORT)
            assertEquals(task, pairing.taskId)
            assertEquals(host, pairing.baseUrl.host)
            assertEquals(56429, pairing.baseUrl.port)
            assertEquals(MigrationRole.EXPORT, pairing.role)
            assertFalse(pairing.toString().contains(token))
        }
    }

    @Test
    fun rejectsNoncanonicalOrNonprivateEndpoints() {
        val invalid = listOf(
            "http://192.168.1.24:56429", "https://192.168.001.24:56429",
            "https://192.168.1.24", "https://192.168.1.24:0", "https://192.168.1.24:65536",
            "https://192.168.1.24:443/path", "https://192.168.1.24:443?z=1",
            "https://192.168.1.24:443#fragment", "https://user@192.168.1.24:443",
            "https://127.0.0.1:443", "https://172.32.0.1:443", "https://8.8.8.8:443",
            "https://[::1]:443", "https://localhost:443", "https://0xa000101:443",
        )
        invalid.forEach {
            val failure = assertThrows(IllegalArgumentException::class.java) {
                MigrationPairing.parse(qr(it), MigrationRole.EXPORT)
            }
            assertFalse(failure.toString().contains(token))
        }
    }

    @Test
    fun rejectsWrongRoleProtocolOpaqueIdAndCredentials() {
        for (raw in listOf(
            qr(role = "import"), qr().replace("Version\":1", "Version\":2"),
            qr().replace(task, "../other"), qr().replace(hash, hash.uppercase()),
            qr().replace(token, "short"), qr().replace("2099-12-18T10:20:30Z", "tomorrow"),
            qr() + "{}", "not-json",
        )) {
            assertThrows(IllegalArgumentException::class.java) {
                MigrationPairing.parse(raw, MigrationRole.EXPORT)
            }
        }
    }

    @Test
    fun receiptSessionCannotWriteOrRequestExport() {
        val pairing = MigrationPairing.parse(qr(role = "receipt"), MigrationRole.RECEIPT)
        MigrationApi(pairing).use { api ->
            assertThrows(IllegalArgumentException::class.java) { runBlocking { api.finish(hash) } }
            assertThrows(IllegalArgumentException::class.java) { runBlocking { api.getManifest() } }
        }
    }

    private fun qr(baseUrl: String = "https://192.168.1.24:56429", role: String = "export"): String =
        """{"protocolVersion":1,"taskId":"$task","role":"$role","baseUrl":"$baseUrl","tlsFingerprintSha256":"$hash","token":"$token","expiresAt":"2099-12-18T10:20:30Z"}"""
}
