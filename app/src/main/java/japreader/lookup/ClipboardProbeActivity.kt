package japreader.lookup

import android.app.Activity
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import japreader.core.text.JapaneseText

/**
 * Invisible window opened by [ClipboardWatcherService] after a copy. Once it has
 * focus it may read the clipboard; if the text contains Japanese it opens the
 * popup, otherwise it just closes. Passwords (marked sensitive) are ignored.
 */
class ClipboardProbeActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.attributes = window.attributes.apply {
            dimAmount = 0f
            flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus) return
        val text = readClipboard()
        val now = System.currentTimeMillis()
        val repeat = text == lastText && now - lastTime < 3000
        if (text != null && JapaneseText.hasJapanese(text) && !repeat) {
            lastText = text
            lastTime = now
            startActivity(
                Intent(this, PopupActivity::class.java)
                    .setAction(Intent.ACTION_SEND)
                    .putExtra(Intent.EXTRA_TEXT, text)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
        finish()
        overridePendingTransition(0, 0)
    }

    private fun readClipboard(): String? {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = cm.primaryClip ?: return null
        if (clip.description.extras?.getBoolean(ClipDescription.EXTRA_IS_SENSITIVE, false) == true) return null
        if (clip.itemCount == 0) return null
        return clip.getItemAt(0).coerceToText(this)?.toString()?.trim()?.takeIf { it.isNotEmpty() }
    }

    private companion object {
        /** The same text copied twice within 3 seconds opens the popup once. */
        var lastText: String? = null
        var lastTime = 0L
    }
}
