# CLAUDE.md

Managed by: Claude Code.

One Android app (`app/`, id japreader.app), YomiPop (named 2026-12-19; before
that "JP Reader"; code packages keep the old `japreader` name), with one launcher
icon (user's choice 2026-12-17; before that two icons, a lookup app and a reader), on
the `core` library; see
README.md for layout, setup and build. Kotlin + Jetpack Compose, built with the
Gradle wrapper; `./install.sh` builds and installs on the user's phone over adb
(`~/Android/Sdk/platform-tools/adb`).

- License GPL-3.0: code from GPL projects (Yomitan, Hoshi Reader, Yomidroid)
  may be reused with attribution. TangoRisto has no license: ideas only, never
  copy its code. Kata is closed source: never decompile it.
- Testing on the phone: don't tap or type on it over adb without asking.
  Screenshots and `am start` intents are fine.
- No ads, analytics or network calls beyond what the user triggers. Exception,
  the user's wish 2026-12-18: opening the app saves NHK stories (and, added at
  the user's wish 2026-12-27, BBC News Japan's; 2026-12-30, HuffPost Japan's and CNN.co.jp's) for a week, on
  any connection by default (user's choice; "Only on Wi-Fi" is an option)
  (NewsStore/NewsPrefetcher; switches in Settings), through the same WebView
  and the user's own sign-in, one story at a time.
- News sites: `News.SITES`. Respect each robots.txt Crawl-delay (CNN 5 s; GIGAZINE 100 s, so
  its stories load only when opened). ITmedia's RSS conditions want apps to ask first
  and forbid trimming its content: only a bookmark in the in-app browser, no feed.
- Newer books (2027-01-01): Kakuyomu and Tadoku are bookmarks in the in-app browser. Kakuyomu's
  terms allow copies for personal use, not overloading it: the next chapter loads only when
  the user taps Next chapter. Shōsetsuka ni Narō (syosetu.com)
  forbids automated access other than its API: never fetch its chapters automatically.
- Modern books (user's wish 2027-01-01): four CC BY-NC-ND texts are in assets; never edit those
  files, and the app must stay free. Books without such a licence are downloaded on tap, never
  put in the repo. The licence can be in the text file's credits and missing on its Aozora card.
- Plan: 1 skeleton (done), 2 core engine (done; furigana and Anki come with the
  apps that use them),
  3 lookup (selection menu, Share, QS tile, popup, copy auto-popup via the
  adb READ_LOGS grant; done, works on the phone), 4 reader (paste/URL/news,
  furigana, tap lookup; done 2026-12-17, NHK works after the user's own NHK ONE
  sign-in in the in-app page). Anki: TSV export only (AnkiDroid not installed).
- Look follows TangoRisto's design (user's wish 2026-12-17, from its Play Store
  screenshots): flat white/black, ☰ drawer, big bold page titles, news photos.
  Dark theme follows Kata's dark colours (user's wish 2026-12-18, from screenshots).
  News photos come from each story page's public og:image tag (not the story
  text, not an NHK API).
- Lyrics (user's wish 2026-12-27): LRCLIB only when the user searches or taps "Song
  playing now"; one request at a time. Uta-Net (its terms forbid scraping and copying)
  and J-Lyric are only opened at their own search page, never scraped. UtaTen was tried
  2026-12-27: its search returns an empty page. Never put real lyrics in the repo, tests or docs.
- NHK ONE gates full stories behind sign-in: never call NHK's APIs directly or
  work around the check; the user signs in inside the app's WebView.
- Debug builds save the last page the article loader read to
  cache/last-page.html (read with `adb shell run-as japreader.app cat ...`).
