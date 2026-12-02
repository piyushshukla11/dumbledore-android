package dev.dumbledore.core

import kotlinx.coroutines.flow.last
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assumptions.assumeTrue
import java.io.File
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Talks to a real `dumbledore phone serve`. Skipped unless DUMBLEDORE_BIN points at the
 * `dumbledore` command (installed with the "phone" extra):
 *
 *     DUMBLEDORE_BIN=/path/to/dumbledore ./gradlew :core:test
 */
class RealServerTest {
    private val bin: String? = System.getenv("DUMBLEDORE_BIN")?.takeIf { it.isNotBlank() }

    private fun freePort(): Int = ServerSocket(0).use { it.localPort }

    private fun command(vararg args: String, dir: File, port: Int): ProcessBuilder =
        ProcessBuilder(listOf(bin!!) + args + listOf("--port", port.toString()))
            .redirectErrorStream(true)
            .apply {
                environment()["DUMBLEDORE_DATA_DIR"] = File(dir, "data").absolutePath
                environment()["DUMBLEDORE_ALLOWED_ROOTS"] = dir.absolutePath
                environment()["DUMBLEDORE_CONFIG_FILE"] = File(dir, "none.toml").absolutePath
                // No model is running in this test; make the failure quick and predictable.
                environment()["DUMBLEDORE_BASE_URL"] = "http://127.0.0.1:1/v1"
                directory(dir)
            }

    @Test
    fun `pairs with the real server and uses its api`() = runBlocking {
        assumeTrue(bin != null, "set DUMBLEDORE_BIN to run this test")
        val dir = Files.createTempDirectory("dumbledore-real").toFile()
        val port = freePort()

        val pairOutput = command("phone", "pair", "--address", "127.0.0.1", dir = dir, port = port)
            .start().let { it.inputStream.bufferedReader().readText().also { _ -> it.waitFor() } }
        val linkText = Regex("Link:\\s*(dumbledore://\\S+)").find(pairOutput)?.groupValues?.get(1)
        val link = assertNotNull(PairingLink.parse(linkText ?: ""), "no pairing link in: $pairOutput")

        val server = command("phone", "serve", dir = dir, port = port).start()
        try {
            repeat(100) {
                if (runCatching { Socket().use { s -> s.connect(InetSocketAddress("127.0.0.1", port), 100) } }.isSuccess) return@repeat
                Thread.sleep(100)
            }

            val anonymous = DumbledoreClient(link.host, link.port, link.fingerprint)
            val connection = anonymous.pair(link.code, "kotlin test")
            val client = DumbledoreClient(connection)
            val status = client.status()
            assertEquals("kotlin test", status.device)
            assertTrue(status.supportsInbox, "needs a Dumbledore with protocol 1.1")

            // The code works once.
            val reuse = runCatching { anonymous.pair(link.code, "again") }.exceptionOrNull()
            assertTrue(reuse is ApiException && reuse.status == 403, "reuse gave: $reuse")

            client.addReminder("call mom", "in 2 hours")
            val items = client.reminders()
            assertEquals(listOf("call mom"), items.map { it.text })
            assertNotNull(items[0].dueTs)
            client.finish(items[0].id)
            assertEquals(0, client.reminders().size)

            // Protocol 1.1: nothing in the inbox or memory yet, and a brief is available.
            assertEquals(0, client.inbox().size)
            assertEquals(0, client.memory().size)
            assertTrue(client.brief().contains("Reminders"))

            // No model is running, so the request must end in a clean error, not a hang.
            val job = client.ask("hello")
            val last = client.watchJob(job, pollMs = 200).last()
            assertEquals("error", last.status)
            assertTrue(!last.error.isNullOrBlank())
        } finally {
            server.destroy()
            server.waitFor()
            dir.deleteRecursively()
        }
    }
}
