package dev.dumbledore.core

import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

/**
 * Trusts exactly one certificate, identified by its SHA-256 fingerprint.
 *
 * The computer makes its own self-signed certificate and shows the fingerprint in the pairing
 * QR code, so no certificate authority is involved: either the server presents that certificate
 * or the connection fails.
 */
class PinnedTrustManager(fingerprintHex: String) : X509TrustManager {
    private val expected: ByteArray = hexToBytes(fingerprintHex.replace(":", ""))

    override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {
        throw CertificateException("This app does not accept client certificates")
    }

    override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
        val leaf = chain?.firstOrNull() ?: throw CertificateException("The server sent no certificate")
        val actual = MessageDigest.getInstance("SHA-256").digest(leaf.encoded)
        // Constant-time comparison; this is a secret-free value but there is no reason to leak timing.
        if (!MessageDigest.isEqual(actual, expected)) {
            throw CertificateException("The server's certificate is not the one you paired with")
        }
        leaf.checkValidity()
    }

    override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()

    companion object {
        fun hexToBytes(hex: String): ByteArray {
            require(hex.length % 2 == 0 && hex.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) {
                "Not a hexadecimal fingerprint"
            }
            return ByteArray(hex.length / 2) { hex.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
        }
    }
}

object PinnedTls {
    fun sslContext(fingerprintHex: String): SSLContext =
        SSLContext.getInstance("TLS").apply {
            init(null, arrayOf<TrustManager>(PinnedTrustManager(fingerprintHex)), null)
        }

    /** The pinned certificate is the identity, so the name in the URL does not need to match. */
    val hostnameVerifier = HostnameVerifier { _, _ -> true }
}
