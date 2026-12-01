package dev.dumbledore.core

import com.sun.net.httpserver.HttpsConfigurator
import com.sun.net.httpserver.HttpsServer
import java.io.File
import java.net.InetSocketAddress
import java.nio.file.Files
import java.security.KeyStore
import java.security.MessageDigest
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext

/** A tiny HTTPS server with a throwaway self-signed certificate, for exercising the client. */
class TestServer(private val handler: (method: String, path: String, auth: String?, body: String) -> Pair<Int, String>) : AutoCloseable {
    private val server: HttpsServer
    val port: Int
    val fingerprint: String
    val requests = mutableListOf<String>()

    init {
        val dir = Files.createTempDirectory("dumbledore-test").toFile()
        val store = File(dir, "store.p12")
        val keytool = File(System.getProperty("java.home"), "bin/keytool").absolutePath
        val process = ProcessBuilder(
            keytool, "-genkeypair", "-alias", "t", "-keyalg", "EC", "-groupname", "secp256r1",
            "-dname", "CN=localhost", "-validity", "30", "-storetype", "PKCS12",
            "-keystore", store.absolutePath, "-storepass", "changeit", "-keypass", "changeit",
        ).redirectErrorStream(true).start()
        check(process.waitFor() == 0) { process.inputStream.bufferedReader().readText() }

        val keys = KeyStore.getInstance("PKCS12").apply { store.inputStream().use { load(it, "changeit".toCharArray()) } }
        val cert = keys.getCertificate("t")
        fingerprint = MessageDigest.getInstance("SHA-256").digest(cert.encoded).joinToString("") { "%02X".format(it) }
        val kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(keys, "changeit".toCharArray()) }
        val context = SSLContext.getInstance("TLS").apply { init(kmf.keyManagers, null, null) }

        server = HttpsServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.httpsConfigurator = HttpsConfigurator(context)
        server.createContext("/") { exchange ->
            val body = exchange.requestBody.readBytes().decodeToString()
            val path = exchange.requestURI.toString()
            synchronized(requests) { requests += "${exchange.requestMethod} $path" }
            val (status, text) = handler(exchange.requestMethod, path, exchange.requestHeaders.getFirst("Authorization"), body)
            val bytes = text.toByteArray()
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(status, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        port = server.address.port
        dir.deleteRecursively()
    }

    override fun close() = server.stop(0)
}
