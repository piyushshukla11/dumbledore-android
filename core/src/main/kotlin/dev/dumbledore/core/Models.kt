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
    /** "1.0" servers do not send this; 1.1 adds the inbox, the brief and saved notes. */
    val protocol: String = "1.0",
) {
    val supportsInbox: Boolean get() = protocol != "1.0"
}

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
    val plan: List<String> = emptyList(),
    /** True when the answer is the best effort after the assistant ran out of steps. */
    val partial: Boolean = false,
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
data class InboxItem(
    val id: Int,
    val ts: Double = 0.0,
    val rule: String = "",
    val title: String,
    val body: String = "",
    val read: Boolean = false,
)

@Serializable
data class MemoryNote(
    val id: Int,
    val kind: String = "fact",
    val text: String,
    val pinned: Boolean = false,
)

@Serializable
internal data class InboxList(val items: List<InboxItem> = emptyList())

@Serializable
internal data class BriefBody(val brief: String = "")

@Serializable
internal data class MemoryList(val notes: List<MemoryNote> = emptyList())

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
