# 下部辞書２．０ — Below Dict 2.0

A Japanese study companion for the **bottom screen of the AYN Thor**. Everything runs on the device; the internet is only used if you choose to download optional models.

**Install:** copy `BelowDict2.0.apk` to the Thor, open it on the bottom screen, and allow installing from unknown sources. The first launch unpacks the dictionary (about 400 MB, roughly 30 s).

## Tabs (side panel, always on the left)

| Tab | What it does |
|---|---|
| 辞書 Dictionary | Searches like Jisho: Japanese, conjugated words (食べなかった → 食べる), romaji (`taberu`), English (`eat`, `"to eat"`), wildcards (`食*`, `*物`, `食?る`), tags (`#common #jlpt-n5 #verb #adj #noun #godan #transitive …`, any JMdict code such as `#v5k`), and scope tags (`#kanji water`, `#sentences 猫`, `#names`). **部首探索** opens the radical picker and **手書き** opens handwriting input. A kanji you pick is added to the search bar. Tap a word card to expand it (other forms, notes, kanji, example sentences). Long-press to copy. |
| 漢字 Kanji | Handwriting pad plus kanji details: meanings, on/kun/nanori readings, stroke count, JLPT, grade, WaniKani level, frequency, parts, stroke-order frames, and words that use the kanji. |
| 画面読み Screen | Reads the top screen (UI text and/or on-device OCR) into a copyable text box. **While this tab is selected, tapping a word on the top screen copies it to the clipboard** and shows its meaning. In overlay mode this also works on the bottom screen. |
| 翻訳 Translate | Japanese ↔ English using ML Kit's on-device models, or the local AI model. |
| 歴史 History | Your past searches. Tap one to search it again. The search bar filters the list. |
| AI | Optional local LLM that breaks down grammar, explains words, translates literally, or answers questions. |
| 設定 Settings | Theme (dark / AMOLED / light / system), accent colour, UI language (日本語/English), text size, side-panel width, dictionary, handwriting, screen-reader, overlay, AI and history options. |

**Search bar:** always at the top, with **探** (search) and **✕** (clear) to its right. Pressing 探 acts on the current tab: it searches on 辞書, translates on 翻訳 and runs the AI on AI.

**Overlay mode:** the button at the bottom right hides the app and leaves a draggable **辞** bubble. Tap the bubble to open the full app as a floating panel over your game. The panel's buttons are ✕ (exit overlay), ⤢ (back to the full app) and minimise.

## One-time setup on the Thor
1. **Screen reading and tap-to-copy:** Settings → Accessibility → *Below Dict 2.0 – screen reader* → On. The 画面読み tab has a shortcut button.
2. **Overlay:** allow *Display over other apps* when asked (or from 設定 → Overlay).
3. **Optional downloads** (one time each; after that everything works offline):
   - Translation models (about 30 MB × 2): 翻訳 tab → ダウンロード
   - ML Kit handwriting model, if you choose the ML Kit engine: 設定 → 手書き
   - AI model: AI tab or 設定 → AI. Choices:
     - **Gemma 4 E2B** (recommended, 2.5 GB, strong Japanese)
     - **Gemma 4 E4B** (best quality, 3.5 GB, about 5 GB of RAM; fits alongside a game on the 16 GB Thor Max)
     - **Qwen3 1.7B** (0.9 GB, fast)
     - **TinySwallow 1.5B** (Japanese-tuned)
     - any other `.litertlm` file you import

     The model is loaded only when you first ask it something. Turn on "Keep loaded" to keep it in memory all the time.
4. **Kotoba decks (optional):** 設定 → Kotobaデッキ → *Sign in with Discord* (kotobaweb.com login), then add one or more of your [custom decks](https://kotobaweb.com/dashboard/decks) with *Load my decks* or by pasting a deck link, and tap the deck that new words should go to. After that, the screen-reader tap popup has a **＋ Add to <deck>** button, or **− Remove from <deck>** if the word is already in it. Cards are question = dictionary form, answers = reading(s), comment = meaning. Needs internet.
5. If the wrong screen is read, set 設定 → 画面読み → 上画面 to the right display.

## Data (the same sources Jisho.org uses)
- **JMdict:** 219,176 entries
- **JMnedict:** 743,691 names
- **Tatoeba / Tanaka corpus:** 233,168 example sentences with English, plus 1.15 M word ↔ sentence links
- **KANJIDIC2:** 13,108 kanji
- **RADKFILE/KRADFILE:** radicals
- **JmdictFurigana:** furigana
- **Jonathan Waller's lists:** JLPT levels
- **KanjiVG:** handwriting templates and stroke order. Built-in handwriting matching ignores stroke order and direction.

Licences: EDRDG CC BY-SA 4.0 · Tatoeba CC BY 2.0 FR · KanjiVG CC BY-SA 3.0.

## Building (all on D:)
Data and toolchain aren't in the repository (they're large). On a fresh clone:
1. Put a JDK 17, Android SDK (platform 36, build-tools 36) and Gradle under `_tools\`, matching the paths in `env.ps1`.
2. Run `tools\download_data.ps1` to fetch JMdict, Tatoeba, KANJIDIC2, KanjiVG etc. into `_data\raw`.
3. Run `.\build.ps1 -Data` to generate the databases and build the APK.

Release signing reads `keystore.properties` (keys `storeFile`, `storePassword`, `keyAlias`, `keyPassword`). Without that file, builds use the debug key.

```powershell
.\build.ps1            # release APK  -> BelowDict2.0.apk
.\build.ps1 -Data      # re-generate the databases from _data\raw first (python tools\build_db.py)
.\build.ps1 -Install   # build and adb-install on a USB-connected Thor
```
`env.ps1` points the JDK, Android SDK, Gradle cache, Android user home and TEMP at `_tools\`, so nothing is written to C:.

**Folders:**
- `app/`: Kotlin/Compose source
- `tools/build_db.py`: data pipeline
- `_data/raw`: downloaded sources
- `_data/out`: generated `dict.db`, `names.db`, `strokes.bin`
- `_tools/`: toolchain plus a test emulator AVD
