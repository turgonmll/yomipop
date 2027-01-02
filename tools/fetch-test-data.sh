#!/usr/bin/env bash
# Download the dictionaries the core tests use into testdata/ (not in git).
# JMdict for Yomitan: built by github.com/yomidevs/jmdict-yomitan from the EDRDG's JMdict (CC BY-SA 4.0).
# KANJIDIC and JMnedict (EDRDG, CC BY-SA 4.0), Jitendex (CC BY-SA 4.0, jitendex.org) and the JPDB frequency list
# (github.com/Kuuuube/yomitan-dictionaries): the app's other one-tap downloads. Tests that need a
# file that is missing are skipped.
set -euo pipefail
mkdir -p "$(dirname "$0")/../testdata"
cd "$(dirname "$0")/../testdata"
get() {
    echo "Downloading $2"
    curl -fL --progress-bar -o "$1" "$2"
}
get JMdict_english.zip https://github.com/yomidevs/jmdict-yomitan/releases/latest/download/JMdict_english.zip
get jitendex-yomitan.zip https://github.com/stephenmk/stephenmk.github.io/releases/latest/download/jitendex-yomitan.zip
get KANJIDIC_english.zip https://github.com/yomidevs/jmdict-yomitan/releases/latest/download/KANJIDIC_english.zip
get JMnedict.zip https://github.com/yomidevs/jmdict-yomitan/releases/latest/download/JMnedict.zip
get JPDB_freq.zip https://raw.githubusercontent.com/Kuuuube/yomitan-dictionaries/main/dictionaries/JPDB_v2.2_Frequency_Kana_2024-10-13.zip
ls -l ./*.zip
