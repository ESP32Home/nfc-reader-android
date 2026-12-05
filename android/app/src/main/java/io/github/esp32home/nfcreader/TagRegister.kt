package io.github.esp32home.nfcreader

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import java.text.DateFormat
import java.util.Date

@Composable
internal fun TagRegister(
    state: TagHistory.State,
    syncState: TagSync.State,
    onConnect: () -> Unit,
    onSync: () -> Unit,
    onDisconnect: () -> Unit,
    soundLabel: (String) -> String?,
    onExport: () -> Unit,
    onRetry: () -> Unit,
    onClose: () -> Unit,
) {
    val dateFormat = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Scanned tags") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(syncState.message, style = MaterialTheme.typography.bodyMedium)
                if (syncState.lastWriteAt > 0) {
                    Text("Last saved ${dateFormat.format(Date(syncState.lastWriteAt))}",
                        style = MaterialTheme.typography.bodySmall)
                }
                if (syncState.connected) {
                    Row {
                        TextButton(onClick = onSync) { Text("Sync now") }
                        TextButton(onClick = onConnect) { Text("Change file") }
                        TextButton(onClick = onDisconnect) { Text("Disconnect") }
                    }
                } else {
                    TextButton(onClick = onConnect, enabled = !state.loading && state.error == null) {
                        Text("Connect Drive file")
                    }
                }
                if (state.error != null) {
                    Text(state.error, color = MaterialTheme.colorScheme.error)
                    TextButton(onClick = onRetry) { Text("Retry") }
                }
                when {
                    state.loading -> Text("Loading tags…")
                    state.tags.isEmpty() -> Text("Scan a tag to add it to this list.")
                    else -> LazyColumn(
                        modifier = Modifier.fillMaxWidth().heightIn(max = 240.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        items(state.tags, key = { it.uid }) { tag ->
                            Column {
                                Text(tag.uid, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.titleMedium)
                                Text(soundLabel(tag.uid) ?: "Unassigned")
                                Text(
                                    "Last seen ${dateFormat.format(Date(tag.lastSeenAt))}",
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
                    }
                }
            }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Close") } },
        confirmButton = {
            TextButton(onClick = onExport, enabled = !state.loading && state.error == null) {
                Text("Export tag list")
            }
        },
    )
}
