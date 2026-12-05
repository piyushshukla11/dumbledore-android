package dev.dumbledore.app.ui

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import dev.dumbledore.app.ChatMessage
import dev.dumbledore.app.MainViewModel
import dev.dumbledore.core.PendingApproval
import dev.dumbledore.core.Reminder
import java.text.DateFormat
import java.util.Date

@Composable
fun DumbledoreRoot(viewModel: MainViewModel) {
    val state by viewModel.state.collectAsState()
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(state.notice) {
        state.notice?.let {
            snackbar.showSnackbar(it)
            viewModel.dismissNotice()
        }
    }

    Scaffold(snackbarHost = { SnackbarHost(snackbar) }) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            if (state.connection == null) {
                PairScreen(viewModel)
            } else {
                HomeScreen(viewModel)
            }
        }
    }

    state.pairingPreview?.let { link ->
        AlertDialog(
            onDismissRequest = viewModel::cancelPairing,
            title = { Text("Pair with this computer?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Address: ${link.host}:${link.port}")
                    Text("Certificate fingerprint (first 16 digits):")
                    Text(link.fingerprint.take(16).chunked(4).joinToString(" "), fontFamily = FontFamily.Monospace)
                    Text("Only continue if you started this on your own computer just now.")
                }
            },
            confirmButton = { Button(onClick = viewModel::confirmPairing) { Text("Pair") } },
            dismissButton = { TextButton(onClick = viewModel::cancelPairing) { Text("Cancel") } },
        )
    }
}

@Composable
private fun PairScreen(viewModel: MainViewModel) {
    val context = LocalContext.current
    var pasted by rememberSaveable { mutableStateOf("") }

    Column(
        Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
    ) {
        Text("Dumbledore", style = MaterialTheme.typography.headlineLarge)
        Text(
            "Your assistant runs on your own computer. This app only talks to it, " +
                "and only after you pair it.",
        )
        Text("On the computer: install Dumbledore with its phone extra (see this app's README), then run\n  dumbledore phone serve --host 0.0.0.0\n  dumbledore phone pair", fontFamily = FontFamily.Monospace)
        Button(onClick = { scanQr(context, viewModel) }, modifier = Modifier.fillMaxWidth()) { Text("Scan the QR code") }
        Text("or paste the link")
        OutlinedTextField(
            value = pasted,
            onValueChange = { pasted = it },
            label = { Text("dumbledore://pair?...") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedButton(
            onClick = { viewModel.onLink(pasted) },
            enabled = pasted.isNotBlank(),
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Use this link") }
    }
}

private fun scanQr(context: Context, viewModel: MainViewModel) {
    val options = GmsBarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build()
    GmsBarcodeScanning.getClient(context, options)
        .startScan()
        .addOnSuccessListener { code -> code.rawValue?.let(viewModel::onLink) }
}

private enum class Tab(val label: String) {
    Chat("Ask"),
    Inbox("Inbox"),
    Reminders("Reminders"),
    Settings("Settings"),
}

@Composable
private fun HomeScreen(viewModel: MainViewModel) {
    var tab by rememberSaveable { mutableStateOf(Tab.Chat) }
    LaunchedEffect(Unit) { viewModel.refreshStatus() }

    Column(Modifier.fillMaxSize()) {
        Column(Modifier.weight(1f)) {
            when (tab) {
                Tab.Chat -> ChatScreen(viewModel)
                Tab.Inbox -> InboxScreen(viewModel)
                Tab.Reminders -> RemindersScreen(viewModel)
                Tab.Settings -> SettingsScreen(viewModel)
            }
        }
        NavigationBar {
            Tab.entries.forEach {
                NavigationBarItem(selected = tab == it, onClick = { tab = it }, icon = {}, label = { Text(it.label) })
            }
        }
    }
}

@Composable
private fun ChatScreen(viewModel: MainViewModel) {
    val state by viewModel.state.collectAsState()
    var draft by rememberSaveable { mutableStateOf("") }
    val listState = rememberLazyListState()

    LaunchedEffect(state.messages.size) {
        if (state.messages.isNotEmpty()) listState.animateScrollToItem(state.messages.size - 1)
    }

    Column(Modifier.fillMaxSize().padding(12.dp)) {
        LazyColumn(Modifier.weight(1f), state = listState, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (state.messages.isEmpty()) {
                item { Text("Ask anything your computer's assistant can do: read a file, check a log, add a reminder.") }
            }
            items(state.messages) { Bubble(it) }
            if (state.working) {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        CircularProgressIndicator(Modifier.height(24.dp))
                        Text(
                            state.progress.lastOrNull()?.let { "Used ${it.tool}" } ?: "Thinking...",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        TextButton(onClick = viewModel::cancelRequest) { Text("Stop") }
                    }
                }
                if (state.plan.isNotEmpty()) {
                    item {
                        Column(Modifier.fillMaxWidth().padding(start = 8.dp)) {
                            Text("Plan", style = MaterialTheme.typography.labelMedium)
                            state.plan.forEachIndexed { index, step ->
                                Text("${index + 1}. $step", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = draft,
                onValueChange = { draft = it.take(2000) },
                label = { Text("Ask") },
                modifier = Modifier.weight(1f),
                maxLines = 4,
            )
            Button(
                onClick = {
                    viewModel.ask(draft)
                    draft = ""
                },
                enabled = draft.isNotBlank() && !state.working,
                modifier = Modifier.align(Alignment.CenterVertically),
            ) { Text("Send") }
        }
    }

    state.pending?.let { ApprovalDialog(it, viewModel::answerApproval) }
}

@Composable
private fun Bubble(message: ChatMessage) {
    val container = when {
        message.failed -> MaterialTheme.colorScheme.errorContainer
        message.fromUser -> MaterialTheme.colorScheme.primaryContainer
        else -> MaterialTheme.colorScheme.surfaceVariant
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (message.fromUser) Arrangement.End else Arrangement.Start) {
        Card(colors = CardDefaults.cardColors(containerColor = container), modifier = Modifier.fillMaxWidth(0.9f)) {
            Column(Modifier.padding(12.dp)) {
                Text(message.text)
                if (message.partial) {
                    Text(
                        "The assistant ran out of steps, so this may be unfinished.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }
    }
}

@Composable
private fun ApprovalDialog(pending: PendingApproval, answer: (Boolean) -> Unit) {
    AlertDialog(
        // Dismissing is never a yes.
        onDismissRequest = { answer(false) },
        title = { Text("Allow ${pending.tool}?") },
        text = {
            // A code change arrives as a diff, which can be long: let it scroll.
            Column(
                Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("Risk: ${pending.risk}")
                pending.warning?.let { Text(it, fontFamily = FontFamily.Monospace) }
                Text(pending.arguments, fontFamily = FontFamily.Monospace, maxLines = 12, overflow = TextOverflow.Ellipsis)
                Text("No answer within two minutes counts as no.", style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { Button(onClick = { answer(true) }) { Text("Allow") } },
        dismissButton = { TextButton(onClick = { answer(false) }) { Text("Deny") } },
    )
}

@Composable
private fun RemindersScreen(viewModel: MainViewModel) {
    val state by viewModel.state.collectAsState()
    var text by rememberSaveable { mutableStateOf("") }
    var whenText by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(Unit) { viewModel.refreshReminders() }

    Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(text, { text = it.take(500) }, label = { Text("Remind me to...") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(
            whenText,
            { whenText = it.take(80) },
            label = { Text("When (optional), e.g. tomorrow at 5pm") },
            modifier = Modifier.fillMaxWidth(),
        )
        Button(
            onClick = {
                viewModel.addReminder(text, whenText)
                text = ""
                whenText = ""
            },
            enabled = text.isNotBlank(),
        ) { Text("Add") }
        Spacer(Modifier.height(4.dp))
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (state.reminders.isEmpty()) item { Text("Nothing to remember right now.") }
            items(state.reminders) { ReminderRow(it) { viewModel.finishReminder(it.id) } }
        }
    }
}

@Composable
private fun ReminderRow(reminder: Reminder, onDone: () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(reminder.text)
                Text(
                    reminder.dueTs?.let { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date((it * 1000).toLong())) }
                        ?: "No date",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            TextButton(onClick = onDone) { Text("Done") }
        }
    }
}

@Composable
private fun SettingsScreen(viewModel: MainViewModel) {
    val state by viewModel.state.collectAsState()
    var confirm by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) { viewModel.refreshNotes() }

    Column(
        Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Paired computer", style = MaterialTheme.typography.titleMedium)
        Text(state.connection?.let { "${state.computerName.ifBlank { "Dumbledore" }} at ${it.host}:${it.port}" } ?: "")
        Text(
            "Messages travel over an encrypted connection that only accepts your computer's own certificate.",
            style = MaterialTheme.typography.bodySmall,
        )
        if (state.notes.isNotEmpty()) {
            Text("Notes saved on your computer (read-only)", style = MaterialTheme.typography.titleMedium)
            state.notes.take(20).forEach {
                Text("${if (it.pinned) "pinned " else ""}${it.kind}: ${it.text}", style = MaterialTheme.typography.bodySmall)
            }
        }
        OutlinedButton(onClick = { confirm = true }) { Text("Unpair this phone") }
    }

    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Unpair?") },
            text = { Text("You will need a new code from your computer to connect again.") },
            confirmButton = {
                Button(onClick = {
                    confirm = false
                    viewModel.unpair()
                }) { Text("Unpair") }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } },
        )
    }
}


@Composable
private fun InboxScreen(viewModel: MainViewModel) {
    val state by viewModel.state.collectAsState()
    var open by rememberSaveable { mutableStateOf<Int?>(null) }
    LaunchedEffect(Unit) { viewModel.refreshInbox() }

    Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!state.supportsInbox) {
            Text("Your computer's Dumbledore is older than this app expects. Update it to see the inbox and the daily brief.")
        } else {
            Button(onClick = viewModel::loadBrief) { Text("Today's brief") }
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (state.supportsInbox && state.inbox.isEmpty()) item { Text("Nothing from your automations yet.") }
            items(state.inbox) { item ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        TextButton(onClick = {
                            open = if (open == item.id) null else item.id
                            if (!item.read) viewModel.openInboxItem(item.id)
                        }) {
                            Text(if (item.read) item.title else "* ${item.title}", style = MaterialTheme.typography.titleSmall)
                        }
                        Text(item.rule, style = MaterialTheme.typography.bodySmall)
                        if (open == item.id) Text(item.body, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }

    state.brief?.let { brief ->
        AlertDialog(
            onDismissRequest = viewModel::closeBrief,
            title = { Text("Today") },
            text = { Text(brief, Modifier.verticalScroll(rememberScrollState()), fontFamily = FontFamily.Monospace) },
            confirmButton = { TextButton(onClick = viewModel::closeBrief) { Text("Close") } },
        )
    }
}
