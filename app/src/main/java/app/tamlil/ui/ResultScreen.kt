package app.tamlil.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import app.tamlil.Transcript
import java.util.Locale

data class PlayerState(val playing: Boolean = false, val positionMs: Long = 0, val durationMs: Long = 0, val available: Boolean = true)

class ResultActions(
    val onBack: () -> Unit = {},
    val onCopy: () -> Unit = {},
    val onShare: () -> Unit = {},
    val onSave: () -> Unit = {},
    val onPlayPause: () -> Unit = {},
    val onSeek: (Long) -> Unit = {},
    val onSeekFraction: (Float) -> Unit = {},
    val onDelete: () -> Unit = {},
)

private fun stamp(sec: Double): String {
    val s = sec.toInt()
    return if (s >= 3600) String.format(Locale.ROOT, "%d:%02d:%02d", s / 3600, (s % 3600) / 60, s % 60)
    else String.format(Locale.ROOT, "%d:%02d", s / 60, s % 60)
}

@Composable
fun ResultScreen(t: Transcript, player: PlayerState, a: ResultActions, notice: String? = null, sourceLabel: String? = null, sheet: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit = {}) {
    var confirmDelete by androidx.compose.runtime.saveable.rememberSaveable(t.id) { androidx.compose.runtime.mutableStateOf(false) }
    val list = rememberLazyListState()
    val pos = player.positionMs / 1000.0
    val current = t.segments.indexOfLast { it.start <= pos }.takeIf { player.playing || player.positionMs > 0 } ?: -1
    LaunchedEffect(current) { if (current >= 0 && player.playing) list.animateScrollToItem(maxOf(0, current - 1)) }
    Box(Modifier.fillMaxSize().ambience()) {
        Column(Modifier.fillMaxSize().statusBarsPadding().padding(horizontal = 18.dp)) {
            Spacer(Modifier.height(24.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                BackButton(a.onBack)
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    T(t.title, Type.bodyMedium.copy(fontSize = 17.sp, fontWeight = FontWeight.Bold), maxLines = 1)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        T(dayLabel(t.created), Type.day.copy(fontSize = 18.sp, fontFamily = if (dayLabel(t.created).any { it.isDigit() }) Heebo else Gveret))
                        Spacer(Modifier.width(6.dp))
                        T("· ${duration(t.durationMs)} · ${String.format(Locale.ROOT, "%,d", t.words)} מילים · ${if (t.engine == "gemini") "Gemini" else "Whisper"}", Type.small)
                    }
                    if (sourceLabel != null) T(sourceLabel, Type.small.copy(color = Ink.lilac), maxLines = 1)
                }
                Spacer(Modifier.width(8.dp))
                if (confirmDelete) {
                    T(
                        "למחוק?", Type.label.copy(color = Ink.danger, fontWeight = FontWeight.Bold),
                        Modifier.clip(RoundedCornerShape(50)).glass(RoundedCornerShape(50), rim = Ink.danger.copy(alpha = 0.6f))
                            .clickable { a.onDelete() }.padding(horizontal = 14.dp, vertical = 10.dp),
                    )
                } else {
                    Box(
                        Modifier.size(44.dp).clip(CircleShape).glass(CircleShape).clickable { confirmDelete = true },
                        contentAlignment = Alignment.Center,
                    ) { LineIcon(Icons.trash, Ink.textSoft, 20.dp) }
                }
            }
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GhostButton("העתק", a.onCopy, Icons.copy, Modifier.weight(1f))
                GhostButton("שתף", a.onShare, Icons.share, Modifier.weight(1f))
                GhostButton("שמור", a.onSave, Icons.download, Modifier.weight(1f))
            }
            if (notice != null) {
                T(notice, Type.small.copy(color = Ink.lilac), Modifier.padding(top = 8.dp, start = 4.dp))
            }
            Spacer(Modifier.height(12.dp))
            if (t.segments.isEmpty()) {
                T("לא נשמע דיבור בהקלטה הזאת.", Type.label, Modifier.padding(top = 30.dp))
            }
            SelectionContainer(Modifier.weight(1f)) {
                LazyColumn(state = list, contentPadding = PaddingValues(bottom = 100.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    itemsIndexed(t.segments) { i, s ->
                        val on = i == current
                        val shape = RoundedCornerShape(18.dp)
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(shape)
                                .background(if (on) Ink.violet.copy(alpha = 0.16f) else Color.Transparent, shape)
                                .border(1.dp, if (on) Ink.lilac.copy(alpha = 0.45f) else Color.Transparent, shape)
                                .clickable { a.onSeek((s.start * 1000).toLong()) }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                        ) {
                            T(stamp(s.start), Type.small.copy(color = Ink.lilac), Modifier.width(40.dp).padding(top = 3.dp))
                            T(s.text, Type.body.copy(lineHeight = 25.sp), Modifier.weight(1f))
                        }
                    }
                }
            }
        }
        if (player.available) PlayerBar(player, a, Modifier.align(Alignment.BottomCenter))
        sheet()
    }
}

@Composable
private fun PlayerBar(p: PlayerState, a: ResultActions, modifier: Modifier) {
    val shape = RoundedCornerShape(32.dp)
    Row(
        modifier
            .padding(16.dp)
            .fillMaxWidth()
            .height(64.dp)
            .shadow(24.dp, shape, ambientColor = Ink.violet, spotColor = Color.Black)
            .glass(shape, fill = Color(0xE015121F))
            .padding(start = 10.dp, end = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(44.dp).shadow(10.dp, CircleShape, ambientColor = Ink.violet, spotColor = Ink.violet)
                .clip(CircleShape).background(Ink.primary).clickable(onClick = a.onPlayPause),
            contentAlignment = Alignment.Center,
        ) {
            LineIcon(if (p.playing) Icons.pause else Icons.play, Ink.onPrimary, 18.dp, stroke = 3f)
        }
        Spacer(Modifier.width(12.dp))
        SeekBar(p, a.onSeekFraction, Modifier.weight(1f))
        Spacer(Modifier.width(12.dp))
        T("${duration(p.positionMs)} / ${duration(p.durationMs)}", Type.small.copy(textDirection = androidx.compose.ui.text.style.TextDirection.Ltr))
    }
}

/** A thin line of light; tap or drag anywhere on it to jump (right is the start, like the text). */
@Composable
fun SeekBar(p: PlayerState, onSeekFraction: (Float) -> Unit, modifier: Modifier = Modifier) {
    val f = if (p.durationMs > 0) (p.positionMs.toFloat() / p.durationMs).coerceIn(0f, 1f) else 0f
    val rtl = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
    fun at(x: Float, w: Int): Float = (if (rtl) 1f - x / w else x / w).coerceIn(0f, 1f)
    Box(
        modifier
            .height(32.dp)
            .pointerInput(rtl) { detectTapGestures { o -> onSeekFraction(at(o.x, size.width)) } }
            .pointerInput(rtl) { detectHorizontalDragGestures { change, _ -> onSeekFraction(at(change.position.x, size.width)) } },
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(Modifier.fillMaxWidth().height(4.dp).background(Ink.lavender.copy(alpha = 0.2f), RoundedCornerShape(2.dp)))
        Box(Modifier.fillMaxWidth(f).height(4.dp).background(Ink.lavender, RoundedCornerShape(2.dp)))
    }
}
