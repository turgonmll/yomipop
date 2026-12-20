package japreader

import android.content.Context
import android.content.Intent
import android.speech.tts.TextToSpeech
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.flow.MutableStateFlow
import java.util.Locale

/**
 * Says a word aloud with the phone's own text-to-speech (Google's or the maker's
 * Japanese voice; works offline once the voice is installed). Started on first use;
 * when it can't speak, [problem] says why ([SpeechProblem] shows it).
 */
object Speech {
    private var tts: TextToSpeech? = null
    private var ready = false
    private var pending: String? = null
    val problem = MutableStateFlow<String?>(null)

    fun say(context: Context, text: String) {
        if (text.isBlank()) return
        val app = context.applicationContext
        val t = tts
        if (t != null && ready) { speak(t, text); return }
        pending = text
        if (t != null) return // still starting
        // With no engine, Android calls back at once, before the constructor returns, so the
        // callback must not rely on [tts] being set yet.
        tts = TextToSpeech(app) { status ->
            if (status != TextToSpeech.SUCCESS) {
                // Try again next time (the user may turn a voice engine on meanwhile).
                tts?.shutdown(); tts = null; ready = false; pending = null
                problem.value = "This device has no text-to-speech engine turned on. On many phones it is " +
                    "\"Speech Services by Google\" (in the app list; it may be turned off)."
                return@TextToSpeech
            }
            val engine = tts ?: return@TextToSpeech
            ready = true
            pending?.let { speak(engine, it) }
            pending = null
        }
        if (problem.value != null) { tts?.shutdown(); tts = null } // failed at once
    }

    private fun speak(t: TextToSpeech, text: String) {
        val lang = t.setLanguage(Locale.JAPANESE)
        if (lang == TextToSpeech.LANG_MISSING_DATA || lang == TextToSpeech.LANG_NOT_SUPPORTED) {
            problem.value = "No Japanese voice yet: add one in Android's text-to-speech settings " +
                "(Preferred engine → its settings → Install voice data → Japanese)."
            return
        }
        t.speak(text, TextToSpeech.QUEUE_FLUSH, null, "word")
    }
}

/** Shows why a word could not be said, with a way to Android's text-to-speech settings. */
@Composable
fun SpeechProblem() {
    val problem by Speech.problem.collectAsState()
    val context = LocalContext.current
    problem?.let { text ->
        AlertDialog(
            onDismissRequest = { Speech.problem.value = null },
            title = { Text("Can't say it") },
            text = { Text(text) },
            confirmButton = {
                TextButton(onClick = {
                    Speech.problem.value = null
                    runCatching { context.startActivity(Intent("com.android.settings.TTS_SETTINGS").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                }) { Text("Open settings") }
            },
            dismissButton = { TextButton(onClick = { Speech.problem.value = null }) { Text("Close") } },
        )
    }
}
