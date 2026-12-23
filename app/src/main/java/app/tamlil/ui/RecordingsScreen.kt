package app.tamlil.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tamlil.Recording
import app.tamlil.Source

data class RecordingsState(
    val recordings: List<Recording>,
    val transcribedKeys: Set<String>,
    val query: String = "",
    val source: Source? = null,
    val folder: String? = null,
    val folderLabel: String? = null,
    val selected: Set<String> = emptySet(),
    val scanning: Boolean = false,
    val hasAccess: Boolean = true,
    val leftMinutes: Int? = null,
    /** Keys of recordings whose transcript contains the query. */
    val textMatches: Set<String> = emptySet(),
    /** "gemini" when Google's engine transcribes; then there are no Whisper minutes to show. */
    val engine: String = "whisper",
    /** True when Gemini's 25 free requests for today are used up. */
    val geminiOut: Boolean = false,
)

class RecordingsActions(
    val onQuery: (String) -> Unit = {},
    val onSource: (Source?) -> Unit = {},
    val onClearFolder: () -> Unit = {},
    val onOpen: (Recording) -> Unit = {},
    val onToggle: (Recording) -> Unit = {},
    val onTranscribe: (List<Recording>) -> Unit = {},
    val onClearSelection: () -> Unit = {},
    val onAskAccess: () -> Unit = {},
)

fun RecordingsState.visible(): List<Recording> {
    val q = query.trim()
    return recordings.filter { r ->
        (source == null || r.source == source) &&
            (folder == null || r.folder == folder || r.key.startsWith(folder)) &&
            (q.isEmpty() || r.name.contains(q, ignoreCase = true) || r.key.contains(q, ignoreCase = true) || r.key in textMatches)
    }
}

@Composable
fun RecordingsScreen(s: RecordingsState, a: RecordingsActions, bottom: @Composable () -> Unit) {
    val list = s.visible()
    val sources = Source.entries.filter { src -> s.recordings.any { it.source == src } }
    Box(Modifier.fillMaxSize().ambience()) {
        LazyColumn(
            Modifier.fillMaxSize().statusBarsPadding(),
            contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 30.dp, bottom = 110.dp),
        ) {
            item {
                Row(verticalAlignment = Alignment.Bottom) {
                    Column(Modifier.weight(1f)) {
                        T("תמליל", Type.title)
                        val done = s.recordings.count { it.key in s.transcribedKeys }
                        T(
                            if (s.scanning && s.recordings.isEmpty()) "מחפש הקלטות בטלפון…"
                            else "${s.recordings.size} הקלטות בטלפון · $done תומללו",
                            Type.label, maxLines = 1,
                        )
                    }
                    if (s.engine == "gemini" || s.leftMinutes != null) {
                        T(
                            when {
                                s.engine == "gemini" && s.geminiOut -> "Gemini נגמר להיום"
                                s.engine == "gemini" -> "מתמלל עם Gemini"
                                else -> "נשאר היום ${s.leftMinutes} דק׳"
                            }, Type.small.copy(color = Ink.lavender),
                            Modifier.glass(RoundedCornerShape(50)).padding(horizontal = 12.dp, vertical = 6.dp),
                        )
                    }
                }
                Spacer(Modifier.height(18.dp))
                SearchField(s.query, a.onQuery)
                Spacer(Modifier.height(14.dp))
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Chip("הכל", s.source == null) { a.onSource(null) }
                    sources.forEach { src -> Chip(src.label, s.source == src) { a.onSource(if (s.source == src) null else src) } }
                }
                if (s.folderLabel != null) {
                    Spacer(Modifier.height(12.dp))
                    Row(
                        Modifier.fillMaxWidth().glass(RoundedCornerShape(18.dp)).padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        LineIcon(Icons.folder, Ink.lavender, 18.dp)
                        Spacer(Modifier.width(8.dp))
                        T(s.folderLabel, Type.bodyMedium.copy(fontSize = 14.sp), Modifier.weight(1f), maxLines = 1)
                        T("כל ההקלטות", Type.label.copy(color = Ink.lilac), Modifier.tap(a.onClearFolder).padding(6.dp))
                    }
                }
            }
            if (!s.hasAccess && s.recordings.isEmpty()) {
                item { NoAccessCard(a.onAskAccess) }
            } else if (list.isEmpty() && !s.scanning) {
                item {
                    T(
                        if (s.query.isNotBlank()) "לא מצאתי הקלטה כזאת" else "אין כאן הקלטות עדיין",
                        Type.label.copy(textAlign = TextAlign.Center), Modifier.fillMaxWidth().padding(top = 60.dp),
                    )
                }
            }
            var last = ""
            list.forEachIndexed { i, r ->
                val label = dayLabel(r.modified)
                if (label != last) {
                    last = label
                    item(key = "h-$label-$i") { DayHeader(label) }
                }
                item(key = r.key) {
                    RecordingRow(
                        r, i, r.key in s.transcribedKeys, r.key in s.selected, s.selected.isNotEmpty(),
                        onOpen = { a.onOpen(r) }, onSelect = { a.onToggle(r) }, onTranscribe = { a.onTranscribe(listOf(r)) },
                    )
                }
            }
        }
        Box(Modifier.align(Alignment.BottomCenter)) {
            if (s.selected.isNotEmpty()) {
                val chosen = s.recordings.filter { it.key in s.selected }
                Row(
                    Modifier.padding(16.dp).fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PrimaryPill(
                        if (chosen.size == 1) "תמלל הקלטה אחת" else "תמלל ${chosen.size} הקלטות",
                        { a.onTranscribe(chosen) }, modifier = Modifier.weight(1f),
                    )
                    GhostButton("ביטול", a.onClearSelection, height = 54)
                }
            } else bottom()
        }
    }
}

@Composable
fun SearchField(value: String, onChange: (String) -> Unit) {
    val shape = RoundedCornerShape(23.dp)
    Row(
        Modifier.fillMaxWidth().height(46.dp).halo(Ink.violet, 0.06f, 0.6f).glass(shape).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LineIcon(Icons.search, Ink.lavender, 18.dp)
        Spacer(Modifier.width(10.dp))
        Box(Modifier.weight(1f)) {
            if (value.isEmpty()) T("חפש הקלטה או מילה מתוך תמלול", Type.body.copy(color = Ink.muted), maxLines = 1)
            BasicTextField(
                value, onChange, singleLine = true, textStyle = Type.body,
                cursorBrush = SolidColor(Ink.lilac), modifier = Modifier.fillMaxWidth(),
            )
        }
        if (value.isNotEmpty()) {
            T("נקה", Type.label.copy(color = Ink.lilac), Modifier.tap { onChange("") }.padding(start = 10.dp, top = 8.dp, bottom = 8.dp))
        }
    }
}

@Composable
private fun NoAccessCard(onAsk: () -> Unit) {
    Column(
        Modifier.padding(top = 40.dp).fillMaxWidth().glass(RoundedCornerShape(24.dp)).padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        T("כדי למצוא את ההקלטות שלך צריך גישה לקבצים", Type.bodyMedium.copy(textAlign = TextAlign.Center))
        Spacer(Modifier.height(14.dp))
        PrimaryPill("אפשר גישה", onAsk, height = 46)
    }
}
