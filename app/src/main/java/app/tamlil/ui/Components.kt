package app.tamlil.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tamlil.Recording
import app.tamlil.Source
import java.util.Calendar
import java.util.Locale

@Composable
fun T(text: String, style: androidx.compose.ui.text.TextStyle, modifier: Modifier = Modifier, maxLines: Int = Int.MAX_VALUE) {
    BasicText(text, modifier, style = style, maxLines = maxLines, overflow = TextOverflow.Ellipsis)
}

fun Modifier.tap(onClick: () -> Unit): Modifier = this.clickable(
    interactionSource = null, indication = null, onClick = onClick,
)

enum class Tab(val label: String, val icon: String) {
    Recordings("הקלטות", Icons.wave),
    Transcripts("תמלולים", Icons.lines),
    Folders("תיקיות", Icons.folder),
}

/** The glass bar at the bottom; the first tab sits on the right, with an orb of light on the active one. */
@Composable
fun GlassNavBar(active: Tab, onTab: (Tab) -> Unit, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(32.dp)
    Row(
        modifier
            .padding(horizontal = 16.dp, vertical = 16.dp)
            .fillMaxWidth()
            .height(64.dp)
            .shadow(24.dp, shape, ambientColor = Ink.violet, spotColor = Color.Black)
            .glass(shape, fill = Ink.bar),
        horizontalArrangement = Arrangement.SpaceAround,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Tab.entries.forEach { t ->
            val on = t == active
            Column(
                Modifier
                    .clip(RoundedCornerShape(24.dp))
                    .then(if (on) Modifier.halo(Ink.violet, 0.45f, 0.6f) else Modifier)
                    .clickable { onTab(t) }
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                LineIcon(t.icon, if (on) Ink.text else Ink.navMuted)
                T(t.label, Type.small.copy(color = if (on) Ink.text else Ink.navMuted, fontWeight = if (on) FontWeight.Medium else FontWeight.Normal))
            }
        }
    }
}

@Composable
fun Chip(label: String, on: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(17.dp)
    Box(
        Modifier
            .height(34.dp)
            .clip(shape)
            .background(if (on) Ink.violet.copy(alpha = 0.28f) else Color.White.copy(alpha = 0.05f), shape)
            .border(1.dp, if (on) Ink.lilac.copy(alpha = 0.6f) else Ink.lavender.copy(alpha = 0.25f), shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        T(label, Type.label.copy(fontSize = 14.sp, color = if (on) Color(0xFFF4F1FF) else Ink.textSoft, fontWeight = if (on) FontWeight.Medium else FontWeight.Normal))
    }
}

@Composable
fun DayHeader(label: String) {
    val words = label.none { it.isDigit() }
    T(
        label,
        if (words) Type.day else Type.day.copy(fontFamily = Heebo, fontSize = 17.sp, fontWeight = FontWeight.Medium),
        Modifier.padding(start = 4.dp, end = 4.dp, top = 16.dp, bottom = 4.dp),
    )
}

@Composable
fun PebbleIcon(icon: String, pebble: Pebble = Pebble.A, size: Int = 44, selected: Boolean = false) {
    Box(
        Modifier
            .size(size.dp)
            .halo(Ink.glow, 0.35f, 0.75f)
            .glass(pebble, fill = if (selected) Ink.violet.copy(alpha = 0.45f) else Ink.glass),
        contentAlignment = Alignment.Center,
    ) {
        LineIcon(if (selected) Icons.check else icon, if (selected) Ink.text else Ink.lavender, (size / 2).dp)
    }
}

fun iconFor(s: Source): String = when (s) {
    Source.Calls -> Icons.phone
    Source.WhatsApp, Source.Telegram -> Icons.chat
    Source.Downloads -> Icons.download
    Source.Recorder -> Icons.mic
    else -> Icons.wave
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun RecordingRow(
    r: Recording,
    index: Int,
    transcribed: Boolean,
    selected: Boolean,
    selecting: Boolean,
    onOpen: () -> Unit,
    onSelect: () -> Unit,
    onTranscribe: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .height(64.dp)
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() }, indication = null,
                onClick = { if (selecting) onSelect() else onOpen() },
                onLongClick = onSelect,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PebbleIcon(iconFor(r.source), if (index % 2 == 0) Pebble.A else Pebble.B, selected = selected)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            T(r.name, Type.bodyMedium, maxLines = 1)
            Row(verticalAlignment = Alignment.CenterVertically) {
                T(where(r), Type.small.copy(color = Ink.lilac, fontWeight = FontWeight.Medium), maxLines = 1)
                T(" · " + meta(r), Type.small, maxLines = 1)
            }
        }
        Spacer(Modifier.width(8.dp))
        if (transcribed) {
            T(
                "תומלל", Type.small.copy(color = Ink.lilac),
                Modifier.background(Ink.lilac.copy(alpha = 0.1f), RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 5.dp),
            )
        } else if (!selecting) {
            PrimaryPill("תמלל", onTranscribe, height = 32, small = true)
        }
    }
}

/** Where the recording came from: the app or folder people know. */
fun where(r: Recording): String = when (r.source) {
    Source.Other, Source.Picked -> r.folder.substringAfterLast('/').ifEmpty { r.source.label }.let { folderLabel(it) }
    else -> r.source.label
}

private fun folderLabel(name: String): String = when (name.lowercase()) {
    "download" -> "הורדות"
    "music" -> "מוזיקה"
    "recordings" -> "הקלטות"
    "documents" -> "מסמכים"
    "0" -> "הזיכרון של הטלפון"
    else -> name
}

/** The time of day, the length and the format, after the source. */
fun meta(r: Recording): String {
    val parts = ArrayList<String>()
    parts.add(clock(r.modified))
    if (r.durationMs > 0) parts.add(duration(r.durationMs))
    parts.add(r.ext.uppercase(Locale.ROOT))
    return parts.joinToString(" · ")
}

fun clock(time: Long): String {
    val c = Calendar.getInstance().apply { timeInMillis = time }
    return String.format(Locale.ROOT, "%02d:%02d", c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE))
}

fun size(bytes: Long): String = when {
    bytes >= 1_000_000 -> String.format(Locale.ROOT, "%.1f MB", bytes / 1_000_000.0)
    bytes > 0 -> "${bytes / 1000} KB"
    else -> ""
}

fun duration(ms: Long): String {
    val s = (ms / 1000).toInt()
    val h = s / 3600
    val m = (s % 3600) / 60
    val sec = s % 60
    return if (h > 0) String.format(Locale.ROOT, "%d:%02d:%02d", h, m, sec) else String.format(Locale.ROOT, "%d:%02d", m, sec)
}

private val DAYS = arrayOf("יום ראשון", "יום שני", "יום שלישי", "יום רביעי", "יום חמישי", "יום שישי", "שבת")
private val MONTHS = arrayOf("בינואר", "בפברואר", "במרץ", "באפריל", "במאי", "ביוני", "ביולי", "באוגוסט", "בספטמבר", "באוקטובר", "בנובמבר", "בדצמבר")

/** "היום", "אתמול", the weekday within a week, then a date. */
fun dayLabel(time: Long, now: Long = System.currentTimeMillis()): String {
    fun midnight(t: Long) = Calendar.getInstance().apply {
        timeInMillis = t; set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis
    val days = Math.round((midnight(now) - midnight(time)) / 86_400_000.0)
    val c = Calendar.getInstance().apply { timeInMillis = time }
    return when {
        days <= 0 -> "היום"
        days == 1L -> "אתמול"
        days < 7 -> DAYS[c.get(Calendar.DAY_OF_WEEK) - 1]
        else -> {
            val base = "${c.get(Calendar.DAY_OF_MONTH)} ${MONTHS[c.get(Calendar.MONTH)]}"
            if (c.get(Calendar.YEAR) == Calendar.getInstance().apply { timeInMillis = now }.get(Calendar.YEAR)) base else "$base ${c.get(Calendar.YEAR)}"
        }
    }
}

@Composable
fun PrimaryPill(label: String, onClick: () -> Unit, height: Int = 54, small: Boolean = false, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape((height / 2).dp)
    Box(
        modifier
            .height(height.dp)
            .shadow(if (small) 8.dp else 16.dp, shape, ambientColor = Ink.violet, spotColor = Ink.violet)
            .clip(shape)
            .background(Ink.primary, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = if (small) 14.dp else 24.dp),
        contentAlignment = Alignment.Center,
    ) {
        T(label, Type.button.copy(color = Ink.onPrimary, fontSize = if (small) 13.sp else 16.sp, fontWeight = if (small) FontWeight.Bold else FontWeight.ExtraBold))
    }
}

@Composable
fun GhostButton(label: String, onClick: () -> Unit, icon: String? = null, modifier: Modifier = Modifier, height: Int = 44) {
    val shape = RoundedCornerShape((height / 2).dp)
    Row(
        modifier
            .height(height.dp)
            .clip(shape)
            .glass(shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            LineIcon(icon, Ink.lavender, 18.dp)
            Spacer(Modifier.width(6.dp))
        }
        T(label, Type.bodyMedium.copy(fontSize = 14.sp))
    }
}

@Composable
fun BackButton(onClick: () -> Unit) {
    Box(
        Modifier.size(44.dp).clip(CircleShape).glass(CircleShape).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { LineIcon(Icons.back, Ink.text, 20.dp, stroke = 2f) }
}
