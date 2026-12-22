package app.tamlil

import android.content.Context
import android.media.MediaPlayer
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import app.tamlil.ui.PlayerState
import kotlinx.coroutines.delay

/** Plays one recording; made lazily on the first tap so opening a screen stays quick. */
class Player(private val context: Context, private val uri: Uri, knownMs: Long) {
    var state by mutableStateOf(PlayerState(durationMs = knownMs))
        private set
    private var mp: MediaPlayer? = null

    private fun ready(): MediaPlayer? {
        mp?.let { return it }
        return runCatching {
            MediaPlayer().apply {
                setDataSource(context, uri)
                prepare()
                setOnCompletionListener { state = state.copy(playing = false, positionMs = 0) }
            }
        }.onSuccess { m ->
            mp = m
            state = state.copy(durationMs = m.duration.toLong().takeIf { it > 0 } ?: state.durationMs)
        }.onFailure {
            state = state.copy(available = false)
        }.getOrNull()
    }

    fun toggle() {
        val m = ready() ?: return
        if (m.isPlaying) { m.pause(); state = state.copy(playing = false) }
        else { m.start(); state = state.copy(playing = true) }
    }

    fun seekTo(ms: Long, play: Boolean = true) {
        val m = ready() ?: return
        m.seekTo(ms.toInt())
        if (play && !m.isPlaying) m.start()
        state = state.copy(positionMs = ms, playing = play || m.isPlaying)
    }

    fun seekFraction(f: Float) {
        val d = if (state.durationMs > 0) state.durationMs else (ready()?.duration?.toLong() ?: 0)
        if (d > 0) seekTo((d * f).toLong(), play = state.playing)
    }

    fun tick() {
        val m = mp ?: return
        if (m.isPlaying) {
            val pos = m.currentPosition.toLong()
            // Some formats report a position a little past the end; never show more than the length.
            state = state.copy(positionMs = if (state.durationMs > 0) minOf(pos, state.durationMs) else pos)
        }
    }

    fun release() {
        runCatching { mp?.release() }
        mp = null
    }
}

@Composable
fun rememberPlayer(uri: String, knownMs: Long): Player {
    val context = LocalContext.current
    val p = remember(uri) { Player(context, Uri.parse(uri), knownMs) }
    DisposableEffect(uri) { onDispose { p.release() } }
    LaunchedEffect(p, p.state.playing) {
        while (p.state.playing) {
            p.tick()
            delay(200)
        }
    }
    return p
}
