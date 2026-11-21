package com.belowdict.app.ui

import androidx.compose.runtime.staticCompositionLocalOf

/** UI strings (Japanese / English). Switchable at runtime from Settings. */
data class Strings(
    val tabDict: String, val tabKanji: String, val tabReader: String, val tabTranslate: String,
    val tabHistory: String, val tabAi: String, val tabSettings: String,
    val searchHint: String, val search: String, val clear: String,
    val radicals: String, val draw: String, val results: String, val words: String, val kanji: String,
    val sentences: String, val names: String, val found: String, val noResults: String, val loadMore: String,
    val otherForms: String, val notes: String, val examples: String, val moreExamples: String, val kanjiInWord: String,
    val common: String, val searchedFor: String, val copy: String, val copied: String,
    val strokes: String, val grade: String, val meanings: String, val onyomi: String, val kunyomi: String, val nanori: String,
    val parts: String, val wordsWith: String, val drawHere: String, val undo: String, val reset: String,
    val readerCapture: String, val readerAuto: String, val readerTapToCopy: String, val readerNeedsA11y: String, val readerEnable: String,
    val readerEmpty: String, val readerHint: String, val readerLookup: String,
    val translateFrom: String, val translateInput: String, val translateOutput: String, val translateBtn: String, val swap: String,
    val translateModelMissing: String, val download: String, val downloading: String,
    val historyEmpty: String, val historyClear: String, val delete: String,
    val aiTitle: String, val aiNotInstalled: String, val aiLoad: String, val aiUnload: String, val aiLoading: String, val aiThinking: String,
    val aiBreakdown: String, val aiExplain: String, val aiTranslate: String, val aiAsk: String, val aiStop: String, val aiClearChat: String,
    val aiImport: String, val aiModel: String, val aiPlaceholder: String,
    val overlay: String, val overlayPermission: String, val swapScreen: String, val openApp: String, val closeOverlay: String, val minimize: String,
    val settings: String, val installing: String, val installingDesc: String,
)

val StringsJa = Strings(
    tabDict = "辞書", tabKanji = "漢字", tabReader = "画面読み", tabTranslate = "翻訳", tabHistory = "歴史", tabAi = "AI", tabSettings = "設定",
    searchHint = "テキスト入力", search = "探", clear = "✕",
    radicals = "部首探索", draw = "手書き", results = "結果", words = "単語", kanji = "漢字", sentences = "例文", names = "名前",
    found = "件", noResults = "結果がありません", loadMore = "もっと見る",
    otherForms = "他の形", notes = "注記", examples = "例文", moreExamples = "例文をもっと", kanjiInWord = "含まれる漢字",
    common = "常用", searchedFor = "検索語", copy = "コピー", copied = "コピーしました",
    strokes = "画", grade = "学年", meanings = "意味", onyomi = "音読み", kunyomi = "訓読み", nanori = "名乗り",
    parts = "部品", wordsWith = "この漢字を含む単語", drawHere = "ここに書いてください（書き順は自由）", undo = "戻す", reset = "消去",
    readerCapture = "上画面を読む", readerAuto = "自動更新", readerTapToCopy = "タップでコピー",
    readerNeedsA11y = "画面読みにはユーザー補助サービスが必要です（端末内のOCRのみ使用）。", readerEnable = "ユーザー補助を開く",
    readerEmpty = "まだテキストがありません", readerHint = "単語をタップするとクリップボードにコピーされます（上・下画面）", readerLookup = "辞書で調べる",
    translateFrom = "方向", translateInput = "入力した日本語テキスト", translateOutput = "出力した英語テキスト", translateBtn = "翻訳", swap = "⇄",
    translateModelMissing = "翻訳モデルが未ダウンロードです（約30MB×2、初回のみ）", download = "ダウンロード", downloading = "ダウンロード中…",
    historyEmpty = "履歴はまだありません", historyClear = "履歴を消去", delete = "削除",
    aiTitle = "AI 文法解説", aiNotInstalled = "AIモデルが未ダウンロードです（任意）", aiLoad = "読み込む", aiUnload = "解放", aiLoading = "モデル読み込み中…",
    aiThinking = "考え中…", aiBreakdown = "文法分解", aiExplain = "単語説明", aiTranslate = "直訳", aiAsk = "質問", aiStop = "停止", aiClearChat = "会話を消去",
    aiImport = "ファイルから読み込む", aiModel = "モデル", aiPlaceholder = "上の検索欄に文・単語を入力して「文法分解」などを押してください",
    overlay = "オーバーレイ", overlayPermission = "オーバーレイ表示の許可が必要です", swapScreen = "画面を切り替え", openApp = "アプリを開く", closeOverlay = "オーバーレイ終了", minimize = "最小化",
    settings = "設定", installing = "辞書を準備中…", installingDesc = "初回のみ：内蔵辞書データを展開しています（オフライン）",
)

val StringsEn = Strings(
    tabDict = "Dictionary", tabKanji = "Kanji", tabReader = "Screen", tabTranslate = "Translate", tabHistory = "History", tabAi = "AI", tabSettings = "Settings",
    searchHint = "Search (日本語, romaji, English, #tags)", search = "Go", clear = "✕",
    radicals = "Radicals", draw = "Draw", results = "Results", words = "Words", kanji = "Kanji", sentences = "Sentences", names = "Names",
    found = "found", noResults = "No results", loadMore = "More words",
    otherForms = "Other forms", notes = "Notes", examples = "Example sentences", moreExamples = "More sentences", kanjiInWord = "Kanji in this word",
    common = "common", searchedFor = "Searched for", copy = "Copy", copied = "Copied",
    strokes = "strokes", grade = "Grade", meanings = "Meanings", onyomi = "On", kunyomi = "Kun", nanori = "Nanori",
    parts = "Parts", wordsWith = "Words containing this kanji", drawHere = "Draw here (any stroke order)", undo = "Undo", reset = "Clear",
    readerCapture = "Read top screen", readerAuto = "Auto refresh", readerTapToCopy = "Tap to copy",
    readerNeedsA11y = "The screen reader needs the Below Dict accessibility service (on-device OCR only).", readerEnable = "Open accessibility settings",
    readerEmpty = "No text yet", readerHint = "Tap a word on either screen to copy it to the clipboard", readerLookup = "Look up",
    translateFrom = "Direction", translateInput = "Text to translate", translateOutput = "Translation", translateBtn = "Translate", swap = "⇄",
    translateModelMissing = "Translation models not downloaded yet (≈30 MB each, one time)", download = "Download", downloading = "Downloading…",
    historyEmpty = "No history yet", historyClear = "Clear history", delete = "Delete",
    aiTitle = "AI grammar helper", aiNotInstalled = "No AI model downloaded (optional)", aiLoad = "Load", aiUnload = "Unload", aiLoading = "Loading model…",
    aiThinking = "Thinking…", aiBreakdown = "Break down", aiExplain = "Explain word", aiTranslate = "Literal translation", aiAsk = "Ask", aiStop = "Stop", aiClearChat = "Clear chat",
    aiImport = "Import file", aiModel = "Model", aiPlaceholder = "Type a sentence, word or expression in the search bar, then tap Break down",
    overlay = "Overlay", overlayPermission = "Overlay permission is required", swapScreen = "Move to other screen", openApp = "Open app", closeOverlay = "Exit overlay", minimize = "Minimize",
    settings = "Settings", installing = "Preparing dictionary…", installingDesc = "First launch only: unpacking the built-in dictionary (offline)",
)

val LocalStrings = staticCompositionLocalOf { StringsJa }
