package japreader.lookup

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private const val SOURCE_URL = "https://github.com/turgonmll/yomipop"

/** ☰ → About: the version installed here, license, privacy and what the app is built on. */
@Composable
internal fun AboutScreen() {
    val context = LocalContext.current
    val info = remember { context.packageManager.getPackageInfo(context.packageName, 0) }
    val build = remember { androidx.core.content.pm.PackageInfoCompat.getLongVersionCode(info) }
    // Two builds can carry the same version number: the date tells them apart.
    val updated = remember {
        Instant.ofEpochMilli(info.lastUpdateTime).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("yyyy/M/d HH:mm"))
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        Text("YomiPop", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Text("Version ${info.versionName} (build $build)", style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(top = 4.dp))
        Text("Installed or updated here: $updated", style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(12.dp))
        Text(
            "A Japanese reader with furigana and tap-to-look-up, and a dictionary popup that works from any app. " +
                "The name: 読み (yomi, reading) + pop, for the popup.",
            style = MaterialTheme.typography.bodyMedium,
        )
        Spacer(Modifier.height(8.dp))
        HelpItem("License", "Free and open source, under the GNU General Public License 3.0. It comes with no warranty.")
        LinkButton(context, "Source code (GitHub)", SOURCE_URL)
        LinkButton(context, "Versions and downloads", "$SOURCE_URL/releases")
        HelpItem(
            "Privacy",
            "No ads, no tracking, no accounts. YomiPop goes online for dictionary downloads, pages you open, lyrics searches and the news. " +
                "Opening the app also saves news for offline; you can turn that off in Settings.",
        )
        HelpItem(
            "Built with",
            "Word forms: rules from Yomitan (GPL-3.0)\n" +
                "Furigana: Kuromoji (Apache-2.0) with the IPADIC dictionary (IPA license)\n" +
                "Article text: Mozilla Readability (Apache-2.0)\n" +
                "JLPT levels: open-anki-jlpt-decks (MIT), from Jonathan Waller's lists (CC BY)",
        )
        HelpItem(
            "Content",
            "Stories: Aozora Bunko (青空文庫), prepared by its volunteers. Easy reads are out of copyright. Modern Japanese: © the authors; " +
                "片岡義男's books are CC BY-NC-ND 2.1 JP and くじらようかん (澤西祐典) is CC BY-NC-ND 4.0, included unchanged; the others download from their authors' sites for your own reading.\n" +
                "News: the public feeds of NHK, BBC News Japan, HuffPost Japan, CNN.co.jp and GIGAZINE. YomiPop is not connected with them.\n" +
                "Lyrics: LRCLIB (lrclib.net), added by its users; they belong to their rights holders\n" +
                "Dictionaries: each one's credits are shown in Dictionaries once installed",
        )
    }
}

@Composable
private fun LinkButton(context: Context, label: String, url: String) {
    TextButton(
        onClick = { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } },
        contentPadding = PaddingValues(0.dp),
    ) { Text(label, textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline) }
}
