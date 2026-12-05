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
    private lateinit var history: TagHistory
    private lateinit var tagSync: TagSync
    private var showTags by mutableStateOf(false)
    private var connection by mutableStateOf("Looking for readerâ€¦")
    private var current by mutableStateOf<TagEvent?>(null)
    private var scanSession by mutableStateOf(ScanSession())
    private var lastUid by mutableStateOf<String?>(null)
    private var soundName by mutableStateOf<String?>(null)
    private var message by mutableStateOf("")
    private var pickerUid: String? = null

    private val pickAudio = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val uid = pickerUid
        pickerUid = null
        if (uid != null && uri != null) acceptFile(uid, uri)
    }

    private val exportTags = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) lifecycleScope.launch {
            try {
                history.exportTo(uri)
                message = "Tag list exported."
            } catch (error: java.io.IOException) {
                message = error.localizedMessage ?: "Could not export the tag list."
            } catch (_: SecurityException) {
                message = "Could not write to the selected destination."
            } catch (_: android.database.sqlite.SQLiteException) {
                message = "Could not read the tag register."
            }
        }
    }

    private val connectDrive = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) lifecycleScope.launch {
            try {
                tagSync.connect(uri)
            } catch (error: Exception) {
                if (error is kotlinx.coroutines.CancellationException) throw error
                message = "Could not connect the sync file. Choose a writable Drive destination."
                showTags = false
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        pickerUid = savedInstanceState?.getString("pickerUid")
        lastUid = savedInstanceState?.getString("lastUid")
        if (savedInstanceState != null) {
            scanSession = ScanSession(
                savedInstanceState.getInt("sessionArrivals"),
                savedInstanceState.getStringArrayList("sessionUids").orEmpty().toSet(),
                savedInstanceState.getString("lastArrival"),
            )
        }
        sounds = TagSounds(this) { message = it }
        history = TagHistory.get(this)
        tagSync = TagSync.get(this)
        showTags = savedInstanceState?.getBoolean("showTags") ?: false
        soundName = lastUid?.let(sounds::label)
        usb = ReaderUsb(this, { connection = it }, ::onTagEvent, { current = null })
        setContent {
            NFCReaderTheme {
                val register by history.state.collectAsState()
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
                    },
                    onTags = { showTags = true },
                    knownTagCount = register.tags.size.takeUnless { register.loading },
                    scanSession = scanSession)
                if (showTags) {
                    val syncState by tagSync.state.collectAsState()
                    TagRegister(
                        syncState = syncState,
                        onConnect = {
                            lifecycleScope.launch {
                                try {
                                    val name = history.exportName().removeSuffix(".json") + "-auto.json"
                                    connectDrive.launch(name)
                                } catch (_: android.database.sqlite.SQLiteException) {
                                    message = "Could not read the tag register."
                                    showTags = false
                                }
                            }
                        },
                        onSync = { tagSync.enqueue() },
                        onDisconnect = { lifecycleScope.launch { tagSync.disconnect() } },
                        state = register,
                        soundLabel = sounds::label,
                        onExport = {
                            lifecycleScope.launch {
                                val name = try {
                                    history.exportName()
                                } catch (_: android.database.sqlite.SQLiteException) {
                                    message = "Could not read the tag register."
                                    showTags = false
                                    return@launch
                                }
                                showTags = false
                                exportTags.launch(name)
                            }
                        },
                        onRetry = { history.refresh() },
                        onClose = { showTags = false },
                    )
                }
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
            scanSession = scanSession.update(event)
            history.record(event.uid)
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
        tagSync.enqueue()
    }

    override fun onStop() {
        usb.stop()
        super.onStop()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("pickerUid", pickerUid)
        outState.putString("lastUid", lastUid)
        outState.putBoolean("showTags", showTags)
        outState.putInt("sessionArrivals", scanSession.arrivals)
        outState.putStringArrayList("sessionUids", ArrayList(scanSession.uids))
        outState.putString("lastArrival", scanSession.lastArrival)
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
    onRetry: () -> Unit, onSelect: (String, String, String) -> Unit, onFile: (String) -> Unit,
    onTags: (() -> Unit)? = null,
    knownTagCount: Int? = null,
    scanSession: ScanSession? = null,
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
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Text("NFC Reader", Modifier.weight(1f), style = MaterialTheme.typography.headlineLarge)
                if (onTags != null) TextButton(onClick = onTags) { Text("Tags") }
            }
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
                    val lastScan = scanSession?.lastArrival
                    val displayedUid = tag?.takeIf { it.present }?.uid ?: lastScan ?: tag?.uid
                    if (displayedUid != null) {
                        Text(if (tag?.present == true || lastScan == null) "Tag UID" else "Last scan",
                            style = MaterialTheme.typography.labelMedium)
                        Text(displayedUid, fontFamily = FontFamily.Monospace,
                            style = if (displayedUid.length > 8) MaterialTheme.typography.bodyLarge
                                else MaterialTheme.typography.headlineSmall)
                    }
                }
            }
            if (scanSession != null) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ScanMetric("Known tags", knownTagCount?.toString() ?: "…", Modifier.weight(1f))
                    ScanMetric("Session taps", scanSession.arrivals.toString(), Modifier.weight(1f))
                    ScanMetric("Session tags", scanSession.uids.size.toString(), Modifier.weight(1f))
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

@Composable
private fun ScanMetric(label: String, value: String, modifier: Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(value, style = MaterialTheme.typography.titleLarge)
        Text(label, style = MaterialTheme.typography.labelMedium)
    }
}
