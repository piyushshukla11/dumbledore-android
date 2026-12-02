package dev.dumbledore.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import javax.net.ssl.HttpsURLConnection

/** The server said no. [status] is the HTTP status; [message] is safe to show the user. */
class ApiException(val status: Int, message: String) : IOException(message)

/**
 * Talks to `dumbledore phone serve`. Every call checks the server's certificate against the
 * fingerprint from pairing, and nothing is sent over plain HTTP.
 */
class DumbledoreClient(
    private val host: String,
    private val port: Int,
    private val fingerprint: String,
    private val token: String? = null,
    private val connectTimeoutMs: Int = 8_000,
    private val readTimeoutMs: Int = 30_000,
) {
    constructor(connection: Connection) :
        this(connection.host, connection.port, connection.fingerprint, connection.token)

    private val json = Json { ignoreUnknownKeys = true }
    private val socketFactory = PinnedTls.sslContext(fingerprint).socketFactory

    private suspend fun call(
        method: String,
        path: String,
        body: JsonObject? = null,
        authenticated: Boolean = true,
    ): String = withContext(Dispatchers.IO) {
        val bracketed = if (':' in host) "[$host]" else host
        val connection = URI("https://$bracketed:$port$path").toURL().openConnection() as HttpsURLConnection
        try {
            connection.sslSocketFactory = socketFactory
            connection.hostnameVerifier = PinnedTls.hostnameVerifier
            connection.requestMethod = method
            connection.connectTimeout = connectTimeoutMs
            connection.readTimeout = readTimeoutMs
            connection.instanceFollowRedirects = false
            connection.setRequestProperty("Accept", "application/json")
            if (authenticated) {
                val secret = token ?: throw ApiException(401, "Not paired yet")
                connection.setRequestProperty("Authorization", "Bearer $secret")
            }
            if (body != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                connection.outputStream.use { it.write(body.toString().toByteArray()) }
            }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val text = stream?.use { readLimited(it) } ?: ""
            if (status !in 200..299) {
                val message = runCatching { json.decodeFromString<ErrorBody>(text).error }.getOrNull()
                throw ApiException(status, message?.takeIf { it.isNotBlank() } ?: "The server answered $status")
            }
            text
        } finally {
            connection.disconnect()
        }
    }

    private fun readLimited(stream: java.io.InputStream): String {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8_192)
        while (true) {
            val n = stream.read(buffer)
            if (n < 0) break
            out.write(buffer, 0, n)
            if (out.size() > MAX_RESPONSE_BYTES) throw IOException("The server's answer was too large")
        }
        return out.toString(Charsets.UTF_8)
    }

    private fun obj(vararg pairs: Pair<String, Any?>): JsonObject = JsonObject(
        pairs.filter { it.second != null }.associate { (key, value) ->
            key to when (value) {
                is Boolean -> JsonPrimitive(value)
                is Number -> JsonPrimitive(value)
                else -> JsonPrimitive(value.toString())
            }
        },
    )

    /** Swap the one-time code from the QR code for a long-lived token. */
    suspend fun pair(code: String, deviceName: String): Connection {
        val response = json.decodeFromString<PairResponse>(
            call("POST", "/v1/pair", obj("code" to code, "device_name" to deviceName), authenticated = false),
        )
        return Connection(host, port, fingerprint, response.token)
    }

    suspend fun status(): Status = json.decodeFromString(call("GET", "/v1/status"))

    suspend fun ask(question: String): String =
        json.decodeFromString<AskResponse>(call("POST", "/v1/ask", obj("question" to question))).jobId

    suspend fun job(id: String): JobView = json.decodeFromString(call("GET", "/v1/jobs/${segment(id)}"))

    suspend fun answerApproval(jobId: String, approvalId: String, approve: Boolean) {
        call("POST", "/v1/jobs/${segment(jobId)}/approval", obj("approval_id" to approvalId, "approve" to approve))
    }

    suspend fun cancel(jobId: String) {
        call("POST", "/v1/jobs/${segment(jobId)}/cancel")
    }

    suspend fun reminders(includeClosed: Boolean = false): List<Reminder> =
        json.decodeFromString<ReminderList>(call("GET", "/v1/reminders" + if (includeClosed) "?all=1" else "")).reminders

    suspend fun addReminder(text: String, whenText: String? = null) {
        call("POST", "/v1/reminders", obj("text" to text, "when" to whenText))
    }

    suspend fun dueReminders(): List<Reminder> =
        json.decodeFromString<DueList>(call("GET", "/v1/reminders/due")).due

    suspend fun finish(id: Int) {
        call("POST", "/v1/reminders/$id/done")
    }

    suspend fun dismiss(id: Int) {
        call("POST", "/v1/reminders/$id/dismiss")
    }

    suspend fun snooze(id: Int, until: String) {
        call("POST", "/v1/reminders/$id/snooze", obj("until" to until))
    }

    /** What the computer's scheduled automations found (protocol 1.1 and newer). */
    suspend fun inbox(unreadOnly: Boolean = false): List<InboxItem> =
        json.decodeFromString<InboxList>(call("GET", "/v1/inbox" + if (unreadOnly) "?unread=1" else "")).items

    suspend fun readInboxItem(id: Int): InboxItem =
        json.decodeFromString(call("POST", "/v1/inbox/$id/read"))

    /** Today's summary, written by the computer. */
    suspend fun brief(): String = json.decodeFromString<BriefBody>(call("GET", "/v1/brief")).brief

    /** Notes saved on the computer. Read-only: they are added and removed there. */
    suspend fun memory(): List<MemoryNote> =
        json.decodeFromString<MemoryList>(call("GET", "/v1/memory")).notes

    /** Ids come from the server; refuse anything that could change the shape of the URL. */
    private fun segment(value: String): String {
        require(value.isNotEmpty() && value.all { it.isLetterOrDigit() || it == '-' || it == '_' }) { "Bad id" }
        return value
    }

    companion object {
        const val MAX_RESPONSE_BYTES = 1_000_000
    }
}
