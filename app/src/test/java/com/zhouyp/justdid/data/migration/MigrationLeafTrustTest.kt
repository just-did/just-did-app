package com.zhouyp.justdid.data.migration

import java.io.ByteArrayInputStream
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.util.Base64
import org.junit.Assert.assertThrows
import org.junit.Test

class MigrationLeafTrustTest {
    @Test
    fun validatesOnlyPinnedLeafDer() {
        val leaf = cert(VALID_DER)
        val trust = MigrationLeafTrust(sha256(leaf.encoded))
        trust.checkServerTrusted(arrayOf(leaf), "EC")
        assertThrows(CertificateException::class.java) {
            MigrationLeafTrust(sha256(leaf.publicKey.encoded)).checkServerTrusted(arrayOf(leaf), "EC")
        }
        assertThrows(CertificateException::class.java) {
            trust.checkServerTrusted(arrayOf(cert(EXPIRED_DER), leaf), "EC")
        }
    }

    @Test
    fun refusesExpiredLeafEvenWithCorrectFingerprint() {
        val leaf = cert(EXPIRED_DER)
        assertThrows(CertificateException::class.java) {
            MigrationLeafTrust(sha256(leaf.encoded)).checkServerTrusted(arrayOf(leaf), "EC")
        }
    }

    private fun cert(der: String) = CertificateFactory.getInstance("X.509")
        .generateCertificate(ByteArrayInputStream(Base64.getDecoder().decode(der))) as X509Certificate

    private fun sha256(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes)
        .joinToString("") { "%02x".format(it.toInt() and 0xff) }

    companion object {
        // Public synthetic DER fixtures. Both use the same public key; no private key is retained.
        private const val VALID_DER = "MIIBQzCB66ADAgECAgEBMAoGCCqGSM49BAMCMCsxKTAnBgNVBAMMIEp1c3QgRGlkIHN5bnRoZXRpYyBtaWdyYXRpb24gVExTMCAXDTIwMDEwMTAwMDAwMFoYDzIwNTAwMTAxMDAwMDAwWjArMSkwJwYDVQQDDCBKdXN0IERpZCBzeW50aGV0aWMgbWlncmF0aW9uIFRMUzBZMBMGByqGSM49AgEGCCqGSM49AwEHA0IABL+OZM/QFb6P5hLmE8qqVHPhN+YapAhqasIm3BeCfbdHCcHyHzy4XTJ1EFQyzb5Yw7pN+8kTTGl+l1AFA6qTAOUwCgYIKoZIzj0EAwIDRwAwRAIgPajdz8Qp0cKwfnemfoz0XzE2mWYu419FmzUMIF0yGeICIDjwkRDsCvkxep34KmeX/tGEqK8B9x5iAN5qANWV/HPH"
        private const val EXPIRED_DER = "MIIBQzCB6aADAgECAgECMAoGCCqGSM49BAMCMCsxKTAnBgNVBAMMIEp1c3QgRGlkIHN5bnRoZXRpYyBtaWdyYXRpb24gVExTMB4XDTE5MDEwMTAwMDAwMFoXDTIwMDEwMTAwMDAwMFowKzEpMCcGA1UEAwwgSnVzdCBEaWQgc3ludGhldGljIG1pZ3JhdGlvbiBUTFMwWTATBgcqhkjOPQIBBggqhkjOPQMBBwNCAAS/jmTP0BW+j+YS5hPKqlRz4TfmGqQIamrCJtwXgn23RwnB8h88uF0ydRBUMs2+WMO6TfvJE0xpfpdQBQOqkwDlMAoGCCqGSM49BAMCA0kAMEYCIQCP/6GnghCdGKN6ejia0SwQJEwp5c6UcRjoQcNyzQPbBwIhALLDKle3pbsjnZ9cb26JpjnIBRKbhhm+oGSxAfN9F8+X"
    }
}
