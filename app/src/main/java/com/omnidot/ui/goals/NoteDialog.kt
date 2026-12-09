package com.omnidot.ui.goals

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import com.omnidot.ui.components.RaisedButton
import com.omnidot.ui.components.RaisedOutlineButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.omnidot.goals.Goal

/** Edits one day's note for a goal. Saving blank text removes the note. */
@Composable
fun NoteDialog(title: String, subtitle: String, initial: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, maxLines = 1) },
        text = {
            OutlinedTextField(
                text, { text = it.take(Goal.DAY_NOTE_MAX) },
                label = { Text(subtitle) },
                placeholder = { Text("How did it go?") },
                supportingText = { Text("${text.length} / ${Goal.DAY_NOTE_MAX}", style = MaterialTheme.typography.labelSmall) },
                minLines = 3, maxLines = 8,
                modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp),
            )
        },
        confirmButton = { RaisedButton(onClick = { onSave(text) }) { Text("Save") } },
        dismissButton = {
            if (initial.isNotEmpty()) RaisedOutlineButton(onClick = { onSave("") }) { Text("Clear") }
            else RaisedOutlineButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}
