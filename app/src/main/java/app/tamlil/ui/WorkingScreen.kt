package app.tamlil.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tamlil.Progress
import kotlin.math.roundToInt

@Composable
fun WorkingScreen(p: Progress, onBack: () -> Unit, onStop: () -> Unit, onRetry: () -> Unit) {
    Column(
        Modifier.fillMaxSize().ambience(0.5f, 0.32f, Ink.deep, 0.55f).statusBarsPadding().padding(horizontal = 18.dp),
    ) {
        Spacer(Modifier.height(24.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            BackButton(onBack)
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                T(p.recording.name, Type.bodyMedium.copy(fontSize = 17.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold), maxLines = 1)
                T(meta(p.recording), Type.small, maxLines = 1)
            }
        }
        Spacer(Modifier.height(34.dp))
        Ring(p.fraction, p, Modifier.align(Alignment.CenterHorizontally))
        Spacer(Modifier.height(26.dp))
        Bars(p.fraction, Modifier.align(Alignment.CenterHorizontally))
        T(
            caption(p), Type.label.copy(textAlign = TextAlign.Center),
            Modifier.fillMaxWidth().padding(top = 10.dp),
        )
        Spacer(Modifier.height(22.dp))
        if (p.phase == Progress.Phase.Failed) {
            T(
                p.error ?: "", Type.body.copy(textAlign = TextAlign.Center, color = Ink.danger),
                Modifier.fillMaxWidth().glass(RoundedCornerShape(24.dp)).padding(16.dp),
            )
            Spacer(Modifier.height(22.dp))
            PrimaryPill("נסה שוב", onRetry, height = 46, modifier = Modifier.align(Alignment.CenterHorizontally))
        } else {
            LiveText(p.partial)
            Spacer(Modifier.height(22.dp))
            GhostButton("עצור תמלול", onStop, modifier = Modifier.align(Alignment.CenterHorizontally))
        }
    }
}

private fun caption(p: Progress): String = when (p.phase) {
    Progress.Phase.Reading -> "קורא את ההקלטה בטלפון"
    Progress.Phase.Sending -> {
        val more = if (p.queued > 0) " · עוד ${p.queued} בתור" else ""
        if (p.totalKnown) "${p.total} חלקים מתומללים במקביל$more" else "קורא את ההקלטה ושולח חלקים במקביל$more"
    }
    Progress.Phase.Improving -> "הטקסט הראשון מוכן. Gemini משפר אותו עכשיו"
    Progress.Phase.Done -> "התמלול מוכן"
    Progress.Phase.Failed -> "התמלול נעצר"
}

@Composable
private fun Ring(f: Float, p: Progress, modifier: Modifier) {
    Box(modifier.size(220.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(220.dp).halo(Ink.violet, 0.25f, 0.55f)) {
            val sw = 8.dp.toPx()
            val inset = 18.dp.toPx()
            val arcSize = Size(size.width - inset * 2, size.height - inset * 2)
            val tl = Offset(inset, inset)
            drawArc(Ink.lavender.copy(alpha = 0.14f), 0f, 360f, false, tl, arcSize, style = Stroke(sw))
            // A wider, faint arc under the bright one, for the glow.
            drawArc(Ink.violet.copy(alpha = 0.35f), -90f, 360f * f, false, tl, arcSize, style = Stroke(sw * 2.6f, cap = StrokeCap.Round))
            drawArc(Ink.primary, -90f, 360f * f, false, tl, arcSize, style = Stroke(sw, cap = StrokeCap.Round))
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            T("${(f * 100).roundToInt()}%", Type.title.copy(fontSize = 46.sp))
            val sub = when (p.phase) {
                Progress.Phase.Sending -> "חלק ${p.done} מתוך ${if (p.totalKnown) "" else "~"}${p.total}"
                Progress.Phase.Reading -> "מכין"
                Progress.Phase.Improving -> "משפר עם Gemini"
                else -> ""
            }
            if (sub.isNotEmpty()) T(sub, Type.label.copy(color = Ink.lavender))
        }
    }
}

private val HEIGHTS = intArrayOf(12, 20, 30, 18, 38, 26, 44, 22, 34, 16, 28, 40, 24, 36, 14, 30, 42, 20, 32, 18, 26, 38, 22, 12, 28, 34, 16, 24, 30, 18)

@Composable
private fun Bars(f: Float, modifier: Modifier) {
    val lit = (f * HEIGHTS.size).roundToInt()
    // The first bar sits on the right, like the text.
    Row(modifier.height(46.dp), horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
        HEIGHTS.forEachIndexed { i, h ->
            Box(
                Modifier.width(5.dp).height(h.dp)
                    .background(if (i < lit) Ink.primary else Ink.lavender.copy(alpha = 0.22f), RoundedCornerShape(3.dp))
            )
        }
    }
}

@Composable
private fun LiveText(text: String) {
    val scroll = rememberScrollState()
    LaunchedEffect(text) { scroll.animateScrollTo(scroll.maxValue) }
    Column(
        Modifier.fillMaxWidth().height(150.dp).glass(RoundedCornerShape(24.dp)).padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        T("הטקסט מופיע כבר עכשיו", Type.small.copy(color = Ink.lavender))
        Spacer(Modifier.height(6.dp))
        Box(
            Modifier.weight(1f).fillMaxWidth().drawWithContent {
                drawContent()
                drawRect(Brush.verticalGradient(listOf(Color(0xF215121F), Color.Transparent), endY = 30.dp.toPx()))
            }
        ) {
            Column(Modifier.verticalScroll(scroll)) {
                T(if (text.isEmpty()) "…" else text, Type.body.copy(lineHeight = 25.sp))
            }
        }
    }
}

/** Shown in place of the bottom bar while a transcription runs: tap to watch it. */
@Composable
fun WorkingPill(p: Progress, onClick: () -> Unit) {
    val shape = RoundedCornerShape(32.dp)
    Row(
        Modifier
            .padding(16.dp)
            .fillMaxWidth()
            .height(64.dp)
            .glass(shape, fill = Ink.bar)
            .tap(onClick)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Canvas(Modifier.size(34.dp)) {
            val sw = 4.dp.toPx()
            drawArc(Ink.lavender.copy(alpha = 0.18f), 0f, 360f, false, Offset(sw, sw), Size(size.width - sw * 2, size.height - sw * 2), style = Stroke(sw))
            drawArc(Ink.primary, -90f, 360f * p.fraction, false, Offset(sw, sw), Size(size.width - sw * 2, size.height - sw * 2), style = Stroke(sw, cap = StrokeCap.Round))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            T("מתמלל: ${p.recording.name}", Type.bodyMedium.copy(fontSize = 14.sp), maxLines = 1)
            T(
                when {
                    p.queued > 0 -> "עוד ${p.queued} בתור"
                    p.phase == Progress.Phase.Improving -> "משפר עם Gemini"
                    else -> "${(p.fraction * 100).roundToInt()}%"
                },
                Type.small,
            )
        }
        LineIcon(Icons.chevron, Ink.lavender, 18.dp, stroke = 2f)
    }
}
