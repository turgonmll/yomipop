package japreader.lookup

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import japreader.ui.AppTheme
import japreader.ui.LookupPanel

/**
 * The lookup card shown over another app. Opened by "Look up" in the text
 * selection menu, by Share, or by the Quick Settings tile (reads the clipboard).
 * Tap outside the card or press Back to close.
 */
class PopupActivity : ComponentActivity() {
    private var text by mutableStateOf("")
    /** Uncut, for YomiPop. */
    private var fullText = ""

    /** Android 10+ only lets the focused app read the clipboard: wait for focus. */
    private var readClipboardOnFocus = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handle(intent)
        setContent {
            AppTheme {
                if (text.isNotBlank() && isPassage(text)) {
                    FuriganaCard(text, onClose = { finish() }, onOpenReader = { openInReader() })
                } else Box(
                    Modifier
                        .fillMaxSize()
                        .clickable(remember { MutableInteractionSource() }, indication = null) { finish() },
                    contentAlignment = Alignment.BottomCenter,
                ) {
                    Surface(
                        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
                        tonalElevation = 2.dp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .fillMaxHeight(0.62f)
                            // Swallow taps on the card itself.
                            .clickable(remember { MutableInteractionSource() }, indication = null) {},
                    ) {
                        Box(Modifier.navigationBarsPadding().padding(horizontal = 18.dp, vertical = 14.dp)) {
                            if (text.isBlank() && !readClipboardOnFocus) {
                                Text("Nothing to look up", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            } else {
                                LookupPanel(text, emptyHint = "No dictionary match. Tap another character.")
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handle(intent)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && readClipboardOnFocus) {
            readClipboardOnFocus = false
            fullText = clipboardText()
            text = fullText.take(MAX_TEXT)
            japreader.LookupHistory.add(text)
        }
    }

    private fun handle(intent: Intent) {
        val incoming = when (intent.action) {
            Intent.ACTION_PROCESS_TEXT -> intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString()
            Intent.ACTION_SEND -> intent.getStringExtra(Intent.EXTRA_TEXT)
            else -> null
        }
        // Only the tile (through the private alias) may ask for the clipboard.
        if (intent.component?.className == CLIPBOARD_ALIAS && intent.getBooleanExtra(EXTRA_FROM_CLIPBOARD, false)) {
            readClipboardOnFocus = true
            text = ""
        } else {
            fullText = incoming?.trim().orEmpty()
            text = fullText.take(MAX_TEXT)
            japreader.LookupHistory.add(text)
        }
    }

    /** Long text (a paragraph, an article) reads better in YomiPop. */
    private fun openInReader() {
        startActivity(
            Intent(this, japreader.reader.ReaderActivity::class.java)
                .setAction(Intent.ACTION_SEND).setType("text/plain")
                .putExtra(Intent.EXTRA_TEXT, fullText)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        finish()
    }

    private fun clipboardText(): String {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = cm.primaryClip ?: return ""
        // Passwords copied from a password manager are marked sensitive: leave them alone.
        if (clip.description.extras?.getBoolean(android.content.ClipDescription.EXTRA_IS_SENSITIVE, false) == true) return ""
        return (0 until clip.itemCount).joinToString("\n") { clip.getItemAt(it).coerceToText(this).toString() }.trim()
    }

    companion object {
        const val EXTRA_FROM_CLIPBOARD = "japreader.FROM_CLIPBOARD"
        /** Longer text is cut: the popup is for words and sentences, the Reader for articles. */
        const val MAX_TEXT = 2000

        private const val CLIPBOARD_ALIAS = "japreader.lookup.ClipboardPopup"

        fun clipboardIntent(context: Context) = Intent().setClassName(context, CLIPBOARD_ALIAS)
            .putExtra(EXTRA_FROM_CLIPBOARD, true)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}
