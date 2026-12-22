package app.tamlil.ui

import androidx.compose.foundation.clickable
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
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.tamlil.Transcript

@Composable
fun TranscriptsScreen(
    list: List<Transcript>,
    query: String,
    onQuery: (String) -> Unit,
    onOpen: (Transcript) -> Unit,
    bottom: @Composable () -> Unit,
) {
    val q = query.trim()
    val shown = if (q.isEmpty()) list else list.filter { it.title.contains(q, true) || it.text.contains(q, true) }
    Box(Modifier.fillMaxSize().ambience()) {
        LazyColumn(
            Modifier.fillMaxSize().statusBarsPadding(),
            contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 30.dp, bottom = 110.dp),
        ) {
            item {
                T("תמלולים", Type.title)
                T("${list.size} הקלטות שתומללו", Type.label)
                Spacer(Modifier.height(18.dp))
                SearchField(query, onQuery)
            }
            if (shown.isEmpty()) {
                item {
                    T(
                        if (q.isEmpty()) "עוד אין תמלולים. לחיצה על תמלל ליד הקלטה תתחיל." else "לא מצאתי את זה באף תמלול",
                        Type.label.copy(textAlign = TextAlign.Center), Modifier.fillMaxWidth().padding(top = 60.dp),
                    )
                }
            }
            var last = ""
            shown.forEachIndexed { i, t ->
                val label = dayLabel(t.created)
                if (label != last) {
                    last = label
                    item(key = "h-$label-$i") { DayHeader(label) }
                }
                item(key = t.id) {
                    Row(
                        Modifier.fillMaxWidth().clickable { onOpen(t) }.padding(vertical = 8.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        PebbleIcon(Icons.lines, if (i % 2 == 0) Pebble.A else Pebble.B)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            T(t.title, Type.bodyMedium, maxLines = 1)
                            T(snippet(t, q), Type.label, maxLines = 2)
                        }
                    }
                }
            }
        }
        Box(Modifier.align(Alignment.BottomCenter)) { bottom() }
    }
}

private fun snippet(t: Transcript, q: String): String {
    val text = t.text
    if (q.isEmpty()) return text.ifEmpty { "בלי דיבור" }
    val i = text.indexOf(q, ignoreCase = true)
    if (i < 0) return text
    val from = maxOf(0, i - 30)
    return (if (from > 0) "…" else "") + text.substring(from)
}
