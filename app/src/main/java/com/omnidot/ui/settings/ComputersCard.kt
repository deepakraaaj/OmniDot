package com.omnidot.ui.settings

import android.Manifest
import android.app.Activity
import android.bluetooth.BluetoothAdapter
import android.content.Intent
import android.os.Build
import android.text.format.DateUtils
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.runtime.mutableIntStateOf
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
import com.omnidot.sync.Nearby
import com.omnidot.sync.PairCode
import com.omnidot.sync.SyncResult
import com.omnidot.sync.SyncSession
import com.omnidot.sync.SyncWorker
import com.omnidot.sync.syncClient
import com.omnidot.ui.components.RaisedButton
import com.omnidot.ui.components.RaisedOutlineButton
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

private const val UNREACHABLE = "Could not reach the computer. Check that both are on the same Wi-Fi, that it is not a guest or " +
    "office network, and that the computer's firewall allows port 47816."

/** Pairing and forgetting finish even when the screen goes away: the computer has already done its half. */
private val background = CoroutineScope(SupervisorJob() + Dispatchers.IO)

@Composable
fun ComputersCard(snackbar: SnackbarHostState) {
    val activity = LocalContext.current
    val context = activity.applicationContext
    val scope = rememberCoroutineScope()
    val store by produceState<ComputerStore?>(null) { value = withContext(Dispatchers.IO) { ComputerStore.get(context) } }
    // Not `store?.computers?.collectAsState()`: a composable behind `?.` took the place of the next one once the store had loaded, and crashed.
    val computers by produceState(emptyList<Computer>(), store) { store?.computers?.collect { value = it } }
    val connected by SyncSession.connected.collectAsState()
    val nearby by Nearby.connected.collectAsState()
    /** Counts up when Bluetooth sync was turned on or off. */
    var switched by remember { mutableIntStateOf(0) }
    val question = remember { arrayOfNulls<CompletableDeferred<Boolean>>(1) }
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
            val result = background.async {
                syncClient(context).syncOnce(computer).also {
                    if (it is SyncResult.Synced) {
                        ComputerStore.get(context).add(it.computer)
                        SyncWorker.ensurePeriodic(context)
                    }
                }
            }.await()
            pairing = false
            when (result) {
                is SyncResult.Synced -> snackbar.showSnackbar("Connected to ${computer.name}")
                is SyncResult.UpdateNeeded -> problem = if (result.onPhone) "Update OmniDot on your phone." else "Update OmniDot on your computer."
                SyncResult.Unreachable -> problem = UNREACHABLE
                SyncResult.Refused, SyncResult.Forgotten -> problem = "The computer did not accept this code. Show a new one and try again."
            }
        }
    }

    val scanner = rememberLauncherForActivityResult(ScanContract()) { result -> result.contents?.let(::pair) }

    fun forget(computer: Computer) = background.launch {
        // Removed first, so this phone lets go even when the computer is off.
        store?.remove(computer.id)
        Nearby.turnOff(context, computer)
        if (store?.computers?.value.isNullOrEmpty()) SyncWorker.cancelAll(context)
        syncClient(context).forget(computer)
    }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { question[0]?.complete(it) }
    val window = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { question[0]?.complete(it.resultCode == Activity.RESULT_OK) }
    val chooser = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { question[0]?.complete(it.resultCode == Activity.RESULT_OK) }

    suspend fun ask(show: () -> Unit): Boolean {
        val answer = CompletableDeferred<Boolean>().also { question[0] = it }
        show()
        return answer.await()
    }

    /** Null when it is on or the person stopped it, otherwise what to do about it. */
    suspend fun turnOnNearby(computer: Computer, address: String): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
        if (!Nearby.allowed(context) && !ask { permission.launch(Manifest.permission.BLUETOOTH_CONNECT) }) return "Allow nearby devices for OmniDot in the phone's settings, then try again."
        if (Nearby.adapter(context)?.isEnabled != true && !ask { window.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)) }) return "Turn on Bluetooth, then try again."
        suspend fun askComputer(): String? = when (withContext(Dispatchers.IO) { syncClient(context).askToPair(computer) }) {
            null -> "Could not reach the computer. This first step needs both on the same Wi-Fi."
            false -> "Turn on Bluetooth on the computer, then try again."
            true -> null
        }
        suspend fun connects(): Boolean {
            Nearby.turnOn(context, address)
            return withTimeoutOrNull(20_000) { Nearby.connected.first { computer.id in it } } != null
        }
        val unfinished = "Bluetooth pairing was not finished. Try again, and accept it on both."
        val wasPaired = Nearby.paired(context, address)
        if (!wasPaired) askComputer()?.let { return it }
        if (!Nearby.chosen(context, address)) {
            val sender = Nearby.choose(activity, address) ?: return "The computer was not found. Bring the phone closer and try again."
            if (!ask { chooser.launch(IntentSenderRequest.Builder(sender).build()) }) return null
        }
        if (!wasPaired && !Nearby.pair(context, address)) return unfinished
        if (connects()) return null
        // Android cannot tell that the computer has dropped its half of an old pairing, so pair again.
        if (wasPaired && Nearby.unpair(context, address)) {
            askComputer()?.let { return it }
            if (!Nearby.pair(context, address)) return unfinished
            if (connects()) return null
        }
        withContext(Dispatchers.IO) { Nearby.turnOff(context, computer) }
        return "Bluetooth did not connect. In the phone's Bluetooth settings, unpair ${computer.name}, then try again."
    }

    fun switchNearby(computer: Computer, address: String, on: Boolean) {
        problem = null
        pairing = true
        scope.launch {
            try {
                if (on) problem = turnOnNearby(computer, address) else withContext(Dispatchers.IO) { Nearby.turnOff(context, computer) }
            } finally {
                pairing = false
                switched++
            }
        }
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
                    Text(if (computer.id in connected) "Connected" else if (computer.id in nearby) "Connected over Bluetooth" else syncedText(computer.lastSync, now),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                TextButton(onClick = { forget(computer) }) { Text("Forget") }
            }
            val address = computer.bluetooth
            if (address != null && Nearby.supported) {
                val on = remember(switched, computer.id, address) { Nearby.isOn(context, computer) }
                if (on) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("Also syncs over Bluetooth when it is near", Modifier.weight(1f),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        TextButton(onClick = { switchNearby(computer, address, on = false) }, enabled = !pairing) { Text("Turn off") }
                    }
                } else {
                    RaisedOutlineButton(onClick = { switchNearby(computer, address, on = true) }, enabled = !pairing, modifier = Modifier.fillMaxWidth()) {
                        Text("Sync nearby with Bluetooth")
                    }
                }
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
