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

    val progress by engine.progress.collectAsState()
    val left by engine.left.collectAsState()
    val saved by engine.saved.collectAsState()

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

    BackHandler(enabled = screen != Screen.Main || selected.isNotEmpty() || folder != null || tab != Tab.Recordings) {
        when {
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
                            access || store.pickedTrees.isNotEmpty(), left?.let { it / 60 }, matches,
                        ),
                        RecordingsActions(
                            onQuery = { query = it },
                            onSource = { source = it },
                            onClearFolder = { folder = null },
                            onOpen = { r ->
                                val done = transcripts.firstOrNull { it.key == r.key }
                                if (done != null) screen = Screen.Result(done.id) else transcribe(listOf(r))
                            },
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
    }
}

@Composable
private fun ResultRoute(t: Transcript, onBack: () -> Unit, onDeleted: () -> Unit) {
    val context = LocalContext.current
    var notice by remember(t.id) { mutableStateOf<String?>(null) }
    var player by remember(t.id) { mutableStateOf(PlayerState()) }
    val mp = remember(t.id) {
        runCatching {
            MediaPlayer().apply {
                setDataSource(context, Uri.parse(t.uri))
                prepare()
            }
        }.getOrNull()
    }
    DisposableEffect(t.id) {
        player = PlayerState(durationMs = mp?.duration?.toLong() ?: t.durationMs, available = mp != null)
        mp?.setOnCompletionListener { player = player.copy(playing = false) }
        onDispose { runCatching { mp?.release() } }
    }
    LaunchedEffect(player.playing) {
        while (player.playing && mp != null) {
            player = player.copy(positionMs = mp.currentPosition.toLong())
            delay(250)
        }
    }
    LaunchedEffect(notice) { if (notice != null) { delay(2500); notice = null } }

    ResultScreen(
        t, player,
        ResultActions(
            onBack = onBack,
            onCopy = {
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText(t.title, plain(t)))
                notice = "הטקסט הועתק"
            },
            onShare = {
                val i = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, plain(t)).putExtra(Intent.EXTRA_SUBJECT, t.title)
                context.startActivity(Intent.createChooser(i, "שתף תמלול"))
            },
            onSave = { notice = if (saveTxt(context, t)) "נשמר בהורדות, בתיקייה Tamlil" else "לא הצלחתי לשמור את הקובץ" },
            onPlayPause = {
                if (mp != null) {
                    if (mp.isPlaying) { mp.pause(); player = player.copy(playing = false) }
                    else { mp.start(); player = player.copy(playing = true) }
                }
            },
            onSeek = { ms ->
                if (mp != null) {
                    mp.seekTo(ms.toInt())
                    if (!mp.isPlaying) mp.start()
                    player = player.copy(playing = true, positionMs = ms)
                }
            },
            onDelete = onDeleted,
        ),
        notice,
    )
}

private fun plain(t: Transcript): String = t.segments.joinToString("\n") { it.text }

private fun saveTxt(context: Context, t: Transcript): Boolean = runCatching {
    val name = t.title.replace(Regex("[\\\\/:*?\"<>|]"), " ").trim().ifEmpty { "תמלול" } + ".txt"
    val bytes = plain(t).toByteArray()
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        val v = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, "text/plain")
            put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/Tamlil")
        }
        val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v) ?: return false
        context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) } ?: return false
    } else {
        val dir = java.io.File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "Tamlil").apply { mkdirs() }
        java.io.File(dir, name).writeBytes(bytes)
    }
    true
}.getOrDefault(false)
