package com.belowdict.app.ui

import android.content.Intent
import android.hardware.display.DisplayManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.belowdict.app.App
import com.belowdict.app.KotobaLoginActivity
import com.belowdict.app.ai.AiEngine
import com.belowdict.app.data.KotobaDeck
import com.belowdict.app.data.KotobaDecks
import com.belowdict.app.hw.MlKitInk
import com.belowdict.app.reader.ScreenTextService
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable
fun SettingsScreen() {
    val s = App.settings
    val ctx = App.ctx
    val scope = rememberCoroutineScope()
    val filter = App.query.text.trim().lowercase()
    val sec = App.settingsSection
    Column(Modifier.fillMaxSize()) {
    // settings are split into tabs so each page stays short
    val sections = listOf(
        "appearance" to L("表示", "Appearance"), "dictionary" to L("辞書", "Dictionary"), "handwriting" to L("手書き", "Handwriting"),
        "reader" to L("画面読み", "Screen reader"), "kotoba" to L("Kotobaデッキ", "Kotoba decks"), "translator" to L("翻訳", "Translator"), "overlay" to L("オーバーレイ", "Overlay"),
        "ai" to "AI", "history" to L("履歴", "History"), "about" to L("情報", "About"),
    )
    androidx.compose.foundation.lazy.LazyRow(Modifier.fillMaxWidth().padding(bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        items(sections.size) { i ->
            val (key, label) = sections[i]
            BoxButton(label, Modifier.height(36.dp), selected = sec == key, fontSize = 14.sp) { App.settingsSection = key }
        }
    }
    LazyColumn(Modifier.fillMaxWidth().weight(1f), contentPadding = ListBottomPadding) {
        if (sec == "appearance") item {
            Group(L("表示", "Appearance"), filter) {
                Label(L("プリセット", "Presets"))
                @OptIn(ExperimentalLayoutApi::class)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (p in StylePresets) PresetChip(p)
                }
                Choice(L("テーマ", "Theme"), listOf("dark" to L("ダーク", "Dark"), "black" to L("真っ黒", "AMOLED black"), "light" to L("ライト", "Light"), "system" to L("端末に合わせる", "System")), s.themeMode) { s.themeMode = it }
                Label(L("アクセントカラー", "Accent colour"))
                @OptIn(ExperimentalLayoutApi::class)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Accents.forEachIndexed { i, a ->
                        Box(
                            Modifier.size(30.dp).clip(CircleShape).background(a.color)
                                .border(if (s.accent == i) 3.dp else 0.dp, MaterialTheme.colorScheme.onBackground, CircleShape)
                                .clickable { s.accent = i }
                        )
                    }
                }
                Choice(L("表示言語", "Display language"), listOf("ja" to "すべて日本語", "mixed" to L("英語（サイドパネル・検索欄は日本語）", "English (Japanese side panel & search bar)"), "en" to "All English"), s.uiLanguage) { s.uiLanguage = it }
                SliderRow(L("文字の大きさ", "Text size"), s.fontScale, 0.7f..1.6f, "${(s.fontScale * 100).roundToInt()}%") { s.fontScale = (it * 20).roundToInt() / 20f; s.fontScaleBeforePreset = -1f /* a size chosen by hand is kept */ }
                SliderRow(L("サイドパネルの幅", "Side panel width"), s.sidebarWidth.toFloat(), 56f..140f, "${s.sidebarWidth}dp") { s.sidebarWidth = it.roundToInt() }
                Toggle(L("サイドパネルにアイコン表示", "Icons in side panel"), s.compactSidebar) { s.compactSidebar = it }
                Toggle(L("右下のオーバーレイボタン", "Overlay button (bottom right)"), s.showOverlayButton) { s.showOverlayButton = it }
            }
        }
        if (sec == "dictionary") item {
            Group(L("辞書", "Dictionary"), filter) {
                Toggle(L("入力中に検索", "Search as you type"), s.searchAsYouType) { s.searchAsYouType = it }
                Toggle(L("ふりがな表示", "Show furigana"), s.showFurigana) { s.showFurigana = it }
                Toggle(L("ローマ字表示", "Show romaji"), s.showRomaji) { s.showRomaji = it }
                Toggle(L("タグ表示（常用・JLPT）", "Show tags (common, JLPT)"), s.showTags) { s.showTags = it }
                Toggle(L("人名・地名も検索", "Include names (JMnedict)"), s.includeNames) { s.includeNames = it }
                Toggle(L("選んだ漢字を検索欄に追加（オフ＝置き換え）", "Picked kanji are appended to the search (off = replace)"), s.appendKanjiToSearch) { s.appendKanjiToSearch = it }
                SliderRow(L("1ページの件数", "Results per page"), s.resultsPerPage.toFloat(), 10f..100f, "${s.resultsPerPage}") { s.resultsPerPage = (it / 10).roundToInt() * 10 }
                SliderRow(L("単語ごとの例文数", "Example sentences per word"), s.sentencesPerWord.toFloat(), 0f..20f, "${s.sentencesPerWord}") { s.sentencesPerWord = it.roundToInt() }
                SliderRow(L("検索結果の例文数", "Sentences in search results"), s.sentencesInSearch.toFloat(), 0f..30f, "${s.sentencesInSearch}") { s.sentencesInSearch = it.roundToInt() }
            }
        }
        if (sec == "handwriting") item {
            Group(L("手書き", "Handwriting"), filter) {
                Choice(L("認識エンジン", "Recognition engine"), listOf("builtin" to L("内蔵（書き順自由）", "Built-in (any stroke order)"), "mlkit" to "ML Kit", "both" to L("両方", "Both")), s.hwEngine) { s.hwEngine = it }
                var mlReady by remember { mutableStateOf<Boolean?>(null) }
                var mlBusy by remember { mutableStateOf(false) }
                LaunchedEffect(Unit) { mlReady = MlKitInk.isDownloaded() }
                if (s.hwEngine != "builtin") Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(L("ML Kit 手書きモデル: ", "ML Kit handwriting model: ") + when (mlReady) { true -> "✓"; false -> L("未ダウンロード", "not downloaded"); null -> "…" },
                        fontSize = 12.sp, color = currentExtra.dim, modifier = Modifier.weight(1f))
                    if (mlBusy) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                    else if (mlReady == false) BoxButton(L("ダウンロード", "Download"), fontSize = 12.sp) {
                        mlBusy = true
                        scope.launch { runCatching { MlKitInk.download() }; mlReady = MlKitInk.isDownloaded(); mlBusy = false }
                    }
                }
                Toggle(L("選んだら手書きを消去", "Clear pad after picking a kanji"), s.hwAutoClear) { s.hwAutoClear = it }
            }
        }
        if (sec == "reader") item {
            Group(L("画面読み", "Screen reader"), filter) {
                val connected = ScreenTextService.connected.value
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(L("ユーザー補助サービス: ", "Accessibility service: ") + if (connected) "✓" else L("オフ", "off"), fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onBackground, modifier = Modifier.weight(1f))
                    BoxButton(L("設定を開く", "Open settings"), fontSize = 12.sp) { ctx.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                }
                val displays = remember { ctx.getSystemService(DisplayManager::class.java).displays.map { it.displayId to "${it.displayId}: ${it.name}" } }
                Choice(L("上画面（読み取る画面）", "Top screen (to read)"), listOf("-1" to L("自動", "Auto")) + displays.map { it.first.toString() to it.second }, s.topDisplayId.toString()) { s.topDisplayId = it.toInt() }
                Choice(L("読み取り方法", "Text source"), listOf("ocr" to L("OCR（画面に見える文字のみ）", "OCR (only what is visible)"), "both" to L("OCR＋UIテキスト", "OCR + UI text"), "ui" to L("UIテキストのみ", "UI text only")), s.readerSource) { s.readerSource = it }
                Choice(L("文字の向き", "Text direction"), listOf("auto" to L("自動", "Auto"), "horizontal" to L("横書き", "Horizontal"), "vertical" to L("縦書き（右→左）", "Vertical (right → left)")), s.readerTextDirection) { s.readerTextDirection = it }
                Toggle(L("縦書きを横並びにして読み直す（精度向上・少し遅い）", "Re-read vertical text as horizontal rows (more accurate, a bit slower)"), s.readerVerticalReread) { s.readerVerticalReread = it }
                Toggle(L("日本語を含む行だけ読み取る（時計・URLなどを除外）", "Only keep lines with Japanese (skip clocks, URLs …)"), s.readerJapaneseOnly) { s.readerJapaneseOnly = it }
                SliderRow(L("自動更新の間隔", "Auto refresh interval"), s.readerInterval.toFloat(), 1f..15f, "${s.readerInterval}s") { s.readerInterval = it.roundToInt() }
                Toggle(L("タップでコピー（画面読みタブ選択中）", "Tap to copy (while Screen tab is selected)"), s.tapToCopy) { s.tapToCopy = it }
                Choice(L("コピーする範囲", "What to copy"), listOf("word" to L("単語", "Word"), "line" to L("行", "Whole line")), s.tapCopyMode) { s.tapCopyMode = it }
                Toggle(L("オーバーレイ中は下画面でもタップでコピー", "Also tap-to-copy on the bottom screen in overlay mode"), s.tapOnBottomInOverlay) { s.tapOnBottomInOverlay = it }
                Toggle(L("タップをゲームにも渡す", "Pass taps through to the game"), s.tapPassThrough) { s.tapPassThrough = it }
                Toggle(L("意味のポップアップ表示", "Show meaning popup"), s.tapPopup) { s.tapPopup = it }
                Toggle(L("コピーした単語を検索欄に入れる", "Put copied word in the search bar"), s.tapAddToSearch) { s.tapAddToSearch = it }
            }
        }
        if (sec == "kotoba") item {
            Group(L("Kotobaデッキ", "Kotoba decks"), filter) { KotobaSettings() }
        }
        if (sec == "translator") item {
            Group(L("翻訳", "Translator"), filter) {
                Choice(L("翻訳エンジン", "Engine"), listOf("mlkit" to "ML Kit", "ai" to L("AIモデル", "AI model")), s.translatorEngine) { s.translatorEngine = it }
                val st = App.translateState
                LaunchedEffect(Unit) { st.checkModels() }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(L("ML Kit 翻訳モデル（日・英）: ", "ML Kit models (ja/en): ") + when (st.modelsReady) { true -> "✓"; false -> L("未ダウンロード", "not downloaded"); null -> "…" },
                        fontSize = 12.sp, color = currentExtra.dim, modifier = Modifier.weight(1f))
                    if (st.downloading) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                    else if (st.modelsReady == false) BoxButton(L("ダウンロード", "Download"), fontSize = 12.sp) { st.download() }
                }
            }
        }
        if (sec == "overlay") item {
            Group(L("オーバーレイ", "Overlay"), filter) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(L("他のアプリの上に表示: ", "Display over other apps: ") + if (Settings.canDrawOverlays(ctx)) "✓" else L("未許可", "not allowed"),
                        fontSize = 13.sp, color = MaterialTheme.colorScheme.onBackground, modifier = Modifier.weight(1f))
                    BoxButton(L("許可", "Allow"), fontSize = 12.sp) {
                        ctx.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${ctx.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    }
                }
                SliderRow(L("ボタンの大きさ", "Bubble size"), s.bubbleSize.toFloat(), 36f..90f, "${s.bubbleSize}dp") { s.bubbleSize = it.roundToInt() }
                SliderRow(L("ボタンの不透明度", "Bubble opacity"), s.bubbleOpacity, 0.2f..1f, "${(s.bubbleOpacity * 100).roundToInt()}%") { s.bubbleOpacity = it }
                SliderRow(L("パネルの大きさ", "Panel size"), s.overlayPanelScale, 0.5f..1f, "${(s.overlayPanelScale * 100).roundToInt()}%") { s.overlayPanelScale = it }
                BoxButton(L("ボタン位置をリセット", "Reset bubble position"), fontSize = 12.sp) { s.bubbleX = -1; s.bubbleY = -1 }
            }
        }
        if (sec == "ai") item {
            Group("AI", filter) {
                AiModelCard(showAll = true)
                ImportModelButton()
                Choice(L("実行方法", "Backend"), listOf("gpu" to "GPU", "cpu" to "CPU"), s.aiBackend) { s.aiBackend = it; AiEngine.unload() }
                Toggle(L("常に読み込んでおく（オフ＝使う時だけ）", "Keep loaded all the time (off = load only when asked)"), s.aiKeepLoaded) {
                    s.aiKeepLoaded = it; if (it && AiEngine.isInstalled()) App.scope.launch { AiEngine.ensureLoaded() }
                }
                Toggle(L("辞書データで回答を補強", "Ground answers with dictionary entries"), s.aiUseDictionary) { s.aiUseDictionary = it }
                Choice(L("回答の長さ", "Response length"), listOf(
                    "short" to L("短い（約80語）", "Short (~80 words)"), "medium" to L("普通（約200語）", "Medium (~200 words)"),
                    "long" to L("長い（約500語）", "Long (~500 words)"), "none" to L("制限なし", "No limit")
                ), s.aiAnswerLength) { s.aiAnswerLength = it }
                Choice(L("回答の言語", "Answer language"), listOf("en" to "English", "ja" to "日本語"), s.aiAnswerLanguage) { s.aiAnswerLanguage = it; AiEngine.clearChat() }
                SliderRow(L("創造性（温度）", "Creativity (temperature)"), s.aiTemperature, 0f..1.2f, "%.2f".format(s.aiTemperature)) { s.aiTemperature = (it * 20).roundToInt() / 20f }
                Label(L("追加の指示（任意）", "Extra instructions (optional)"))
                Box(Modifier.fillMaxWidth().border(1.dp, currentExtra.border).padding(6.dp)) {
                    BasicTextField(s.aiSystemPrompt, { s.aiSystemPrompt = it }, textStyle = TextStyle(fontSize = 14.sp, color = MaterialTheme.colorScheme.onBackground),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.secondary), modifier = Modifier.fillMaxWidth().height(60.dp))
                }
            }
        }
        if (sec == "history") item {
            Group(L("履歴", "History"), filter) {
                Toggle(L("検索履歴を保存", "Save search history"), s.historyEnabled) { s.historyEnabled = it }
                SliderRow(L("保存する件数", "Max entries"), s.historyMax.toFloat(), 50f..5000f, "${s.historyMax}") { s.historyMax = (it / 50).roundToInt() * 50 }
                BoxButton(LocalStrings.current.historyClear, fontSize = 12.sp) { App.history.clear(); App.showToast("✓") }
            }
        }
        if (sec == "about") item {
            Group(L("データ・ライセンス", "Data & licences"), filter) {
                val m = App.dict?.meta ?: emptyMap()
                Text(
                    L("すべての検索は端末内で行われます。", "All searching happens on the device.") + "\n" +
                        "JMdict: ${m["entries"]} · Tatoeba: ${m["sentences"]} · KANJIDIC2: ${m["kanji"]} · built ${m["built"]}\n\n" +
                        "JMdict, JMnedict, KANJIDIC2, RADKFILE/KRADFILE © EDRDG (CC BY-SA 4.0)\n" +
                        "Example sentences: Tatoeba project (CC BY 2.0 FR)\n" +
                        "Stroke data: KanjiVG © Ulrich Apel (CC BY-SA 3.0)\n" +
                        "Furigana: JmdictFurigana (Doublevil) · JLPT lists: Jonathan Waller / open-anki-jlpt-decks\n" +
                        "Kanji metadata: davidluzgouveia/kanji-data · OCR / translation / ink: Google ML Kit (on-device)\n" +
                        "AI: LiteRT-LM with Gemma / Qwen / TinySwallow (their own licences)",
                    fontSize = 11.sp, color = currentExtra.dim
                )
                Spacer(Modifier.height(16.dp))
                Text(
                    "Designed and Vibed by Battle Chicken", fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.secondary, modifier = Modifier.fillMaxWidth(),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                )
            }
        }
    }
    }
}

/**
 * KotobaWeb custom decks: sign in, add several decks (from the account or by edit link), and pick
 * the one that the screen-reader popup's "Add" button adds words to.
 */
@Composable
private fun KotobaSettings() {
    val s = App.settings
    val scope = rememberCoroutineScope()
    val fg = MaterialTheme.colorScheme.onBackground
    val signedIn = s.kotobaCookie.isNotBlank()
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var accountDecks by remember { mutableStateOf<List<KotobaDeck>?>(null) }
    var link by remember { mutableStateOf("") }
    fun task(block: suspend () -> Unit) {
        if (busy) return
        busy = true; error = null
        scope.launch { runCatching { block() }.onFailure { error = it.message ?: it.toString() }; busy = false }
    }

    Text(
        L("画面読みのポップアップに、選んだデッキへ単語を追加（すでにあれば削除）するボタンを表示します。カードは 問題＝単語、答え＝読み、コメント＝意味 になります。",
            "The screen-reader popup gets a button that adds the word to the selected deck (or deletes it if it's already there). Cards are question = word, answers = reading, comment = meaning."),
        fontSize = 12.sp, color = currentExtra.dim
    )
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("KotobaWeb: " + if (signedIn) L("ログイン済み ✓", "signed in ✓") else L("未ログイン", "not signed in"), fontSize = 13.sp, color = fg, modifier = Modifier.weight(1f))
        if (signedIn) BoxButton(L("ログアウト", "Sign out"), fontSize = 12.sp) { KotobaDecks.signOut(); accountDecks = null }
        else BoxButton(L("Discordでログイン", "Sign in with Discord"), fontSize = 12.sp) {
            App.ctx.startActivity(Intent(App.ctx, KotobaLoginActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
    Toggle(L("追加／削除ボタンを表示（タップのポップアップと辞書）", "Add / delete button (tap popup and dictionary results)"), s.tapDeckButton) { s.tapDeckButton = it }

    // ---- saved decks (radio = where new words go)
    val decks = KotobaDecks.decks()
    val active = KotobaDecks.activeDeck()?.id
    Label(L("デッキ（新しい単語の追加先を選択）", "Decks (pick where new words go)"))
    if (decks.isEmpty()) Text(L("まだデッキがありません。", "No decks yet."), fontSize = 12.sp, color = currentExtra.dim)
    for (d in decks) {
        val sel = d.id == active
        Row(
            Modifier.fillMaxWidth().clip(androidx.compose.foundation.shape.RoundedCornerShape(6.dp))
                .border(if (sel) 2.dp else 1.dp, if (sel) MaterialTheme.colorScheme.secondary else currentExtra.border, androidx.compose.foundation.shape.RoundedCornerShape(6.dp))
                .clickable { KotobaDecks.setActive(d.id) }.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            androidx.compose.material3.RadioButton(sel, { KotobaDecks.setActive(d.id) }, Modifier.size(24.dp))
            Spacer(Modifier.size(8.dp))
            Column(Modifier.weight(1f)) {
                Text(d.name.ifBlank { d.shortName }, fontSize = 14.sp, color = fg, fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal)
                if (d.shortName.isNotBlank()) Text("k!quiz ${d.shortName}", fontSize = 11.sp, color = currentExtra.dim)
            }
            BoxButton("✕", fontSize = 12.sp) { KotobaDecks.remove(d.id) }
        }
    }

    // ---- add from account
    if (signedIn) Row(verticalAlignment = Alignment.CenterVertically) {
        BoxButton(L("自分のデッキを読み込む", "Load my decks"), fontSize = 12.sp) { task { accountDecks = KotobaDecks.fetchMyDecks() } }
    }
    accountDecks?.let { list ->
        val notAdded = list.filter { a -> decks.none { it.id == a.id } }
        if (list.isEmpty()) Text(L("このアカウントにデッキがありません。", "This account has no decks."), fontSize = 12.sp, color = currentExtra.dim)
        else if (notAdded.isEmpty()) Text(L("すべて追加済みです。", "All your decks are added."), fontSize = 12.sp, color = currentExtra.dim)
        @OptIn(ExperimentalLayoutApi::class)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            for (a in notAdded) BoxButton("＋ " + a.name.ifBlank { a.shortName }, fontSize = 13.sp) { KotobaDecks.addDeck(a) }
        }
    }

    // ---- add by link (e.g. a deck someone shared with an edit link)
    Label(L("デッキのリンクかIDで追加", "Add by deck link or ID"))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f).border(1.dp, currentExtra.border).padding(6.dp)) {
            if (link.isEmpty()) Text("kotobaweb.com/dashboard/decks/…", fontSize = 13.sp, color = currentExtra.dim)
            BasicTextField(link, { link = it }, singleLine = true, textStyle = TextStyle(fontSize = 13.sp, color = fg),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.secondary), modifier = Modifier.fillMaxWidth())
        }
        Spacer(Modifier.size(6.dp))
        val signInFirst = L("先にログインしてください。", "Sign in first.")
        BoxButton(L("追加", "Add"), fontSize = 12.sp) {
            if (!signedIn) { error = signInFirst; return@BoxButton }
            val t = link
            task { KotobaDecks.addByLink(t); link = "" }
        }
    }
    if (busy) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
    error?.let { Text("⚠ $it", fontSize = 12.sp, color = MaterialTheme.colorScheme.error) }
}

/** A preset button with a little preview: background colour + accent dot. */
@Composable
private fun PresetChip(p: StylePreset) {
    val active = p.isActive()
    val bg = when (p.themeMode) { "light" -> androidx.compose.ui.graphics.Color(0xFFEFEFEF); "black" -> androidx.compose.ui.graphics.Color.Black; else -> androidx.compose.ui.graphics.Color(0xFF1E2328) }
    val fg = if (p.themeMode == "light") androidx.compose.ui.graphics.Color(0xFF2B2F33) else androidx.compose.ui.graphics.Color(0xFFE6EDF3)
    val accent = Accents.getOrElse(p.accent) { Accents[0] }.color
    Row(
        Modifier.clip(androidx.compose.foundation.shape.RoundedCornerShape(6.dp)).background(bg)
            .border(if (active) 2.5.dp else 1.dp, if (active) accent else currentExtra.border, androidx.compose.foundation.shape.RoundedCornerShape(6.dp))
            .clickable { p.apply() }.padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(12.dp).clip(CircleShape).background(accent))
        Spacer(Modifier.size(6.dp))
        Text(L(p.nameJa, p.nameEn), fontSize = 13.sp, color = fg)
    }
}

/** File picker needs an Activity; it is hidden when Settings is shown inside the overlay panel. */
@Composable
private fun ImportModelButton() {
    if (androidx.activity.compose.LocalActivityResultRegistryOwner.current == null) return
    val scope = rememberCoroutineScope()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch { runCatching { AiEngine.importModel(uri) }.onFailure { App.showToast(it.message ?: "import failed") } }
    }
    BoxButton(LocalStrings.current.aiImport + " (.litertlm)", fontSize = 12.sp) { picker.launch(arrayOf("*/*")) }
}

@Composable
private fun Group(title: String, filter: String, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(bottom = 6.dp)) {
        SectionHeader(title)
        Spacer(Modifier.height(4.dp))
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) { content() }
    }
}

@Composable
private fun Label(t: String) = Text(t, fontSize = 13.sp, color = MaterialTheme.colorScheme.onBackground, fontWeight = FontWeight.Medium)

@Composable
private fun Toggle(label: String, value: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onChange(!value) }, verticalAlignment = Alignment.CenterVertically) {
        Text(label, fontSize = 13.sp, color = MaterialTheme.colorScheme.onBackground, modifier = Modifier.weight(1f))
        Switch(value, onChange)
    }
}

@Composable
private fun Choice(label: String, options: List<Pair<String, String>>, value: String, onChange: (String) -> Unit) {
    Column {
        Label(label)
        Spacer(Modifier.height(3.dp))
        ChoiceRow(options, value, onChange)
    }
}

@Composable
private fun SliderRow(label: String, value: Float, range: ClosedFloatingPointRange<Float>, display: String, onChange: (Float) -> Unit) {
    Column {
        Row { Label(label); Spacer(Modifier.weight(1f)); Text(display, fontSize = 12.sp, color = currentExtra.dim) }
        Slider(value.coerceIn(range), onChange, valueRange = range)
    }
}
