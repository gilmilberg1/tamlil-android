package app.tamlil

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import app.tamlil.ui.AccessScreen
import app.tamlil.ui.FoldersScreen
import app.tamlil.ui.GlassNavBar
import app.tamlil.ui.Ink
import app.tamlil.ui.PlayerState
import app.tamlil.ui.RecordingsActions
import app.tamlil.ui.RecordingsScreen
import app.tamlil.ui.RecordingsState
import app.tamlil.ui.ResultActions
import app.tamlil.ui.ResultScreen
import app.tamlil.ui.Tab
import app.tamlil.ui.TamlilTheme
import app.tamlil.ui.TranscriptsScreen
import app.tamlil.ui.WorkingScreen
import app.tamlil.ui.OptionSheet
import app.tamlil.ui.RecordingSheet
import app.tamlil.ui.Icons
import app.tamlil.ui.folderItems
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** One set of helpers for the whole app process, so a transcription keeps going between screens. */
object Tamlil {
    @Volatile private var store: Store? = null
    @Volatile private var scanner: Scanner? = null
    @Volatile private var engine: Engine? = null

    fun store(c: Context): Store = store ?: synchronized(this) { store ?: Store(c.applicationContext).also { store = it } }
    fun scanner(c: Context): Scanner = scanner ?: synchronized(this) { scanner ?: Scanner(c.applicationContext, store(c)).also { scanner = it } }
    fun engine(c: Context): Engine = engine ?: synchronized(this) { engine ?: Engine(c.applicationContext, store(c)).also { engine = it } }
}

sealed interface Screen {
    data object Main : Screen
    data object Access : Screen
    data object Working : Screen
    data class Result(val id: String) : Screen
}

class MainActivity : ComponentActivity() {
    private val resumes = mutableIntStateOf(0)
    private val incoming = mutableStateOf<List<Uri>>(emptyList())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        handle(intent)
        setContent { TamlilTheme { AppRoot(resumes.intValue, incoming.value) { incoming.value = emptyList() } } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    override fun onResume() {
        super.onResume()
        resumes.intValue++
    }

    private fun handle(i: Intent?) {
        i ?: return
        val uris = ArrayList<Uri>()
        when (i.action) {
            Intent.ACTION_SEND -> {
                @Suppress("DEPRECATION")
                (i.getParcelableExtra<Uri>(Intent.EXTRA_STREAM))?.let { uris.add(it) }
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                @Suppress("DEPRECATION")
                i.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)?.let { uris.addAll(it) }
            }
            Intent.ACTION_VIEW -> i.data?.let { uris.add(it) }
        }
        if (uris.isNotEmpty()) incoming.value = uris
    }
}

fun hasAudioAccess(c: Context): Boolean {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && Environment.isExternalStorageManager()) return true
    val perm = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE
    return ContextCompat.checkSelfPermission(c, perm) == PackageManager.PERMISSION_GRANTED
}

@Composable
fun AppRoot(resumes: Int, incoming: List<Uri>, onIncomingTaken: () -> Unit) {
    val context = LocalContext.current
    val store = remember { Tamlil.store(context) }
    val scanner = remember { Tamlil.scanner(context) }
    val engine = remember { Tamlil.engine(context) }
    val scope = rememberCoroutineScope()

    var screen by remember { mutableStateOf<Screen>(if (!hasAudioAccess(context) && !store.accessAsked) Screen.Access else Screen.Main) }
    var tab by remember { mutableStateOf(Tab.Recordings) }
    var recordings by remember { mutableStateOf<List<Recording>>(emptyList()) }
    var scanning by remember { mutableStateOf(false) }
    var transcripts by remember { mutableStateOf<List<Transcript>>(emptyList()) }
    var query by remember { mutableStateOf("") }
    var tQuery by remember { mutableStateOf("") }
    var source by remember { mutableStateOf<Source?>(null) }
    var folder by remember { mutableStateOf<Pair<String, String>?>(null) }
    var selected by remember { mutableStateOf<Set<String>>(emptySet()) }
    var lastRun by remember { mutableStateOf<List<Recording>>(emptyList()) }
    var access by remember { mutableStateOf(hasAudioAccess(context)) }
    var details by remember { mutableStateOf<Recording?>(null) }

    val progress by engine.progress.collectAsState()
    val left by engine.left.collectAsState()
    val saved by engine.saved.collectAsState()
    val engineName by engine.engine.collectAsState()
    val geminiOutDay by engine.geminiOut.collectAsState()

    fun rescan() {
        scope.launch {
            scanning = true
            val found = withContext(Dispatchers.IO) { scanner.scan() }
            recordings = found
            scanning = false
            val lengths = withContext(Dispatchers.IO) { scanner.durations(found) }
            if (lengths.isNotEmpty()) recordings = recordings.map { r -> lengths[r.key]?.let { r.copy(durationMs = it) } ?: r }
        }
    }

    fun transcribe(list: List<Recording>) {
        if (list.isEmpty()) return
        lastRun = list
        selected = emptySet()
        engine.start(list)
        screen = Screen.Working
    }

    LaunchedEffect(resumes) {
        access = hasAudioAccess(context)
        rescan()
        engine.refreshLeft()
    }
    LaunchedEffect(saved) {
        transcripts = withContext(Dispatchers.IO) { store.all() }
    }
    LaunchedEffect(incoming) {
        if (incoming.isNotEmpty()) {
            val recs = withContext(Dispatchers.IO) { incoming.map { scanner.fromUri(it) } }
            onIncomingTaken()
            transcribe(recs)
        }
    }
    // When the last recording in the queue is done, open its transcript.
    LaunchedEffect(progress?.phase, progress?.result?.id) {
        val p = progress
        if (screen == Screen.Working && p?.phase == Progress.Phase.Done && p.queued == 0 && p.result != null) {
            delay(600)
            screen = Screen.Result(p.result.id)
            engine.dismiss()
        }
    }

    val allFiles = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { rescan() }
    val askAudio = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        access = hasAudioAccess(context)
        rescan()
    }
    val pickTree = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            store.pickedTrees = (store.pickedTrees + uri.toString()).distinct()
            tab = Tab.Recordings
            source = Source.Picked
            rescan()
        }
    }

    fun askAllFiles() {
        store.accessAsked = true
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val i = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${context.packageName}"))
            runCatching { allFiles.launch(i) }.onFailure {
                runCatching { allFiles.launch(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) }
            }
        } else {
            askAudio.launch(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
        screen = Screen.Main
    }

    BackHandler(enabled = details != null || screen != Screen.Main || selected.isNotEmpty() || folder != null || tab != Tab.Recordings) {
        when {
            details != null -> details = null
            screen is Screen.Result -> screen = Screen.Main
            screen == Screen.Working -> screen = Screen.Main
            screen == Screen.Access -> { store.accessAsked = true; screen = Screen.Main }
            selected.isNotEmpty() -> selected = emptySet()
            folder != null -> folder = null
            else -> tab = Tab.Recordings
        }
    }

    Box(Modifier.fillMaxSize().background(Ink.black).navigationBarsPadding()) {
        val nav: @Composable () -> Unit = { GlassNavBar(tab, { tab = it; selected = emptySet() }) }
        when (val s = screen) {
            Screen.Access -> AccessScreen(
                onAllow = { askAllFiles() },
                onFoldersOnly = {
                    store.accessAsked = true
                    screen = Screen.Main
                    tab = Tab.Folders
                    if (Build.VERSION.SDK_INT >= 33) askAudio.launch(Manifest.permission.READ_MEDIA_AUDIO)
                    else askAudio.launch(Manifest.permission.READ_EXTERNAL_STORAGE)
                },
            )
            Screen.Working -> {
                val p = progress
                if (p == null) {
                    LaunchedEffect(Unit) { screen = Screen.Main }
                } else WorkingScreen(
                    p,
                    onBack = { screen = Screen.Main },
                    onStop = { engine.stop(); screen = Screen.Main },
                    onRetry = { engine.dismiss(); transcribe(lastRun.ifEmpty { listOf(p.recording) }) },
                )
            }
            is Screen.Result -> {
                val t = transcripts.firstOrNull { it.id == s.id }
                if (t == null) {
                    LaunchedEffect(s.id) {
                        transcripts = withContext(Dispatchers.IO) { store.all() }
                        if (transcripts.none { it.id == s.id }) screen = Screen.Main
                    }
                } else ResultRoute(t, onBack = { screen = Screen.Main }, onDeleted = {
                    store.delete(t.id)
                    transcripts = transcripts.filter { it.id != t.id }
                    screen = Screen.Main
                })
            }
            Screen.Main -> when (tab) {
                Tab.Recordings -> {
                    val keys = remember(transcripts) { transcripts.map { it.key }.toSet() }
                    val matches = remember(transcripts, query) {
                        val q = query.trim()
                        if (q.length < 2) emptySet() else transcripts.filter { it.text.contains(q, true) }.map { it.key }.toSet()
                    }
                    RecordingsScreen(
                        RecordingsState(
                            recordings, keys, query, source, folder?.first, folder?.second, selected, scanning,
                            access || store.pickedTrees.isNotEmpty(), left?.let { it / 60 }, matches, engineName, geminiOutDay != null && !engine.geminiAvailableToday(),
                        ),
                        RecordingsActions(
                            onQuery = { query = it },
                            onSource = { source = it },
                            onClearFolder = { folder = null },
                            onOpen = { r -> details = r },
                            onToggle = { r -> selected = if (r.key in selected) selected - r.key else selected + r.key },
                            onTranscribe = { transcribe(it) },
                            onClearSelection = { selected = emptySet() },
                            onAskAccess = { askAllFiles() },
                        ),
                        bottom = {
                            val p = progress
                            if (p != null && (p.phase == Progress.Phase.Reading || p.phase == Progress.Phase.Sending)) {
                                app.tamlil.ui.WorkingPill(p) { screen = Screen.Working }
                            } else nav()
                        },
                    )
                }
                Tab.Transcripts -> TranscriptsScreen(transcripts, tQuery, { tQuery = it }, { screen = Screen.Result(it.id) }, nav)
                Tab.Folders -> FoldersScreen(
                    folderItems(recordings),
                    onFolder = { f -> folder = f.key to f.name; source = null; tab = Tab.Recordings },
                    onPick = { runCatching { pickTree.launch(null) } },
                    bottom = nav,
                )
            }
        }
        val d = details
        if (d != null && screen == Screen.Main) {
            val done = transcripts.firstOrNull { it.key == d.key }
            val player = rememberPlayer(d.uri.toString(), d.durationMs)
            RecordingSheet(
                d, done != null, player.state,
                onPlayPause = { player.toggle() },
                onSeekFraction = { player.seekFraction(it) },
                onTranscribe = { details = null; transcribe(listOf(d)) },
                onOpenTranscript = { details = null; if (done != null) screen = Screen.Result(done.id) },
                onDismiss = { details = null },
            )
        }
    }
}

@Composable
private fun ResultRoute(t: Transcript, onBack: () -> Unit, onDeleted: () -> Unit) {
    val context = LocalContext.current
    var notice by remember(t.id) { mutableStateOf<String?>(null) }
    var sheet by remember(t.id) { mutableStateOf(0) } // 0 none, 1 share, 2 save
    val player = rememberPlayer(t.uri, t.durationMs)
    LaunchedEffect(notice) { if (notice != null) { delay(2500); notice = null } }
    BackHandler(enabled = sheet != 0) { sheet = 0 }

    val src = sourceFor(t.key)
    val folder = if (t.key.startsWith("/")) t.key.substringBeforeLast('/').removePrefix("/storage/emulated/0/") else ""
    val label = (if (src == Source.Other) folder.substringAfterLast('/').ifEmpty { null } else src.label)
        ?.let { "מקור: $it" + if (folder.isNotEmpty() && src != Source.Other) " · $folder" else "" }

    ResultScreen(
        t, player.state,
        ResultActions(
            onBack = onBack,
            onCopy = {
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText(t.title, Export.plain(t)))
                notice = "הטקסט הועתק"
            },
            onShare = { sheet = 1 },
            onSave = { sheet = 2 },
            onPlayPause = { player.toggle() },
            onSeek = { ms -> player.seekTo(ms) },
            onSeekFraction = { f -> player.seekFraction(f) },
            onDelete = onDeleted,
        ),
        notice, label,
    ) {
        when (sheet) {
            1 -> OptionSheet(
                "לשתף את התמלול",
                listOf(Icons.lines to "שתף כטקסט", Icons.download to "שתף כקובץ Word", Icons.copy to "שתף כקובץ טקסט"),
                onPick = { i ->
                    sheet = 0
                    runCatching {
                        when (i) {
                            0 -> Export.shareText(context, t)
                            1 -> Export.shareFile(context, t, Export.Kind.Word)
                            else -> Export.shareFile(context, t, Export.Kind.Text)
                        }
                    }.onFailure { notice = "לא הצלחתי לשתף" }
                },
                onDismiss = { sheet = 0 },
            )
            2 -> OptionSheet(
                "לשמור בהורדות",
                listOf(Icons.download to "שמור כקובץ Word", Icons.lines to "שמור כקובץ טקסט"),
                onPick = { i ->
                    sheet = 0
                    val k = if (i == 0) Export.Kind.Word else Export.Kind.Text
                    notice = if (Export.save(context, t, k)) "נשמר בהורדות, בתיקייה Tamlil" else "לא הצלחתי לשמור את הקובץ"
                },
                onDismiss = { sheet = 0 },
            )
        }
    }
}
