package io.github.esp32home.nfcreader

import android.content.Intent
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.hardware.usb.UsbManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import io.github.esp32home.nfcreader.ui.theme.NFCReaderTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private lateinit var playback: PlaybackSync
    private lateinit var history: TagHistory
    private lateinit var tagSync: TagSync
    private var showTags by mutableStateOf(false)
    private var lastUid by mutableStateOf<String?>(null)
    private var bluetoothAllowed by mutableStateOf(false)
    private var message by mutableStateOf("")

    private val requestBluetooth = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        bluetoothAllowed = ReaderBle.hasPermissions(this)
        if (bluetoothAllowed) startReader(reconnect = true)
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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        lastUid = savedInstanceState?.getString("lastUid")
        playback = PlaybackSync.get(this)
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    playback.refresh()
                    delay(15_000)
                }
            }
        }
        history = TagHistory.get(this)
        tagSync = TagSync.get(this)
        showTags = savedInstanceState?.getBoolean("showTags") ?: false
        bluetoothAllowed = ReaderBle.hasPermissions(this)
        setContent {
            NFCReaderTheme {
                val register by history.state.collectAsState()
                val reader by ReaderService.state.collectAsState()
                val playbackState by playback.state.collectAsState()
                var showLibrarySettings by rememberSaveable { mutableStateOf(false) }
                LaunchedEffect(reader.current, reader.session.lastArrival) {
                    val uid = reader.current?.uid ?: reader.session.lastArrival
                    if (uid != null) lastUid = uid
                }
                LaunchedEffect(reader.session.arrivals) {
                    if (reader.session.arrivals > 0) message = ""
                }
                val uid = reader.current?.takeIf { it.present }?.uid ?: reader.session.lastArrival
                    ?: reader.current?.uid ?: lastUid
                ReaderScreen(reader.connection, reader.current, uid,
                    uid?.let { playbackState.active?.tagLabel(it) },
                    message.ifEmpty { reader.playbackError },
                    track = reader.track,
                    assigned = uid?.let { playbackState.active?.clip(it) } != null,
                    onRetry = { startReader(reconnect = true) },
                    playbackPanel = {
                        PlaybackPanel(playbackState, { showLibrarySettings = true }, playback::refresh)
                    },
                    onTags = { showTags = true },
                    knownTagCount = register.tags.size.takeUnless { register.loading },
                    scanSession = reader.session,
                    onEnableBluetooth = if (bluetoothAllowed) null else {
                        { requestBluetooth.launch(ReaderBle.permissions) }
                    },
                    onStopReader = if (reader.running) {
                        { stopService(Intent(this, ReaderService::class.java)) }
                    } else null)
                if (showTags) {
                    val syncState by tagSync.state.collectAsState()
                    TagRegister(
                        syncState = syncState,
                        onConnect = {
                            showTags = false
                            showLibrarySettings = true
                        },
                        onSync = { tagSync.enqueue() },
                        state = register,
                        soundLabel = { playbackState.active?.clip(it)?.label },
                        onExport = {
                            showTags = false
                            exportTags.launch(history.exportName())
                        },
                        onRetry = { history.refresh() },
                        onClose = { showTags = false },
                    )
                }
                if (showLibrarySettings) {
                    LibrarySettingsDialog(
                        initial = LibrarySettings.read(this),
                        onClose = { showLibrarySettings = false },
                        onSave = {
                            it.save(this)
                            showLibrarySettings = false
                            tagSync.enqueue()
                            lifecycleScope.launch { playback.refresh() }
                        },
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.action == UsbManager.ACTION_USB_DEVICE_ATTACHED) startReader(reconnect = true)
    }

    override fun onResume() {
        super.onResume()
        bluetoothAllowed = ReaderBle.hasPermissions(this)
        startReader()
        tagSync.enqueue()
    }

    private fun startReader(reconnect: Boolean = false) {
        val intent = Intent(this, ReaderService::class.java)
        if (reconnect) intent.action = ReaderService.RECONNECT
        startService(intent)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("lastUid", lastUid)
        outState.putBoolean("showTags", showTags)
        super.onSaveInstanceState(outState)
    }


}

@Composable
internal fun ReaderScreen(
    connection: String, tag: TagEvent?, lastUid: String?, tagName: String?, message: String,
    onRetry: () -> Unit,
    track: TrackPlayback? = null,
    assigned: Boolean = false,
    playbackPanel: (@Composable () -> Unit)? = null,
    onTags: (() -> Unit)? = null,
    knownTagCount: Int? = null,
    scanSession: ScanSession? = null,
    onEnableBluetooth: (() -> Unit)? = null,
    onStopReader: (() -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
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
            if (onEnableBluetooth != null || onStopReader != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (onEnableBluetooth != null) {
                        TextButton(onClick = onEnableBluetooth) { Text("Enable Bluetooth") }
                    }
                    if (onStopReader != null) TextButton(onClick = onStopReader) { Text("Stop reader") }
                }
            }
            Surface(
                color = if (tag?.present == true) colors.primaryContainer else colors.surfaceVariant,
                shape = MaterialTheme.shapes.extraLarge,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(when {
                        tag?.present == true -> "Tag detected"
                        lastUid != null -> "Last scan"
                        else -> "Waiting for a tag"
                    }, style = MaterialTheme.typography.labelLarge)
                    if (lastUid != null) {
                        Text(tagName ?: "Unnamed tag", style = MaterialTheme.typography.headlineSmall)
                        Text(lastUid, fontFamily = FontFamily.Monospace,
                            style = MaterialTheme.typography.bodyMedium)
                        if (!assigned) Text("No track assigned", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            if (track != null) TrackCard(track)
            if (scanSession != null) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ScanMetric("Known tags", knownTagCount?.toString() ?: "…", Modifier.weight(1f))
                    ScanMetric("Session taps", scanSession.arrivals.toString(), Modifier.weight(1f))
                    ScanMetric("Session tags", scanSession.uids.size.toString(), Modifier.weight(1f))
                }
            }
            playbackPanel?.invoke()
            if (message.isNotEmpty()) Text(message, color = colors.onSurfaceVariant)
        }
    }
}

@Composable
private fun TrackCard(track: TrackPlayback) {
    val heading = when (track.phase) {
        TrackPhase.STARTING -> "Starting playback"
        TrackPhase.PLAYING -> "Now playing"
        TrackPhase.FINISHED -> "Last played"
        TrackPhase.FAILED -> "Playback failed"
    }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceVariant,
    ) {
        Row(
            Modifier.padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            key(track.source) { TrackArtwork(track.source) }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(heading, style = MaterialTheme.typography.labelLarge)
                Text(track.source.title, style = MaterialTheme.typography.titleLarge)
            }
        }
    }
}

@Composable
private fun TrackArtwork(source: PlaybackSource) {
    val bitmap by produceState<android.graphics.Bitmap?>(initialValue = null, key1 = source) {
        value = withContext(Dispatchers.IO) {
            source.artwork?.let { file ->
                val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(file.path, options)
                while (maxOf(options.outWidth, options.outHeight) / options.inSampleSize.coerceAtLeast(1) > 512) {
                    options.inSampleSize = options.inSampleSize.coerceAtLeast(1) * 2
                }
                options.inJustDecodeBounds = false
                BitmapFactory.decodeFile(file.path, options)
            } ?: runCatching {
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(source.audio.path)
                    retriever.embeddedPicture?.let { bytes ->
                        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                        val sample = Integer.highestOneBit((maxOf(bounds.outWidth, bounds.outHeight) / 256).coerceAtLeast(1))
                        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply {
                            inSampleSize = sample
                        })
                    }
                } finally {
                    retriever.release()
                }
            }.getOrNull()
        }
    }
    Surface(
        modifier = Modifier.size(82.dp),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
    ) {
        val artwork = bitmap
        if (artwork != null) {
            Image(artwork.asImageBitmap(), contentDescription = "Artwork for " + source.title,
                modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        } else {
            Box(contentAlignment = Alignment.Center) {
                Text("♪", style = MaterialTheme.typography.headlineMedium)
            }
        }
    }
}


@Composable
private fun ScanMetric(label: String, value: String, modifier: Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(value, style = MaterialTheme.typography.titleLarge)
        Text(label, style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
internal fun PlaybackPanel(state: PlaybackSync.State, onChoose: () -> Unit, onSync: suspend () -> Unit) {
    var details by rememberSaveable { mutableStateOf(false) }
    var manualSync by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val active = state.active
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Library playback", style = MaterialTheme.typography.titleMedium)
        if (active == null) {
            Text("No playback revision applied")
        } else {
            Text(active.hash.take(8).uppercase(), fontFamily = FontFamily.Monospace,
                style = MaterialTheme.typography.titleMedium)
            Text("Published " + playbackTime(active.publishedAt), style = MaterialTheme.typography.bodySmall)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (state.connected) {
                TextButton(onClick = {
                    manualSync = true
                    scope.launch {
                        try { onSync() } finally { manualSync = false }
                    }
                }, enabled = !manualSync) { Text("Sync playback now") }
                TextButton(onClick = { details = true }) { Text("Details") }
                if (manualSync) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            } else {
                TextButton(onClick = onChoose) { Text("Set up sync") }
            }
        }
        if (state.message.isNotEmpty()) Text(state.message, color = MaterialTheme.colorScheme.error)
    }
    if (details) {
        AlertDialog(
            onDismissRequest = { details = false },
            title = { Text("Playback revision") },
            text = {
                SelectionContainer {
                    Column(Modifier.verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        state.lastCheck?.let { Text("Last checked " + playbackTime(it)) }
                        if (active != null) {
                            Text("Published " + playbackTime(active.publishedAt))
                            Text("Revision")
                            Text(active.hash, fontFamily = FontFamily.Monospace)
                            Text("Tag assignments")
                            Text(active.assignmentHash, fontFamily = FontFamily.Monospace)
                            for (clip in active.clips.values) {
                                Text(clip.label)
                                Text(clip.audio.hash, fontFamily = FontFamily.Monospace)
                                clip.artwork?.let {
                                    Text("Artwork")
                                    Text(it.hash, fontFamily = FontFamily.Monospace)
                                }
                            }
                        } else {
                            Text("No playback revision applied")
                        }
                    }
                }
            },
            dismissButton = { TextButton(onClick = { details = false; onChoose() }) { Text("Sync settings") } },
            confirmButton = { TextButton(onClick = { details = false }) { Text("Close") } },
        )
    }
}

@Composable
private fun LibrarySettingsDialog(initial: LibrarySettings?, onSave: (LibrarySettings) -> Unit, onClose: () -> Unit) {
    var address by rememberSaveable { mutableStateOf(initial?.server.orEmpty()) }
    var phone by rememberSaveable { mutableStateOf(initial?.phone.orEmpty()) }
    var error by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Media Library sync") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(address, { address = it }, label = { Text("Server URL") }, singleLine = true)
                OutlinedTextField(phone, { phone = it }, label = { Text("Phone name") },
                    placeholder = { Text("a13") }, singleLine = true)
                if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                try {
                    onSave(LibrarySettings.validate(address, phone))
                } catch (failure: Exception) {
                    error = failure.localizedMessage ?: "Could not configure library sync."
                }
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancel") } },
    )
}

private fun playbackTime(instant: java.time.Instant): String =
    instant.toString().substringBefore('.').removeSuffix("Z").replace('T', ' ') + " UTC"
