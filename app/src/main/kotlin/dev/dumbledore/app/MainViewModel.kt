package dev.dumbledore.app

import android.app.Application
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.dumbledore.core.ApiException
import dev.dumbledore.core.Connection
import dev.dumbledore.core.DumbledoreClient
import dev.dumbledore.core.InboxItem
import dev.dumbledore.core.JobEvent
import dev.dumbledore.core.MemoryNote
import dev.dumbledore.core.PairingLink
import dev.dumbledore.core.PendingApproval
import dev.dumbledore.core.Reminder
import dev.dumbledore.core.watchJob
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.IOException
import javax.net.ssl.SSLException

data class ChatMessage(
    val fromUser: Boolean,
    val text: String,
    val failed: Boolean = false,
    /** The assistant ran out of steps, so this is its best effort. */
    val partial: Boolean = false,
)

data class UiState(
    val connection: Connection? = null,
    val computerName: String = "",
    val pairingPreview: PairingLink? = null,
    val messages: List<ChatMessage> = emptyList(),
    val working: Boolean = false,
    val progress: List<JobEvent> = emptyList(),
    val plan: List<String> = emptyList(),
    val supportsInbox: Boolean = false,
    val inbox: List<InboxItem> = emptyList(),
    val brief: String? = null,
    val notes: List<MemoryNote> = emptyList(),
    val pending: PendingApproval? = null,
    val reminders: List<Reminder> = emptyList(),
    val notice: String? = null,
)

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val store = ConnectionStore(app)
    private val _state = MutableStateFlow(UiState(connection = store.load()))
    val state: StateFlow<UiState> = _state.asStateFlow()

    private var activeJob: Job? = null
    private var activeJobId: String? = null

    private fun client(): DumbledoreClient? = _state.value.connection?.let { DumbledoreClient(it) }

    private fun explain(error: Throwable): String = when (error) {
        is ApiException -> if (error.status == 401) {
            "This phone is no longer paired. Pair it again."
        } else {
            error.message ?: "The server said no."
        }
        is SSLException -> "That is not the computer you paired with, so the connection was refused."
        is IOException -> "Could not reach your computer. Is `dumbledore phone serve` running, and are you on the same network?"
        else -> error.message ?: "Something went wrong."
    }

    fun dismissNotice() = _state.update { it.copy(notice = null) }

    // ---- pairing -----------------------------------------------------------

    /** A scanned QR code or a pasted link. Nothing is trusted until the user confirms it. */
    fun onLink(text: String) {
        val link = PairingLink.parse(text)
        _state.update {
            if (link == null) it.copy(notice = "That is not a Dumbledore pairing code.") else it.copy(pairingPreview = link)
        }
    }

    fun cancelPairing() = _state.update { it.copy(pairingPreview = null) }

    fun confirmPairing() {
        val link = _state.value.pairingPreview ?: return
        viewModelScope.launch {
            try {
                val name = listOfNotNull(Build.MANUFACTURER, Build.MODEL).joinToString(" ").ifBlank { "Android phone" }
                val connection = DumbledoreClient(link.host, link.port, link.fingerprint).pair(link.code, name)
                store.save(connection)
                scheduleReminderChecks(getApplication())
                _state.update { it.copy(connection = connection, pairingPreview = null, notice = "Paired.") }
                refreshStatus()
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                _state.update { it.copy(pairingPreview = null, notice = explain(e)) }
            }
        }
    }

    fun unpair() {
        activeJob?.cancel()
        store.clear()
        NotifiedStore(getApplication()).clear()
        NotifiedStore(getApplication(), "notified_inbox").clear()
        cancelReminderChecks(getApplication())
        _state.value = UiState(notice = "Unpaired. Also remove this phone with `dumbledore phone revoke` on your computer.")
    }

    fun refreshStatus() {
        val client = client() ?: return
        viewModelScope.launch {
            try {
                val status = client.status()
                _state.update { it.copy(computerName = status.name, supportsInbox = status.supportsInbox) }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                _state.update { it.copy(notice = explain(e)) }
            }
        }
    }

    // ---- asking ------------------------------------------------------------

    fun ask(question: String) {
        val client = client() ?: return
        val text = question.trim()
        if (text.isEmpty() || _state.value.working) return
        _state.update {
            it.copy(
                messages = it.messages + ChatMessage(true, text),
                working = true,
                progress = emptyList(),
                plan = emptyList(),
                pending = null,
            )
        }
        activeJob = viewModelScope.launch {
            try {
                val jobId = client.ask(text)
                activeJobId = jobId
                client.watchJob(jobId).collect { view ->
                    _state.update {
                        it.copy(progress = view.events, plan = view.plan, pending = view.pendingApproval)
                    }
                    if (view.isFinished) {
                        val reply = when {
                            view.status == "done" ->
                                ChatMessage(false, view.answer.ifBlank { "(no answer)" }, partial = view.partial)
                            view.status == "cancelled" -> ChatMessage(false, "Cancelled.", failed = true)
                            else -> ChatMessage(false, view.error ?: "The request failed.", failed = true)
                        }
                        _state.update { it.copy(messages = it.messages + reply) }
                    }
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                _state.update { it.copy(messages = it.messages + ChatMessage(false, explain(e), failed = true)) }
            } finally {
                activeJobId = null
                _state.update { it.copy(working = false, pending = null) }
            }
        }
    }

    fun answerApproval(approve: Boolean) {
        val client = client() ?: return
        val jobId = activeJobId ?: return
        val pending = _state.value.pending ?: return
        _state.update { it.copy(pending = null) }
        viewModelScope.launch {
            try {
                client.answerApproval(jobId, pending.id, approve)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                _state.update { it.copy(notice = explain(e)) }
            }
        }
    }

    fun cancelRequest() {
        val client = client() ?: return
        val jobId = activeJobId ?: return
        viewModelScope.launch {
            runCatching { client.cancel(jobId) }
        }
    }

    // ---- inbox, brief and notes (protocol 1.1) -----------------------------

    fun refreshInbox() {
        val client = client() ?: return
        viewModelScope.launch {
            try {
                val items = client.inbox()
                _state.update { it.copy(inbox = items) }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                // An older computer without an inbox is not an error worth shouting about.
                if (!(e is ApiException && e.status == 404)) _state.update { it.copy(notice = explain(e)) }
            }
        }
    }

    fun openInboxItem(id: Int) {
        val client = client() ?: return
        viewModelScope.launch {
            try {
                val item = client.readInboxItem(id)
                _state.update { state -> state.copy(inbox = state.inbox.map { if (it.id == id) item else it }) }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                _state.update { it.copy(notice = explain(e)) }
            }
        }
    }

    fun loadBrief() {
        val client = client() ?: return
        viewModelScope.launch {
            try {
                val text = client.brief()
                _state.update { it.copy(brief = text) }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                _state.update { it.copy(notice = explain(e)) }
            }
        }
    }

    fun closeBrief() = _state.update { it.copy(brief = null) }

    fun refreshNotes() {
        val client = client() ?: return
        viewModelScope.launch {
            try {
                val notes = client.memory()
                _state.update { it.copy(notes = notes) }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                if (!(e is ApiException && e.status == 404)) _state.update { it.copy(notice = explain(e)) }
            }
        }
    }

    // ---- reminders ---------------------------------------------------------

    fun refreshReminders() {
        val client = client() ?: return
        viewModelScope.launch {
            try {
                val items = client.reminders()
                _state.update { it.copy(reminders = items) }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                _state.update { it.copy(notice = explain(e)) }
            }
        }
    }

    fun addReminder(text: String, whenText: String) {
        val client = client() ?: return
        viewModelScope.launch {
            try {
                client.addReminder(text.trim(), whenText.trim().ifEmpty { null })
                refreshReminders()
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                _state.update { it.copy(notice = explain(e)) }
            }
        }
    }

    fun finishReminder(id: Int) {
        val client = client() ?: return
        viewModelScope.launch {
            try {
                client.finish(id)
                refreshReminders()
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                _state.update { it.copy(notice = explain(e)) }
            }
        }
    }
}
