package com.aroet.aroscan.feature.tools

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.aroet.aroscan.core.fax.FaxClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.util.UUID

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FaxDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val client = remember { FaxClient(context.applicationContext) }
    val scope = rememberCoroutineScope()
    var server by rememberSaveable { mutableStateOf(client.server()) }
    var token by remember { mutableStateOf("") }
    var configured by remember { mutableStateOf(client.configured()) }
    var recipient by rememberSaveable { mutableStateOf("") }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    var requestId by rememberSaveable { mutableStateOf(UUID.randomUUID().toString()) }
    var jobs by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var confirm by remember { mutableStateOf(false) }
    fun perform(block: suspend () -> Unit) {
        if (busy) return
        busy = true; error = null
        scope.launch {
            try { block() }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { error = failure.localizedMessage ?: "Could not reach the fax gateway. Refresh history before resending." }
            finally { busy = false }
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            selected = uri.toString(); requestId = UUID.randomUUID().toString()
        }
    }
    Dialog(onDismissRequest = { if (!busy) onDismiss() }, properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnBackPress = !busy)) {
        Scaffold(topBar = { TopAppBar(title = { Text("Send fax") }, navigationIcon = { TextButton(enabled = !busy, onClick = onDismiss) { Text("Close") } }) }) { padding ->
            LazyColumn(Modifier.fillMaxSize().padding(padding).imePadding(), contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                item { Text("Connect your AroScan fax gateway. Your server needs an active fax carrier account; sending may incur carrier charges.") }
                if (!configured) {
                    item { OutlinedTextField(server, { server = it }, label = { Text("Gateway HTTPS URL") }, modifier = Modifier.fillMaxWidth()) }
                    item { OutlinedTextField(token, { token = it }, label = { Text("Gateway access token") }, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth()) }
                    item { Button(enabled = !busy, onClick = { perform {
                        withContext(Dispatchers.IO) { client.configure(server.trim(), token.trim()) }
                        configured = true; token = ""; message = "Gateway settings saved."
                    } }) { Text("Connect gateway") } }
                } else {
                    item {
                        Text(server)
                        TextButton(enabled = !busy, onClick = { client.forget(); configured = false; jobs = emptyList() }) { Text("Disconnect") }
                    }
                    item {
                        PdfFilePickerCard(
                            uri = selected?.let(Uri::parse),
                            enabled = !busy,
                            onChoose = { picker.launch(arrayOf("application/pdf")) },
                            onRemove = { selected = null; requestId = UUID.randomUUID().toString() },
                            description = "Choose the PDF document to send through your fax gateway."
                        )
                    }
                    item { OutlinedTextField(recipient, { recipient = it.trim(); requestId = UUID.randomUUID().toString() },
                        label = { Text("Destination fax number, e.g. +880…") }, enabled = !busy, modifier = Modifier.fillMaxWidth()) }
                    item { Button(enabled = !busy && selected != null && recipient.isNotBlank(), onClick = { confirm = true }) { Text("Review and send") } }
                    item { OutlinedButton(enabled = !busy, onClick = { perform { jobs = client.history() } }) { Text("Refresh fax history") } }
                }
                if (busy) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                message?.let { item { Text(it) } }
                error?.let { item { Text(it, color = MaterialTheme.colorScheme.error) } }
                items(jobs.size) { index ->
                    val job = jobs[index]
                    OutlinedCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp)) {
                            Text(job.optString("recipient"))
                            Text("Status: " + job.optString("status"))
                            val failure = job.optString("error").takeUnless { it == "null" || it.isBlank() }
                            if (failure != null) Text(failure, color = MaterialTheme.colorScheme.error)
                            TextButton(enabled = !busy, onClick = { perform {
                                val updated = client.status(job.getString("id"))
                                jobs = jobs.map { if (it.getString("id") == updated.getString("id")) updated else it }
                            } }) { Text("Check delivery") }
                        }
                    }
                }
            }
        }
    }
    if (confirm) AlertDialog(onDismissRequest = { confirm = false }, title = { Text("Send this PDF?") },
        text = { Text("Destination: " + recipient + "\nThe selected PDF will be uploaded to your gateway and fax carrier. Carrier charges may apply.") },
        confirmButton = { TextButton(onClick = {
            confirm = false
            perform {
                val job = client.send(Uri.parse(checkNotNull(selected)), recipient, requestId)
                jobs = listOf(job) + jobs.filter { it.optString("id") != job.optString("id") }
                message = "Fax job saved. Delivery status: " + job.optString("status")
            }
        }) { Text("Send fax") } }, dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } })
}
