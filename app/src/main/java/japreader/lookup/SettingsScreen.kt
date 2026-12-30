package japreader.lookup

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import japreader.ui.ThemeChoice

/** Settings tab. [resumes] changes whenever the screen comes back, to re-read permissions. */
@Composable
fun SettingsScreen(resumes: Int) {
    val context = LocalContext.current
    val canReadLogs = remember(resumes) { AutoPopup.canReadLogs(context) }
    val canOverlay = remember(resumes) { AutoPopup.canDrawOverlays(context) }
    var enabled by remember(resumes) { mutableStateOf(AutoPopup.isEnabled(context)) }
    var onBoot by remember(resumes) { mutableStateOf(AutoPopup.startsOnBoot(context)) }
    val ready = canReadLogs && canOverlay
    // Android 13+ hides the "auto-popup is on" notification (with its Turn off button) unless allowed.
    val askNotifications = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission(),
    ) { }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Auto-popup on copy", style = MaterialTheme.typography.titleMedium)
                Text("Copying Japanese in any app opens the lookup popup.", style = MaterialTheme.typography.bodyMedium)
            }
            Switch(
                checked = enabled && ready,
                enabled = ready,
                onCheckedChange = {
                    enabled = it
                    AutoPopup.setEnabled(context, it)
                    if (it && android.os.Build.VERSION.SDK_INT >= 33 &&
                        context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) !=
                        android.content.pm.PackageManager.PERMISSION_GRANTED
                    ) askNotifications.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                },
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
            Text("Start when the phone starts", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            Switch(checked = onBoot, onCheckedChange = { onBoot = it; AutoPopup.setStartsOnBoot(context, it) })
        }

        Spacer(Modifier.height(16.dp))
        Text("Needs two permissions:", style = MaterialTheme.typography.titleSmall)
        Status(
            ok = canOverlay,
            title = "Display over other apps",
            body = "Lets YomiPop open the popup while you are in another app.",
        ) {
            OutlinedButton(onClick = {
                context.startActivity(
                    Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}")),
                )
            }) { Text("Open setting") }
        }
        Status(
            ok = canReadLogs,
            title = "Read system log (READ_LOGS)",
            body = "Android only tells the app in front about copies. When you copy, Android writes a line " +
                "to the system log saying it refused to tell YomiPop; the app watches the clipboard " +
                "part of the log for that line (nothing from the log is kept) and then reads the copied " +
                "text. This permission " +
                "can only be given from a computer, once, with adb:",
        ) {
            SelectionContainer {
                Text(
                    "adb shell pm grant ${context.packageName} android.permission.READ_LOGS\n" +
                        "adb shell am force-stop ${context.packageName}",
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
        // Xiaomi (MIUI / HyperOS) has a permission of its own, off by default, without which
        // the popup can't open over other apps: Android allows it, MIUI aborts it.
        if (android.os.Build.MANUFACTURER.lowercase() in setOf("xiaomi", "redmi", "poco")) {
            val allowed = remember(resumes) { miuiOpAllowed(context, MIUI_BACKGROUND_POPUPS) == true && miuiOpAllowed(context, MIUI_AUTOSTART) == true }
            Status(
                ok = allowed,
                title = "Xiaomi: pop-ups in the background, Autostart",
                body = "Xiaomi phones also need two settings of their own, in App info: \"Autostart\" on (so " +
                    "auto-popup comes back after an update or restart) and, under Other permissions, \"Display " +
                    "pop-up windows while running in the background\" (so the popup can open over other apps).",
            ) {
                OutlinedButton(onClick = {
                    val miui = Intent("miui.intent.action.APP_PERM_EDITOR").putExtra("extra_pkgname", context.packageName)
                    runCatching { context.startActivity(miui) }.onFailure {
                        context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")))
                    }
                }) { Text("Open setting") }
            }
        }
        Spacer(Modifier.height(12.dp))
        Text(
            "While on, a silent notification shows (Android stops background apps without one). " +
                (if (android.os.Build.VERSION.SDK_INT >= 33) "After you turn it on, and after each phone " +
                    "restart, Android asks the next time a YomiPop screen opens whether YomiPop may read the " +
                    "device logs: choose \"Allow one-time access\". Until then copies don't open the popup. "
                else "") +
                "If another app (such as Kata) also opens a popup when you copy, turn that one off: " +
                "only one app can read the copied text. " +
                "Passwords and text without Japanese are ignored. Copied text that opens the popup is " +
                "listed under Search → recent lookups (on this phone only; clear it there).",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        HorizontalDivider(Modifier.padding(vertical = 20.dp), color = MaterialTheme.colorScheme.outlineVariant)
        Text("Theme", style = MaterialTheme.typography.titleMedium)
        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(ThemeChoice.SYSTEM to "Phone setting", ThemeChoice.LIGHT to "Light", ThemeChoice.DARK to "Dark")
                .forEach { (value, label) ->
                    FilterChip(
                        selected = ThemeChoice.mode.intValue == value,
                        onClick = { ThemeChoice.set(context, value) },
                        label = { Text(label) },
                    )
                }
        }

        HorizontalDivider(Modifier.padding(vertical = 20.dp), color = MaterialTheme.colorScheme.outlineVariant)
        var newsSaving by remember { mutableStateOf(japreader.reader.NewsStore.enabled(context)) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Save news for offline", style = MaterialTheme.typography.titleMedium)
                Text(
                    "When you open the app, stories from NHK, BBC, HuffPost and CNN are downloaded in the background, " +
                        "so they open at once and without a connection. Kept for a week. " +
                        "GIGAZINE's are kept once you open them. NHK stories need your NHK ONE sign-in (News: open a story once).",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            Switch(checked = newsSaving, onCheckedChange = {
                newsSaving = it
                japreader.reader.NewsStore.setEnabled(context, it)
            })
        }
        var wifiOnly by remember { mutableStateOf(japreader.reader.NewsStore.wifiOnly(context)) }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
            Text("Only on Wi-Fi (not on mobile data or tethering)", style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f))
            Switch(checked = wifiOnly, enabled = newsSaving, onCheckedChange = {
                wifiOnly = it
                japreader.reader.NewsStore.setWifiOnly(context, it)
            })
        }
    }
}

@Composable
private fun Status(ok: Boolean, title: String, body: String, action: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Column(Modifier.padding(12.dp)) {
            Text((if (ok) "✓ " else "✗ ") + title, style = MaterialTheme.typography.titleSmall,
                color = if (ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
            if (!ok) {
                Text(body, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 6.dp))
                action()
            }
        }
    }
}

private const val MIUI_BACKGROUND_POPUPS = 10021
private const val MIUI_AUTOSTART = 10008

/**
 * Xiaomi's own permissions (MIUI app ops): 10021 "Display pop-up windows while running in
 * the background", 10008 "Autostart". Read through a hidden AppOpsManager method that many
 * apps use for this; null when the phone doesn't answer.
 */
private fun miuiOpAllowed(context: android.content.Context, op: Int): Boolean? = runCatching {
    val ops = context.getSystemService(android.app.AppOpsManager::class.java)
    val check = android.app.AppOpsManager::class.java.getMethod(
        "checkOpNoThrow", Int::class.javaPrimitiveType, Int::class.javaPrimitiveType, String::class.java,
    )
    (check.invoke(ops, op, android.os.Process.myUid(), context.packageName) as Int) == android.app.AppOpsManager.MODE_ALLOWED
}.getOrNull()
