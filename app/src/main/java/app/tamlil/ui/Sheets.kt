package app.tamlil.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tamlil.Recording

/** A glass panel that rises from the bottom over a dimmed screen. Tapping outside closes it. */
@Composable
fun BoxScope.Sheet(onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = 0.6f)).tap(onDismiss))
    val shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    Column(
        Modifier
            .align(Alignment.BottomCenter)
            .fillMaxWidth()
            .shadow(30.dp, shape, ambientColor = Ink.violet, spotColor = Ink.violet)
            .glass(shape, fill = Color(0xF215121F))
            // Swallow taps so they don't close the sheet.
            .pointerInput(Unit) { }
            .padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 24.dp),
    ) {
        Box(Modifier.align(Alignment.CenterHorizontally).width(40.dp).height(4.dp).background(Ink.lavender.copy(alpha = 0.35f), RoundedCornerShape(2.dp)))
        Spacer(Modifier.height(16.dp))
        content()
    }
}

/** What a recording is and where it is, with a short listen before spending minutes on it. */
@Composable
fun BoxScope.RecordingSheet(
    r: Recording,
    transcribed: Boolean,
    player: PlayerState,
    onPlayPause: () -> Unit,
    onSeekFraction: (Float) -> Unit,
    onTranscribe: () -> Unit,
    onOpenTranscript: () -> Unit,
    onDismiss: () -> Unit,
) {
    Sheet(onDismiss) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PebbleIcon(iconFor(r.source))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                T(r.name, Type.bodyMedium.copy(fontSize = 17.sp, fontWeight = FontWeight.Bold), maxLines = 2)
                T(where(r), Type.label.copy(color = Ink.lilac))
            }
        }
        Spacer(Modifier.height(14.dp))
        InfoLine("מתי", "${dayLabel(r.modified)}, ${clock(r.modified)}")
        if (r.durationMs > 0) InfoLine("אורך", duration(r.durationMs))
        InfoLine("סוג", listOf(r.ext.uppercase(), size(r.sizeBytes)).filter { it.isNotEmpty() }.joinToString(" · "))
        if (r.fileName.isNotEmpty()) InfoLine("שם הקובץ", r.fileName, ltr = true)
        if (r.folder.isNotEmpty()) InfoLine("תיקייה", r.folder.removePrefix("/storage/emulated/0/"), ltr = true)
        Spacer(Modifier.height(14.dp))
        if (player.available) {
            MiniPlayer(player, onPlayPause, onSeekFraction)
            Spacer(Modifier.height(16.dp))
        }
        if (transcribed) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PrimaryPill("פתח את התמלול", onOpenTranscript, height = 50, modifier = Modifier.weight(1f))
                GhostButton("תמלל שוב", onTranscribe, height = 50)
            }
        } else {
            PrimaryPill("תמלל", onTranscribe, height = 50, modifier = Modifier.fillMaxWidth())
        }
    }
}

@Composable
fun InfoLine(label: String, value: String, ltr: Boolean = false) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.Top) {
        T(label, Type.label, Modifier.width(72.dp))
        if (ltr) {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Box(Modifier.weight(1f), contentAlignment = Alignment.TopEnd) {
                    T(value, Type.label.copy(color = Ink.textSoft), maxLines = 3)
                }
            }
        } else {
            T(value, Type.label.copy(color = Ink.textSoft), Modifier.weight(1f), maxLines = 2)
        }
    }
}

@Composable
fun MiniPlayer(p: PlayerState, onPlayPause: () -> Unit, onSeekFraction: (Float) -> Unit) {
    Row(
        Modifier.fillMaxWidth().glass(RoundedCornerShape(26.dp)).padding(start = 6.dp, end = 14.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(40.dp).clip(CircleShape).background(Ink.primary).clickable(onClick = onPlayPause),
            contentAlignment = Alignment.Center,
        ) { LineIcon(if (p.playing) Icons.pause else Icons.play, Ink.onPrimary, 16.dp, stroke = 3f) }
        Spacer(Modifier.width(12.dp))
        SeekBar(p, onSeekFraction, Modifier.weight(1f))
        Spacer(Modifier.width(10.dp))
        T("${duration(p.positionMs)} / ${duration(p.durationMs)}", Type.small.copy(textDirection = androidx.compose.ui.text.style.TextDirection.Ltr))
    }
}

/** A row of choices (share as text, as a Word file...). */
@Composable
fun BoxScope.OptionSheet(title: String, options: List<Pair<String, String>>, onPick: (Int) -> Unit, onDismiss: () -> Unit) {
    Sheet(onDismiss) {
        T(title, Type.bodyMedium.copy(fontSize = 17.sp, fontWeight = FontWeight.Bold))
        Spacer(Modifier.height(10.dp))
        options.forEachIndexed { i, (icon, label) ->
            Row(
                Modifier.fillMaxWidth().height(56.dp).clip(RoundedCornerShape(16.dp)).clickable { onPick(i) }.padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(40.dp).background(Ink.violet.copy(alpha = 0.16f), Pebble.A), contentAlignment = Alignment.Center) {
                    LineIcon(icon, Ink.lavender, 20.dp)
                }
                Spacer(Modifier.width(12.dp))
                T(label, Type.bodyMedium)
            }
        }
    }
}
