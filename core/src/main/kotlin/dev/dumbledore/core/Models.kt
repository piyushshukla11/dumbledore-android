package dev.dumbledore.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class ServerInfo(val name: String = "", val version: String = "", val model: String = "")

@Serializable
data class PairResponse(
    val token: String,
    @SerialName("device_id") val deviceId: Int,
    val server: ServerInfo = ServerInfo(),
)

@Serializable
data class Status(
    val name: String = "",
    val version: String = "",
    val model: String = "",
    val device: String = "",
)

@Serializable
data class PendingApproval(
    val id: String,
    val tool: String,
    val risk: String,
    val arguments: String = "",
    val warning: String? = null,
)

@Serializable
data class JobEvent(
    val tool: String,
    val decision: String,
    val approved: Boolean,
    val ok: Boolean,
    val summary: String = "",
)

@Serializable
data class JobView(
    val id: String,
    val status: String,
    val answer: String = "",
    val error: String? = null,
    val events: List<JobEvent> = emptyList(),
    @SerialName("pending_approval") val pendingApproval: PendingApproval? = null,
) {
    val isFinished: Boolean get() = status == "done" || status == "error" || status == "cancelled"
}

@Serializable
data class Reminder(
    val id: Int,
    val text: String,
    @SerialName("due_ts") val dueTs: Double? = null,
    val status: String = "open",
)

@Serializable
internal data class AskResponse(@SerialName("job_id") val jobId: String)

@Serializable
internal data class ReminderList(val reminders: List<Reminder> = emptyList())

@Serializable
internal data class DueList(val due: List<Reminder> = emptyList())

@Serializable
internal data class ErrorBody(val error: String = "")

/** Where a paired phone connects, and the secret that proves it is paired. */
@Serializable
data class Connection(
    val host: String,
    val port: Int,
    val fingerprint: String,
    val token: String,
) {
    // Keeps the token out of logs and crash reports.
    override fun toString(): String = "Connection(host=$host, port=$port)"
}
