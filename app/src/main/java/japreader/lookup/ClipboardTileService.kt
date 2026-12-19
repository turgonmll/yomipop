package japreader.lookup

import android.app.PendingIntent
import android.os.Build
import android.service.quicksettings.TileService

/** Quick Settings tile "Look up clipboard": opens the popup with what you last copied. */
class ClipboardTileService : TileService() {
    override fun onClick() {
        super.onClick()
        val intent = PopupActivity.clipboardIntent(this)
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(
                PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT),
            )
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }
}
