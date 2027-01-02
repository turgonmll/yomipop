# YomiPop

A free, open-source Android app for reading Japanese: news and your own
texts with furigana and tap-to-look-up, and a dictionary popup that works from
any app. The name: 読み (yomi, reading) + pop, for the popup.

- **Lookup from anywhere**: select text in any app and choose "Look up", share
  text to YomiPop, use the Quick Settings tile, or (optionally) have a popup
  open whenever you copy Japanese text. Longer passages open as a furigana card
  over the app you are in; tap a word for its meaning.
- **Reader**: news from NHK, BBC News Japan, HuffPost Japan, CNN.co.jp and GIGAZINE (a tab
  each, with photos, and stories saved for offline reading for a week), any website (a built-in browser with a Read
  button and a list of sites to read; searches go to DuckDuckGo), books
  (15 easy Aozora Bunko stories and 4 modern works built in; Aozora .zip downloads open as
  books, with the author's readings as furigana, chapters, "Continue
  reading" and a JLPT level per text), pasted text, shared links and
  .txt files (Shift_JIS, EUC-JP and Aozora Bunko markup handled), with furigana
  on all words, only on less common words, only on words you have looked up,
  or off; words can be coloured by how rare they are. Tap a word to look it up
  (tap again inside it for a part: 大統領 → 統領 → 統);
  ‹ › steps through the words of a sentence. Mincho or Gothic font, adjustable
  size and line spacing.
- **Dictionaries**: standard Yomitan dictionary files. "Get standard
  dictionaries" downloads Jitendex, KANJIDIC (kanji meanings and readings under
  each result), the JPDB frequency list and JMnedict's katakana names in the background, with progress in a
  notification; or import any Yomitan .zip. Conjugated words are
  found from their dictionary form (食べさせられた → 食べる), and spellings of
  one entry are shown as one result.
- **Library tabs**: Books · Web (pages and articles you saved) · Texts (pasted
  text, .txt files) · News (news stories you saved). The news feed (☰ → News)
  keeps stories offline for a week by itself; those stay in the feed. An Aozora
  story's web page or .zip download opens as a book with the author's readings.
  Long books open at once (furigana fills in from where you left off).
  The app reopens on the screen, and the line, where you left off.
- **Lyrics**: search for a song by title or artist, or take the one playing in
  your music app, and read it with furigana; saved songs open offline. The text
  comes from [LRCLIB](https://lrclib.net), whose users add it; none is included.
  One tap opens the title on Uta-Net or J-Lyric in the built-in browser.
- **Words**: ▶ says a word with the phone's own text-to-speech; ★ saves a word with the sentence you found it in; review them as
  flashcards (spaced: 1, 3, 7, 14, 30, 90 days), or export a tab-separated
  file that Anki (File → Import) or a spreadsheet can open.

Licensed GPL-3.0 (see `LICENSE`). Status: works and is in daily use, still a
work in progress. Tested on Android 11.

## Install

Download `YomiPop-<version>.apk` from the
[Releases](https://github.com/turgonmll/yomipop/releases) page on your phone
and open it (Android asks you to allow installing from your browser or file
app once). Android 8 or newer. Then open YomiPop → ☰ → Dictionaries & settings
and download a dictionary (Jitendex is a good start).

Release APKs are signed with the YomiPop key; its certificate SHA-256 is
`13:48:F4:A8:AB:59:F9:DC:FA:52:C0:12:A3:AC:FC:93:0E:47:FF:CE:3D:CD:1B:62:70:B0:C0:EE:E5:AF:E4:77`
(check with `apksigner verify --print-certs`).

## Privacy

No ads, no analytics, no accounts. The app only goes online for what you ask
for: dictionary downloads, web pages you open, and news from the sites in the News tabs. For the photos in
the News list (not GIGAZINE's) it reads the start of each listed story's public page for its
link-preview picture (`og:image`), once per story; pictures are kept in the
app's cache folder.

News for offline (on by default, Settings → "Save news for offline"): when you
open the app, it loads the news sites' public RSS feeds and then reads each new
story of NHK, BBC, HuffPost and CNN in a hidden page, the same way it does when you open one, one at a time,
using your own NHK ONE sign-in for NHK's. Stories and their photos are kept on the phone
for a week, then deleted. It waits 5 seconds between CNN pages, as that site asks; GIGAZINE
asks for 100 seconds, so its stories load only when you open them (and are then kept too). This also runs on mobile data and tethering unless you
turn on "Only on Wi-Fi".

Lyrics: your search words, or the title and artist of the song playing when you
tap "Song playing now", are sent to lrclib.net. That button needs Android's
notification access (off until you turn it on), the only way to see what another
app is playing; notifications themselves are never read.

Auto-popup on copy (off by default) needs Android's READ_LOGS permission, which
can only be granted from a computer with adb; the Settings tab explains how.
Android doesn't let background apps read the clipboard. When you copy, it writes
a line to the system log saying it refused to tell YomiPop. The app watches
the clipboard part of the log for that line, then opens for a moment to read
the copied text. Nothing from the log is kept. On Android 13 and newer, Android
also asks whether YomiPop may read the device logs, and asks only while a
YomiPop screen is open; so after turning auto-popup on, and after each phone
restart, it starts working once you have opened YomiPop (or its popup) and chosen
"Allow one-time access".
Only one app can read a copy: if another app's copy popup is on (Kata's, for
example), it wins, so turn that one off. Auto-popup was tested on Android 11 and 16. Text marked sensitive (passwords
from a password manager) is ignored.

Popup lookups are listed under Search (recent lookups, on the phone only; clear
them there). Android's own backup keeps your saved texts, words and settings,
but not the lookup history and not the dictionaries.

## Building

Needs JDK 21 and the Android SDK (platform 37.2, build-tools 37.0.0,
platform-tools). Gradle itself is not needed: `./gradlew` downloads it.

```
export ANDROID_HOME=~/Android/Sdk        # wherever your SDK is
./install.sh           # build the optimised release app and install it over USB
./install.sh build     # build only
./install.sh debug     # debug build; keeps the last web page the article
                       # loader read in cache/last-page.html, for troubleshooting
```

Gradle signs both builds with the SDK's local debug key
(`~/.android/debug.keystore`). On the maintainer's computer `install.sh` then
signs them with the YomiPop release key (with a key-rotation lineage from the
earlier debug key, so older installs update in place) and writes
`app/build/outputs/YomiPop-<version>.apk`. Without that key your build stays
debug-signed: it installs over your own earlier builds, but not over a release
APK (uninstall that first).

### Tests

```
./gradlew :core:testDebugUnitTest
```

runs the engine tests on the computer. A small dictionary built inside the
tests covers import, lookup and furigana without downloads; the tests against
the real dictionaries need `tools/fetch-test-data.sh` (about 60 MB into
`testdata/`) and are skipped without it. The SQLite store is tested with
Robolectric.

### Updating Yomitan's deinflection rules

Needs Node.js:

```
git clone --depth 1 https://github.com/yomidevs/yomitan /tmp/yomitan
node tools/export-transforms.mjs /tmp/yomitan core/src/main/assets/ja-transforms.json
```

`tools/fetch-readability.sh` (needs npm) updates Mozilla Readability in the app's assets.

## Layout

```
core/     engine (Android library): Yomitan dictionary import, SQLite store,
          deinflection, lookup, furigana (Kuromoji), text file decoding
app/      the app (id japreader.app)
          japreader.reader  main screen, library, news, article loader, reading view
          japreader.lookup  popup, furigana card, Quick Settings tile,
                            auto-popup, search, saved words, settings
          japreader.ui      theme, dictionary result views, image loading
tools/    rule export, test data and Readability fetch scripts
```

## Credits

Code and data in this repository:

- [Yomitan](https://github.com/yomidevs/yomitan) (GPL-3.0): the deinflection
  rules (`core/src/main/assets/ja-transforms.json`, exported by
  `tools/export-transforms.mjs`); the lookup order and text variants follow
  its translator (noted in the source files).
- [Kuromoji](https://github.com/atilika/kuromoji) (Apache-2.0) with the IPADIC
  dictionary (IPA license, notice included in Kuromoji's NOTICE file) for word
  splitting and readings.
- [Mozilla Readability](https://github.com/mozilla/readability) 0.6.0
  (Apache-2.0, `app/src/main/assets/readability`) to pull article text out of
  web pages.
- The auto-popup method (clipboard listener, ClipboardService log line, short
  focused activity) is the one [KDE Connect](https://invent.kde.org/network/kdeconnect-android)
  (GPL) uses.

JLPT word levels (`app/src/main/assets/jlpt.tsv`, built from
[open-anki-jlpt-decks](https://github.com/jamsinclair/open-anki-jlpt-decks), MIT,
which is based on Jonathan Waller's JLPT lists, tanos.co.uk, CC BY).

Stories included in the app (`app/src/main/assets/books`): 19 works from
[Aozora Bunko](https://www.aozora.gr.jp/) (青空文庫), as Aozora publishes them, with the
volunteers' credits (shown at the end of each story). Titles, authors and publication
dates are in `Books.kt`. 15 are out of copyright. These four are **not** covered by this
repository's GPL: they are © their authors, for non-commercial use, unchanged only:

- 片岡義男: 夏と少年の短篇 (`56182.txt`), 彼のオートバイ、彼女の島 (`56911.txt`), 道順は彼女に訊く
  (`56796.txt`), [CC BY-NC-ND 2.1 JP](https://creativecommons.org/licenses/by-nc-nd/2.1/jp/)
- 澤西祐典: くじらようかん (`61170.txt`), [CC BY-NC-ND 4.0](https://creativecommons.org/licenses/by-nc-nd/4.0/)

Two more, 神さんが降りてきた。 (植松眞人) and われらリフター (佐野良二), allow only personal copies, so
they are not included: the app downloads them from the authors' sites when you open them.

Dictionaries the app downloads when you ask (not included here):

- [KANJIDIC](https://www.edrdg.org/wiki/index.php/KANJIDIC_Project) by the
  Electronic Dictionary Research and Development Group, CC BY-SA 4.0, in the
  Yomitan builds from [jmdict-yomitan](https://github.com/yomidevs/jmdict-yomitan).
- [Jitendex](https://jitendex.org), CC BY-SA 4.0, built from the EDRDG's
  [JMdict](https://www.edrdg.org/jmdict/j_jmdict.html).
- [JMnedict](https://www.edrdg.org/enamdict/enamdict_doc.html) by the same group,
  CC BY-SA 4.0, also from jmdict-yomitan; only its names in katakana are kept.
- The JPDB frequency list from
  [Kuuuube/yomitan-dictionaries](https://github.com/Kuuuube/yomitan-dictionaries).

News: the public RSS feeds of NHK, BBC News Japan, HuffPost Japan, CNN.co.jp and GIGAZINE. Full NHK stories need an NHK ONE sign-in, done by
you in the app's built-in browser.

## Design

The light look (flat white pages, big bold titles, news with photos,
readings in red 【よみ】) is modelled on TangoRisto, a Japanese reader that has
been discontinued; its source has no license, so only the ideas are used, no
code. The dark theme follows Kata's dark colours (the standard Material dark
palette), taken from screenshots only. Other projects worth reading: Hoshi Reader, Yomidroid, InstantJPDict.
