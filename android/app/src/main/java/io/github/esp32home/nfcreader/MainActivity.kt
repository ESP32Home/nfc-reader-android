package io.github.esp32home.nfcreader

import android.content.Intent
import android.hardware.usb.UsbManager
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import io.github.esp32home.nfcreader.ui.theme.NFCReaderTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    private lateinit var usb: ReaderUsb
    private lateinit var sounds: TagSounds
    private var connection by mutableStateOf("Looking for readerâ€¦")
    private var current by mutableStateOf<TagEvent?>(null)
    private var lastUid by mutableStateOf<String?>(null)
    private var soundName by mutableStateOf<String?>(null)
    private var message by mutableStateOf("")
    private var pickerUid: String? = null

    private val pickAudio = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val uid = pickerUid
        pickerUid = null
        if (uid != null && uri != null) acceptFile(uid, uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        pickerUid = savedInstanceState?.getString("pickerUid")
        lastUid = savedInstanceState?.getString("lastUid")
        sounds = TagSounds(this) { message = it }
        soundName = lastUid?.let(sounds::label)
        usb = ReaderUsb(this, { connection = it }, ::onTagEvent, { current = null })
        setContent {
            NFCReaderTheme {
                ReaderScreen(connection, current, lastUid, soundName, message,
                    onRetry = { usb.retry() },
                    onSelect = { uid, value, name ->
                        sounds.assign(uid, value, name)
                        if (lastUid == uid) soundName = name
                        message = "$name assigned to $uid."
                    },
                    onFile = { uid ->
                        pickerUid = uid
                        pickAudio.launch(arrayOf("audio/*"))
                    })
            }
        }
    }

    private fun onTagEvent(event: TagEvent) {
        if (!event.appliesTo(current)) return
        current = event
        lastUid = event.uid
        soundName = sounds.label(event.uid)
        if (event.present) {
            message = ""
            sounds.play(event.uid)
        }
    }

    private fun acceptFile(uid: String, uri: Uri) {
        try {
            contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (_: SecurityException) {
            message = "This file provider could not grant lasting access. Choose a local audio file."
            return
        }
        // Save the selection before loading its optional provider display name.
        sounds.assign(uid, uri.toString(), "Audio file")
        if (uid == lastUid) soundName = sounds.label(uid)
        message = "Audio assigned to $uid."
        lifecycleScope.launch {
            val name = withContext(Dispatchers.IO) {
                runCatching {
                    contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                        ?.use { if (it.moveToFirst()) it.getString(0) else null }
                }.getOrNull()
            }
            if (name != null && sounds.source(uid) == uri.toString()) {
                sounds.assign(uid, uri.toString(), name)
                if (uid == lastUid) soundName = name
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.action == UsbManager.ACTION_USB_DEVICE_ATTACHED) usb.retry()
    }

    override fun onStart() {
        super.onStart()
        usb.start()
    }

    override fun onStop() {
        usb.stop()
        super.onStop()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("pickerUid", pickerUid)
        outState.putString("lastUid", lastUid)
        super.onSaveInstanceState(outState)
    }

    override fun onDestroy() {
        sounds.close()
        super.onDestroy()
    }
}

@Composable
internal fun ReaderScreen(
    connection: String, tag: TagEvent?, lastUid: String?, sound: String?, message: String,
    onRetry: () -> Unit, onSelect: (String, String, String) -> Unit, onFile: (String) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    var editUid by rememberSaveable { mutableStateOf<String?>(null) }
    val context = androidx.compose.ui.platform.LocalContext.current
    var clips by remember { mutableStateOf(emptyList<FolderSound>()) }
    var folderError by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(editUid) {
        if (editUid == null) return@LaunchedEffect
        folderError = null
        try {
        clips = withContext(Dispatchers.IO) { SoundFolder.list(context) }
        } catch (e: java.io.IOException) {
        folderError = e.localizedMessage
        }
    }
    Scaffold { insets ->
        Column(
            Modifier.fillMaxSize().padding(insets).verticalScroll(rememberScrollState())
                .widthIn(max = 640.dp).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text("NFC Reader", style = MaterialTheme.typography.headlineLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Text(connection, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                TextButton(onClick = onRetry) { Text("Reconnect") }
            }
            Surface(
                color = if (tag?.present == true) colors.primaryContainer else colors.surfaceVariant,
                shape = MaterialTheme.shapes.extraLarge,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(when (tag?.present) {
                        true -> "Tag present"
                        false -> "Tag removed"
                        null -> "Waiting for a tag"
                    }, style = MaterialTheme.typography.titleMedium)
                    if (tag != null) {
                        Text(tag.uid, fontFamily = FontFamily.Monospace,
                            style = MaterialTheme.typography.headlineLarge)
                    }
                }
            }
            if (lastUid != null) {
                Text(if (tag == null) "Sound for $lastUid" else "Assigned sound",
                    style = MaterialTheme.typography.titleMedium)
                Text(sound ?: "No sound assigned", style = MaterialTheme.typography.bodyLarge)
                Button(onClick = { editUid = lastUid }) {
                    Text(if (sound == null) "Assign sound" else "Change sound")
                }
            }
            if (message.isNotEmpty()) Text(message, color = colors.onSurfaceVariant)
        }
    }
    editUid?.let { selectedUid ->
        AlertDialog(
            onDismissRequest = { editUid = null },
            title = { Text("Sound for $selectedUid") },
            text = {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                    for (clip in clips) {
                        TextButton(onClick = {
                            editUid = null
                            onSelect(selectedUid, clip.uri.toString(), clip.name)
                        }) { Text(clip.name) }
                    }
                    folderError?.let { Text(it) }
                    TextButton(onClick = {
                        editUid = null
                        onSelect(selectedUid, TagSounds.CHIME, "Reader chime")
                    }) { Text("Use reader chime") }
                    TextButton(onClick = { editUid = null; onFile(selectedUid) }) { Text("Choose audio fileâ€¦") }
                }
            },
            confirmButton = { TextButton(onClick = { editUid = null }) { Text("Cancel") } }
        )
    }
}
