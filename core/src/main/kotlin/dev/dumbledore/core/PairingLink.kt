package dev.dumbledore.core

import java.net.URI
import java.net.URISyntaxException

/** What the QR code on the computer carries: where to connect, which certificate to trust, and a one-time code. */
data class PairingLink(
    val host: String,
    val port: Int,
    /** SHA-256 of the server certificate, 64 upper-case hex digits. */
    val fingerprint: String,
    val code: String,
) {
    companion object {
        private val HOST = Regex("^[A-Za-z0-9]([A-Za-z0-9.-]{0,251}[A-Za-z0-9])?$")
        private val IPV6 = Regex("^[0-9A-Fa-f:]{2,45}$")
        private val FINGERPRINT = Regex("^[0-9A-Fa-f]{64}$")
        private val CODE = Regex("^[A-Z0-9]{10}$")

        /** Returns null for anything that is not a well-formed link, so a bad QR code can never half-work. */
        fun parse(text: String): PairingLink? {
            val uri = try {
                URI(text.trim())
            } catch (_: URISyntaxException) {
                return null
            }
            if (uri.scheme != "dumbledore" || uri.host != "pair" && uri.authority != "pair") return null
            val query = (uri.rawQuery ?: return null).split('&').mapNotNull {
                val parts = it.split('=', limit = 2)
                if (parts.size == 2) parts[0] to java.net.URLDecoder.decode(parts[1], "UTF-8") else null
            }.toMap()

            val host = query["host"] ?: return null
            if (!HOST.matches(host) && !IPV6.matches(host)) return null
            val port = query["port"]?.toIntOrNull() ?: return null
            if (port !in 1024..65535) return null
            val fingerprint = query["fp"]?.takeIf { FINGERPRINT.matches(it) }?.uppercase() ?: return null
            val code = query["code"]?.uppercase()?.takeIf { CODE.matches(it) } ?: return null
            return PairingLink(host, port, fingerprint, code)
        }
    }
}
