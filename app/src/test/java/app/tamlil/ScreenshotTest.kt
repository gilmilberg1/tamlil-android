package app.tamlil

import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import app.tamlil.ui.AccessScreen
import app.tamlil.ui.FolderItem
import app.tamlil.ui.FoldersScreen
import app.tamlil.ui.GlassNavBar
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
import app.tamlil.ui.RecordingSheet
import app.tamlil.ui.OptionSheet
import app.tamlil.ui.Icons
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Renders the real screens at the size of a Redmi 13C (360 x 800 dp), to compare them
 * with the approved mockups. Run: ./gradlew testDebugUnitTest
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "iw-rIL-w360dp-h800dp-night-xhdpi")
class ScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private fun shot(name: String, content: @Composable () -> Unit) {
        compose.setContent { TamlilTheme { content() } }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("build/screenshots/$name.png")
    }

    private val now = System.currentTimeMillis()
    private val day = 86_400_000L

    private fun rec(name: String, ext: String, ms: Long, src: Source, ago: Long, path: String) =
        Recording(path, Uri.parse("file://$path"), name, path.substringBeforeLast('/'), ext, 100_000, now - ago, src, ms)

    private val recs = listOf(
        rec("הקלטה 14:32", "amr", 192_000, Source.Recorder, 3_600_000, "/storage/emulated/0/MIUI/sound_recorder/a.amr"),
        rec("שיחה עם רפי", "m4a", 365_000, Source.Calls, 7_200_000, "/storage/emulated/0/MIUI/sound_recorder/call_rec/b.m4a"),
        rec("הודעה קולית", "opus", 48_000, Source.WhatsApp, 9_000_000, "/storage/emulated/0/Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Voice Notes/c.opus"),
        rec("פגישה עם הספק", "amr", 1_300_000, Source.Recorder, day + 3_600_000, "/storage/emulated/0/MIUI/sound_recorder/d.amr"),
        rec("הודעה קולית", "ogg", 75_000, Source.Telegram, day + 7_200_000, "/storage/emulated/0/Telegram/Telegram Audio/e.ogg"),
    )

    private val segs = listOf(
        Segment(228.0, 239.0, "בוקר טוב, תודה שבאת. רציתי שנעבור על ההזמנה של החודש הבא."),
        Segment(239.0, 252.0, "בטח. יש לי פה את הרשימה, אני חושב שאפשר להגדיל את הכמות בעשרים אחוז."),
        Segment(252.0, 265.0, "אז סיכמנו שהמשלוח הבא יוצא ביום שלישי, ושהמחיר נשאר כמו בהזמנה הקודמת."),
        Segment(265.0, 277.0, "לגבי הקרטונים, אני צריך לבדוק מול המחסן אם נשארו מהגודל הגדול."),
        Segment(277.0, 290.0, "אין בעיה, תעדכן אותי עד סוף השבוע ואני אסגור מול הנהג."),
    )
    private val transcript = Transcript("t1", recs[3].key, recs[3].uri.toString(), "פגישה עם הספק", "amr", 1_300_000, now - day, segs)

    @Test fun recordings() = shot("1-recordings") {
        RecordingsScreen(
            RecordingsState(recs, setOf(recs[1].key, recs[3].key), leftMinutes = 196),
            RecordingsActions(),
        ) { GlassNavBar(Tab.Recordings, {}) }
    }

    @Test fun folders() = shot("2-folders") {
        FoldersScreen(
            listOf(
                FolderItem("a", "מקליט", "MIUI/sound_recorder", 64),
                FolderItem("b", "הקלטות שיחה", "MIUI/sound_recorder/call_rec", 38),
                FolderItem("c", "הודעות קוליות וואטסאפ", "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Voice Notes", 212),
                FolderItem("d", "טלגרם", "Telegram/Telegram Audio", 17),
                FolderItem("e", "הורדות", "Download", 6),
                FolderItem("f", "הקלטות", "Recordings", 3),
            ),
            {}, {},
        ) { GlassNavBar(Tab.Folders, {}) }
    }

    @Test fun working() = shot("3-working") {
        WorkingScreen(
            Progress(recs[3], Progress.Phase.Sending, 1f, 9, 15, segs[2].text + " " + segs[3].text),
            {}, {}, {},
        )
    }

    @Test fun result() = shot("4-result") {
        ResultScreen(transcript, PlayerState(playing = true, positionMs = 252_000, durationMs = 1_300_000), ResultActions(), sourceLabel = "מקור: מקליט · MIUI/sound_recorder")
    }

    @Test fun details() = shot("7-details") {
        Box(Modifier.fillMaxSize()) {
            RecordingsScreen(RecordingsState(recs, setOf(recs[1].key), leftMinutes = 196), RecordingsActions()) { GlassNavBar(Tab.Recordings, {}) }
            RecordingSheet(recs[0].copy(fileName = "Recording_20261222_143201.amr"), false, PlayerState(positionMs = 40_000, durationMs = 192_000), {}, {}, {}, {}, {})
        }
    }

    @Test fun share() = shot("8-share") {
        Box(Modifier.fillMaxSize()) {
            ResultScreen(transcript, PlayerState(durationMs = 1_300_000), ResultActions(), sourceLabel = "מקור: מקליט · MIUI/sound_recorder") {
                OptionSheet("לשתף את התמלול", listOf(Icons.lines to "שתף כטקסט", Icons.download to "שתף כקובץ Word", Icons.copy to "שתף כקובץ טקסט"), {}, {})
            }
        }
    }

    @Test fun improving() = shot("9-improving") {
        WorkingScreen(
            Progress(recs[3], Progress.Phase.Improving, 1f, 0, 1, segs[0].text + " " + segs[1].text + " " + segs[2].text, totalKnown = true),
            {}, {}, {},
        )
    }

    @Test fun access() = shot("5-access") { AccessScreen({}, {}) }

    @Test fun transcripts() = shot("6-transcripts") {
        TranscriptsScreen(listOf(transcript), "", {}, {}) { GlassNavBar(Tab.Transcripts, {}) }
    }
}
