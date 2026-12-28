package com.omnidot.ui.update

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.omnidot.ui.components.RaisedButton
import com.omnidot.ui.components.RaisedCard
import com.omnidot.ui.components.RaisedOutlineButton
import com.omnidot.update.Trouble
import com.omnidot.update.UpdateState
import com.omnidot.update.Updates
import kotlinx.coroutines.launch
import java.io.IOException

private fun progress(state: UpdateState): String? = state.percent?.let { if (it < 100) "Downloading $it%" else "Installing" }

/** On Goals, when there is a newer version. */
@Composable
fun UpdateCard(state: UpdateState, onOpen: () -> Unit) {
    RaisedCard(Modifier.fillMaxWidth(), onClick = onOpen) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.SystemUpdate, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(28.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(progress(state) ?: "New version ready", style = MaterialTheme.typography.titleMedium)
                Text("Tap to update. Your goals stay.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** What the new version brings, and the button. Not on the card itself, because installing closes the app. */
@Composable
fun UpdateSheet(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val state by Updates.state.collectAsStateWithLifecycle()
    // For the notification that leads back in once it is updated. It updates whatever the answer is.
    val allow = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { Updates.install(context) }
    val doing = progress(state)
    val trouble = state.trouble.takeIf { doing == null }
    NewsSheet("OmniDot ${state.version.orEmpty()}", state.news, onDismiss) {
        Text(
            when {
                doing != null -> "OmniDot closes for a moment. Then open it again."
                trouble == Trouble.DOWNLOAD -> "Could not download it. Check your internet and try again."
                trouble == Trouble.INSTALL -> "Android could not install it. Try again."
                else -> "Your goals and settings stay."
            },
            style = MaterialTheme.typography.bodyMedium,
            color = if (trouble != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        state.percent?.let { percent -> LinearProgressIndicator(progress = { percent / 100f }, modifier = Modifier.fillMaxWidth()) }
        RaisedButton(
            onClick = { if (Build.VERSION.SDK_INT >= 33) allow.launch(Manifest.permission.POST_NOTIFICATIONS) else Updates.install(context) },
            enabled = doing == null, modifier = Modifier.fillMaxWidth(),
        ) { Text(doing ?: "Update now") }
    }
}

/** What this version brought. */
@Composable
fun WhatsNewSheet(onDismiss: () -> Unit) {
    val context = LocalContext.current
    NewsSheet("What's new", remember { Updates.newsHere(context) }, onDismiss) {
        RaisedButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) { Text("OK") }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NewsSheet(title: String, news: List<String>, onDismiss: () -> Unit, action: @Composable () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(start = 24.dp, end = 24.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(title, style = MaterialTheme.typography.headlineSmall)
            news.forEach { line ->
                Row {
                    Text("•", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(10.dp))
                    Text(line, style = MaterialTheme.typography.bodyLarge)
                }
            }
            action()
        }
    }
}

/** In Settings: what this version brought, and a button to look for a newer one. */
@Composable
fun VersionActions() {
    val scope = rememberCoroutineScope()
    val state by Updates.state.collectAsStateWithLifecycle()
    var checking by remember { mutableStateOf(false) }
    var answer by remember { mutableStateOf<String?>(null) }
    var updating by remember { mutableStateOf(false) }
    var reading by remember { mutableStateOf(false) }
    val found = state.version
    if (found != null) {
        RaisedButton(onClick = { updating = true }, modifier = Modifier.fillMaxWidth().padding(top = 12.dp)) { Text(progress(state) ?: "Update to $found") }
    } else {
        RaisedOutlineButton(
            onClick = {
                checking = true
                scope.launch {
                    answer = try {
                        if (Updates.check()) null else "You have the newest version."
                    } catch (_: IOException) {
                        "Could not check. Look at your internet and try again."
                    }
                    checking = false
                }
            },
            enabled = !checking, modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
        ) { Text(if (checking) "Checking" else "Check for updates") }
        answer?.let { Text(it, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
    TextButton(onClick = { reading = true }) { Text("What's new") }
    if (updating) UpdateSheet { updating = false }
    if (reading) WhatsNewSheet { reading = false }
}
