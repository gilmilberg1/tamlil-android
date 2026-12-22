package app.tamlil.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun AccessScreen(onAllow: () -> Unit, onFoldersOnly: () -> Unit) {
    Column(
        Modifier.fillMaxSize().ambience(0.5f, 0.3f, Ink.deep, 0.6f).statusBarsPadding().padding(horizontal = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(90.dp))
        Box(
            Modifier.size(150.dp).halo(Ink.glow, 0.55f, 0.8f).glass(Pebble.A, rim = Ink.lavender.copy(alpha = 0.45f)),
            contentAlignment = Alignment.Center,
        ) {
            LineIcon("M3 10v4M6.5 7v10M10 4v16M13.5 8v8M17 6v12M20.5 10v4", Ink.lilac, 74.dp, stroke = 1.3f)
        }
        Spacer(Modifier.height(40.dp))
        T("כדי למצוא כל הקלטה בטלפון", Type.title.copy(fontSize = 26.sp, lineHeight = 34.sp, textAlign = TextAlign.Center))
        Spacer(Modifier.height(14.dp))
        T(
            "אנדרואיד ישאל פעם אחת אם מותר לתמליל לראות את כל הקבצים. ככה היא מוצאת גם הקלטות שיחה והודעות קוליות שמוסתרות מאפליקציות אחרות.",
            Type.body.copy(color = Ink.textSoft, textAlign = TextAlign.Center, lineHeight = 25.sp),
        )
        Spacer(Modifier.height(34.dp))
        PrimaryPill("אפשר גישה", onAllow, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(4.dp))
        T("רק תיקיות שאבחר בעצמי", Type.body.copy(fontSize = 14.sp, color = Ink.lavender), Modifier.tap(onFoldersOnly).padding(12.dp))
        Spacer(Modifier.weight(1f))
        T(
            "הקלטה נשלחת לתמלול רק כשלוחצים תמלל, לחשבון Cloudflare שלך.",
            Type.small.copy(textAlign = TextAlign.Center), Modifier.padding(bottom = 40.dp),
        )
    }
}
