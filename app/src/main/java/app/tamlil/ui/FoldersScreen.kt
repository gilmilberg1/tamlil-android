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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import app.tamlil.Recording
import app.tamlil.Source

data class FolderItem(val key: String, val name: String, val path: String, val count: Int)

/** Groups recordings by folder, with friendly names for the folders people know. */
fun folderItems(recordings: List<Recording>): List<FolderItem> =
    recordings.groupBy { it.folder }
        .map { (folder, list) ->
            val root = "/storage/emulated/0/"
            val rel = folder.removePrefix(root)
            FolderItem(folder, folderName(rel, list.first().source), rel.ifEmpty { "/" }, list.size)
        }
        .sortedByDescending { it.count }

private fun folderName(rel: String, src: Source): String {
    val p = rel.lowercase()
    return when {
        "voice notes" in p -> "הודעות קוליות וואטסאפ"
        "whatsapp audio" in p -> "קבצי קול וואטסאפ"
        "call_rec" in p || src == Source.Calls -> "הקלטות שיחה"
        "sound_recorder" in p -> "מקליט"
        "telegram" in p -> "טלגרם"
        p.startsWith("download") -> "הורדות"
        p.startsWith("recordings") -> "הקלטות"
        p.startsWith("music") -> "מוזיקה"
        else -> rel.substringAfterLast('/').ifEmpty { "הזיכרון של הטלפון" }
    }
}

@Composable
fun FoldersScreen(
    folders: List<FolderItem>,
    onFolder: (FolderItem) -> Unit,
    onPick: () -> Unit,
    bottom: @Composable () -> Unit,
) {
    Box(Modifier.fillMaxSize().ambience()) {
        LazyColumn(
            Modifier.fillMaxSize().statusBarsPadding(),
            contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 30.dp, bottom = 110.dp),
        ) {
            item {
                T("תיקיות", Type.title)
                T("כל מקום בטלפון שיש בו קבצי קול", Type.label)
                Spacer(Modifier.height(18.dp))
                if (folders.isNotEmpty()) {
                    Column(Modifier.fillMaxWidth().glass(RoundedCornerShape(24.dp)).padding(horizontal = 14.dp, vertical = 4.dp)) {
                        folders.forEachIndexed { i, f ->
                            FolderRow(f, i == folders.lastIndex) { onFolder(f) }
                        }
                    }
                    Spacer(Modifier.height(18.dp))
                }
                PickButton(onPick)
                T(
                    "נפתח הבוחר של אנדרואיד. תיקייה שתבחר נשמרת כאן, והאפליקציה בודקת בה הקלטות חדשות בכל פתיחה.",
                    Type.small.copy(lineHeight = 18.sp), Modifier.padding(start = 6.dp, end = 6.dp, top = 10.dp),
                )
            }
        }
        Box(Modifier.align(Alignment.BottomCenter)) { bottom() }
    }
}

@Composable
private fun FolderRow(f: FolderItem, last: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().height(62.dp).clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(40.dp).background(Ink.violet.copy(alpha = 0.16f), Pebble.A),
            contentAlignment = Alignment.Center,
        ) { LineIcon(Icons.folder, Ink.lavender, 20.dp) }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            T(f.name, Type.bodyMedium, maxLines = 1)
            // Paths are written left to right; shown on the right like the rest.
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                    T(f.path, Type.small.copy(fontSize = 11.sp), maxLines = 1)
                }
            }
        }
        Spacer(Modifier.width(8.dp))
        T("${f.count}", Type.label.copy(color = Ink.lilac))
        Spacer(Modifier.width(6.dp))
        LineIcon(Icons.chevron, Ink.muted, 16.dp, stroke = 2f)
    }
    if (!last) Box(Modifier.fillMaxWidth().height(1.dp).background(Ink.rimSoft))
}

@Composable
private fun PickButton(onClick: () -> Unit) {
    val shape = RoundedCornerShape(27.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .height(54.dp)
            .shadow(16.dp, shape, ambientColor = Ink.violet, spotColor = Ink.violet)
            .clip(shape)
            .background(Brush.verticalGradient(listOf(Ink.violet.copy(alpha = 0.35f), Ink.deep.copy(alpha = 0.35f))))
            .background(Ink.black.copy(alpha = 0.3f))
            .border(1.dp, Ink.lilac.copy(alpha = 0.6f), shape)
            .clickable(onClick = onClick),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LineIcon(Icons.folderOpen, Ink.text, 20.dp)
        Spacer(Modifier.width(10.dp))
        T("בחר כל תיקייה אחרת בטלפון", Type.button)
    }
}
