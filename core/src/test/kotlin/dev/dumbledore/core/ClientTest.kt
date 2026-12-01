package dev.dumbledore.core

import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import javax.net.ssl.SSLHandshakeException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class ClientTest {
    private fun ok(text: String) = 200 to text

    @Test
    fun `pairs and then sends the token on every call`() = runBlocking {
        val seenAuth = mutableListOf<String?>()
        TestServer { method, path, auth, body ->
            seenAuth += auth
            when {
                path == "/v1/pair" -> {
                    assertTrue("\"code\":\"ABCDEFGHJK\"" in body && "\"device_name\":\"Pixel\"" in body, body)
                    ok("""{"token":"tok123","device_id":1,"server":{"name":"Dumbledore","version":"0.12.0","model":"qwen"}}""")
                }
                path == "/v1/status" -> ok("""{"name":"Dumbledore","version":"0.12.0","model":"qwen","device":"Pixel","extra":true}""")
                else -> 404 to """{"error":"Not found"}"""
            }
        }.use { server ->
            val anonymous = DumbledoreClient("127.0.0.1", server.port, server.fingerprint)
            val connection = anonymous.pair("ABCDEFGHJK", "Pixel")
            assertEquals("tok123", connection.token)
            assertEquals(null, seenAuth[0])

            val client = DumbledoreClient(connection)
            assertEquals("Pixel", client.status().device)
            assertEquals("Bearer tok123", seenAuth[1])
        }
    }

    @Test
    fun `refuses a server whose certificate is not the pinned one`() = runBlocking {
        TestServer { _, _, _, _ -> ok("{}") }.use { server ->
            val wrong = "00".repeat(32)
            val client = DumbledoreClient("127.0.0.1", server.port, wrong, "t")
            assertFailsWith<SSLHandshakeException> { client.status() }
            assertTrue(server.requests.isEmpty(), "no request may reach a server that failed the pin")
        }
    }

    @Test
    fun `refuses to call an authenticated endpoint before pairing`() = runBlocking {
        TestServer { _, _, _, _ -> ok("{}") }.use { server ->
            val client = DumbledoreClient("127.0.0.1", server.port, server.fingerprint)
            val error = assertFailsWith<ApiException> { client.status() }
            assertEquals(401, error.status)
            assertTrue(server.requests.isEmpty())
        }
    }

    @Test
    fun `turns server errors into readable exceptions`() = runBlocking {
        TestServer { _, _, _, _ -> 403 to """{"error":"That code is wrong or has expired."}""" }.use { server ->
            val client = DumbledoreClient("127.0.0.1", server.port, server.fingerprint)
            val error = assertFailsWith<ApiException> { client.pair("WRONG", "x") }
            assertEquals(403, error.status)
            assertEquals("That code is wrong or has expired.", error.message)
        }
        TestServer { _, _, _, _ -> 500 to "<html>oops</html>" }.use { server ->
            val client = DumbledoreClient("127.0.0.1", server.port, server.fingerprint, "t")
            assertEquals("The server answered 500", assertFailsWith<ApiException> { client.status() }.message)
        }
    }

    @Test
    fun `asks a question follows the job and answers an approval`() = runBlocking {
        var polls = 0
        val posted = mutableListOf<String>()
        TestServer { method, path, _, body ->
            when {
                method == "POST" && path == "/v1/ask" -> { posted += body; 202 to """{"job_id":"job-1"}""" }
                path == "/v1/jobs/job-1" -> {
                    polls++
                    when (polls) {
                        1 -> ok("""{"id":"job-1","status":"running","events":[]}""")
                        2 -> ok("""{"id":"job-1","status":"waiting_approval","pending_approval":{"id":"ap1","tool":"write_file","risk":"write","arguments":"path='a.txt'","warning":null}}""")
                        else -> ok("""{"id":"job-1","status":"done","answer":"Done.","events":[{"tool":"write_file","decision":"ask","approved":true,"ok":true,"summary":"Created a.txt"}]}""")
                    }
                }
                path == "/v1/jobs/job-1/approval" -> { posted += body; ok("""{"ok":true}""") }
                else -> 404 to """{"error":"Not found"}"""
            }
        }.use { server ->
            val client = DumbledoreClient("127.0.0.1", server.port, server.fingerprint, "t")
            val job = client.ask("create a.txt")
            assertEquals("job-1", job)
            val views = client.watchJob(job, pollMs = 10).toList()
            assertEquals(listOf("running", "waiting_approval", "done"), views.map { it.status })
            val pending = assertNotNull(views[1].pendingApproval)
            client.answerApproval(job, pending.id, true)
            assertEquals("Done.", views.last().answer)
            assertTrue(views.last().isFinished)
            assertTrue("\"question\":\"create a.txt\"" in posted[0])
            assertTrue("\"approval_id\":\"ap1\"" in posted[1] && "\"approve\":true" in posted[1], posted[1])
        }
    }

    @Test
    fun `reminders round trip`() = runBlocking {
        TestServer { method, path, _, body ->
            when {
                method == "GET" && path == "/v1/reminders" -> ok("""{"reminders":[{"id":2,"text":"call mom","due_ts":1.8e9,"status":"open"},{"id":3,"text":"someday","due_ts":null,"status":"open"}]}""")
                method == "GET" && path == "/v1/reminders?all=1" -> ok("""{"reminders":[]}""")
                method == "POST" && path == "/v1/reminders" -> { assertTrue("\"when\":\"tomorrow\"" in body && "\"text\":\"x\"" in body); 201 to """{"id":4,"created":true}""" }
                path == "/v1/reminders/due" -> ok("""{"due":[{"id":2,"text":"call mom","due_ts":1.0,"status":"open"}]}""")
                path == "/v1/reminders/2/done" || path == "/v1/reminders/2/dismiss" -> ok("""{"ok":true}""")
                path == "/v1/reminders/2/snooze" -> { assertTrue("\"until\":\"in 1 hour\"" in body); ok("""{"ok":true}""") }
                else -> 404 to """{"error":"Not found"}"""
            }
        }.use { server ->
            val client = DumbledoreClient("127.0.0.1", server.port, server.fingerprint, "t")
            val list = client.reminders()
            assertEquals(listOf("call mom", "someday"), list.map { it.text })
            assertEquals(null, list[1].dueTs)
            assertEquals(0, client.reminders(includeClosed = true).size)
            client.addReminder("x", "tomorrow")
            assertEquals(1, client.dueReminders().size)
            client.finish(2); client.dismiss(2); client.snooze(2, "in 1 hour")
        }
    }

    @Test
    fun `never puts unchecked ids into a url`() = runBlocking {
        TestServer { _, _, _, _ -> ok("{}") }.use { server ->
            val client = DumbledoreClient("127.0.0.1", server.port, server.fingerprint, "t")
            for (bad in listOf("../x", "a/b", "a?b", "a b", "")) {
                assertFailsWith<IllegalArgumentException> { client.job(bad) }
            }
            assertTrue(server.requests.isEmpty())
        }
    }

    @Test
    fun `connection does not print its token`() {
        val text = Connection("h", 8765, "FP", "super-secret-token").toString()
        assertTrue("super-secret-token" !in text)
    }

    @Test
    fun `a job that never finishes is given up on`() = runBlocking {
        TestServer { _, _, _, _ -> ok("""{"id":"j","status":"running"}""") }.use { server ->
            val client = DumbledoreClient("127.0.0.1", server.port, server.fingerprint, "t")
            val error = assertFailsWith<ApiException> { client.watchJob("j", pollMs = 5, maxMs = 30).toList() }
            assertEquals(408, error.status)
        }
    }
}
