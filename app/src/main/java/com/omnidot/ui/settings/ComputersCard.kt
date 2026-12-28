package com.omnidot.ui.settings

import android.text.format.DateUtils
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import com.omnidot.sync.Computer
import com.omnidot.sync.ComputerStore
import com.omnidot.sync.PairCode
import com.omnidot.sync.SyncResult
import com.omnidot.sync.SyncSession
import com.omnidot.sync.SyncWorker
import com.omnidot.sync.syncClient
import com.omnidot.ui.components.RaisedButton
import com.omnidot.ui.components.RaisedOutlineButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val UNREACHABLE = "Could not reach the computer. Check that both are on the same Wi-Fi, that it is not a guest or " +
    "office network, and that the computer's firewall allows port 47816."

@Composable
fun ComputersCard(snackbar: SnackbarHostState) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val store by produceState<ComputerStore?>(null) { value = withContext(Dispatchers.IO) { ComputerStore.get(context) } }
    // Not `store?.computers?.collectAsState()`: a composable behind `?.` took the place of the next one once the store had loaded, and crashed.
    val computers by produceState(emptyList<Computer>(), store) { store?.computers?.collect { value = it } }
    val connected by SyncSession.connected.collectAsState()
    var pasting by remember { mutableStateOf(false) }
    var pairing by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(computers) { while (true) { now = System.currentTimeMillis(); delay(30_000) } }

    fun pair(text: String) {
        val computer = PairCode.parse(text)
        if (computer == null) {
            problem = "That is not an OmniDot code. On the computer, open OmniDot, then Settings, Connect your phone."
            return
        }
        problem = null
        pairing = true
        scope.launch {
            val result = withContext(Dispatchers.IO) { syncClient(context).syncOnce(computer) }
            pairing = false
            when (result) {
                is SyncResult.Synced -> {
                    withContext(Dispatchers.IO) { store?.add(result.computer) }
                    SyncWorker.ensurePeriodic(context)
                    snackbar.showSnackbar("Connected to ${computer.name}")
                }
                is SyncResult.UpdateNeeded -> problem = if (result.onPhone) "Update OmniDot on your phone." else "Update OmniDot on your computer."
                SyncResult.Unreachable -> problem = UNREACHABLE
                SyncResult.Refused, SyncResult.Forgotten -> problem = "The computer did not accept this code. Show a new one and try again."
            }
        }
    }

    val scanner = rememberLauncherForActivityResult(ScanContract()) { result -> result.contents?.let(::pair) }

    fun forget(computer: Computer) = scope.launch(Dispatchers.IO) {
        // Removed first, so this phone lets go even when the computer is off.
        store?.remove(computer.id)
        if (store?.computers?.value.isNullOrEmpty()) SyncWorker.cancelAll(context)
        syncClient(context).forget(computer)
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (computers.isEmpty()) {
            Text("Keep your goals the same on your computer, over your own Wi-Fi. They stay on your own devices.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        computers.forEach { computer ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(computer.name, style = MaterialTheme.typography.bodyLarge)
                    Text(if (computer.id in connected) "Connected" else syncedText(computer.lastSync, now),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                TextButton(onClick = { forget(computer) }) { Text("Forget") }
            }
        }
        problem?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
        RaisedButton(
            onClick = {
                scanner.launch(ScanOptions().setDesiredBarcodeFormats(ScanOptions.QR_CODE).setBeepEnabled(false).setOrientationLocked(false)
                    .setPrompt("On the computer: OmniDot, Settings, Connect your phone"))
            },
            enabled = !pairing && store != null,
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
        ) { Text(if (pairing) "Connecting" else "Add a computer") }
        RaisedOutlineButton(onClick = { pasting = true }, enabled = !pairing && store != null, modifier = Modifier.fillMaxWidth()) {
            Text("Paste a code instead")
        }
    }

    if (pasting) {
        var text by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { pasting = false },
            title = { Text("Paste the code") },
            text = { OutlinedTextField(text, { text = it }, label = { Text("Code from the computer") }, maxLines = 4) },
            confirmButton = { TextButton(onClick = { pasting = false; pair(text) }, enabled = text.isNotBlank()) { Text("Connect") } },
            dismissButton = { TextButton(onClick = { pasting = false }) { Text("Cancel") } },
        )
    }
}

private fun syncedText(at: Long?, now: Long): String = when {
    at == null -> "Not synced yet"
    now - at < DateUtils.MINUTE_IN_MILLIS -> "Synced just now"
    else -> "Synced ${DateUtils.getRelativeTimeSpanString(at, now, DateUtils.MINUTE_IN_MILLIS).toString().replaceFirstChar(Char::lowercase)}"
}
