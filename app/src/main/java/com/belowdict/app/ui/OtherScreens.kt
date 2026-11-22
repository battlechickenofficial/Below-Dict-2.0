package com.belowdict.app.ui

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.belowdict.app.App
import com.belowdict.app.Tab
import com.belowdict.app.ai.AiEngine
import com.belowdict.app.reader.ScreenTextService
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// =================================================================================================
// 漢字 tab: handwriting + kanji details
// =================================================================================================
@Composable
fun KanjiScreen() {
    val s = LocalStrings.current
    val st = App.kanjiState
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            BoxButton(s.draw, Modifier.weight(1f).height(34.dp), selected = st.showPad) { st.showPad = !st.showPad }
        }
        Spacer(Modifier.height(4.dp))
        if (st.showPad) HandwritingPanel(Modifier.fillMaxWidth().height(220.dp), onPick = { k ->
            App.appendToQuery(k); st.openChar(k); st.current = st.current
        })
        if (st.current.size > 1) {
            LazyRow(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                items(st.current, key = { it.c }) { k -> BoxButton(k.c, Modifier.size(40.dp), selected = st.selected?.c == k.c, fontSize = 20.sp) { st.open(k) } }
            }
        }
        val k = st.selected
        if (k == null) { EmptyHint(L("手書きするか、漢字・意味・読みを検索してください", "Draw a kanji, or search a kanji, meaning or reading")); return@Column }
        LazyColumn(Modifier.fillMaxWidth().weight(1f), contentPadding = ListBottomPadding) {
            item {
                Row(verticalAlignment = Alignment.Top) {
                    Text(k.c, fontSize = 72.sp, color = MaterialTheme.colorScheme.onBackground, modifier = Modifier.clickable { App.copy(k.c); App.showToast(s.copied) }.padding(end = 12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(k.meanings.joinToString(", "), fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onBackground)
                        @OptIn(ExperimentalLayoutApi::class)
                        FlowRow(Modifier.padding(top = 4.dp)) {
                            Tag("${k.strokes} ${s.strokes}", currentExtra.selected)
                            if (k.jlpt > 0) Tag("JLPT N${k.jlpt}", currentExtra.jlptTag)
                            if (k.grade > 0) Tag(if (k.grade <= 6) "${s.grade} ${k.grade}" else if (k.grade == 8) L("常用", "Jōyō") else L("人名用", "Jinmeiyō"), currentExtra.commonTag)
                            if (k.wanikani > 0) Tag("WaniKani ${k.wanikani}", currentExtra.wkTag)
                            if (k.freq > 0) Tag(L("頻度 ", "freq #") + k.freq, currentExtra.selected)
                        }
                    }
                }
                if (k.kun.isNotEmpty()) InfoLine(s.kunyomi, k.kun.joinToString("、"))
                if (k.on.isNotEmpty()) InfoLine(s.onyomi, k.on.joinToString("、"))
                if (k.nanori.isNotEmpty()) InfoLine(s.nanori, k.nanori.joinToString("、"))
                if (k.parts.isNotEmpty()) {
                    Text(s.parts, fontSize = 12.sp, color = currentExtra.dim, modifier = Modifier.padding(top = 6.dp))
                    @OptIn(ExperimentalLayoutApi::class)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        for (p in k.parts.codePoints().toArray().map { String(Character.toChars(it)) }) BoxButton(p, fontSize = 18.sp) {
                            App.dictState.resetRadicals()
                            if (App.dict?.radicals?.any { it.key == p } == true) App.dictState.toggleRadical(p)
                            App.dictState.panel = com.belowdict.app.DictPanel.RADICALS
                            App.tab = Tab.DICT
                        }
                    }
                }
                if (k.variants.isNotEmpty()) InfoLine(L("異体字", "Variants"), k.variants.joinToString(" "))
                Spacer(Modifier.height(6.dp))
                StrokeOrder(k.c)
                Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    BoxButton(L("辞書で検索", "Search words"), fontSize = 13.sp) { App.searchFor(k.c) }
                    BoxButton(L("例文", "Sentences"), fontSize = 13.sp) { App.searchFor("${k.c} #sentences", false) }
                }
                SectionHeader(s.wordsWith)
            }
            items(App.kanjiState.words, key = { it.id }) { e ->
                Row(Modifier.fillMaxWidth().clickable { App.searchFor(e.word) }.padding(vertical = 4.dp)) {
                    Text("${e.word}【${e.reading}】", fontSize = 15.sp, color = MaterialTheme.colorScheme.onBackground, modifier = Modifier.width(150.dp))
                    Text(e.senses.firstOrNull()?.glosses?.take(3)?.joinToString("; ") ?: "", fontSize = 13.sp, color = currentExtra.dim)
                }
            }
        }
    }
}

@Composable
private fun InfoLine(label: String, value: String) {
    Row(Modifier.padding(top = 4.dp)) {
        Text("$label: ", fontSize = 13.sp, color = currentExtra.dim)
        SelectionContainer { Text(value, fontSize = 15.sp, color = MaterialTheme.colorScheme.onBackground) }
    }
}

// =================================================================================================
// 画面読み tab
// =================================================================================================
@Composable
fun ReaderScreen() {
    val s = LocalStrings.current
    val st = App.readerState
    val ctx = App.ctx
    val connected = ScreenTextService.connected.value
    Column(Modifier.fillMaxSize()) {
        if (!connected) {
            Panel(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(8.dp)) {
                    Text(s.readerNeedsA11y, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurface)
                    Spacer(Modifier.height(4.dp))
                    BoxButton(s.readerEnable, fontSize = 13.sp) {
                        ctx.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            BoxButton(s.readerCapture, Modifier.height(36.dp), enabled = connected, fontSize = 15.sp) { st.capture() }
            if (st.busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            Spacer(Modifier.weight(1f))
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(s.readerAuto, fontSize = 13.sp, color = MaterialTheme.colorScheme.onBackground)
            Switch(App.settings.readerAutoCapture, { st.setAuto(it) }, Modifier.padding(horizontal = 6.dp))
            Text(s.readerTapToCopy, fontSize = 13.sp, color = MaterialTheme.colorScheme.onBackground)
            Switch(App.settings.tapToCopy, { App.settings.tapToCopy = it }, Modifier.padding(horizontal = 6.dp))
        }
        Text(s.readerHint, fontSize = 11.sp, color = currentExtra.dim)
        if (st.status == "empty") Text(s.readerEmpty, fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
        else if (st.status.isNotEmpty() && st.status != "accessibility") Text(st.status, fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
        Spacer(Modifier.height(4.dp))
        // selectable / copyable text box
        var tfv by remember { mutableStateOf(TextFieldValue(st.text)) }
        LaunchedEffect(st.text) { tfv = TextFieldValue(st.text) }
        Panel(Modifier.fillMaxWidth().weight(1f)) {
            Box(Modifier.fillMaxSize().padding(8.dp).verticalScroll(rememberScrollState())) {
                if (st.text.isEmpty()) Text(s.readerEmpty, color = currentExtra.dim)
                BasicTextField(
                    tfv, { tfv = it.copy(text = tfv.text) }, readOnly = true,
                    textStyle = TextStyle(fontSize = 18.sp, color = MaterialTheme.colorScheme.onSurface, lineHeight = 28.sp),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.secondary), modifier = Modifier.fillMaxWidth()
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        val selected = tfv.text.substring(tfv.selection.min.coerceIn(0, tfv.text.length), tfv.selection.max.coerceIn(0, tfv.text.length))
        val target = selected.ifBlank { st.text }
        // 1) every word from the captured text — tap to look it up
        LabeledRow(L("単語", "Words")) {
            if (st.words.isEmpty()) Text(L("読み取った単語がここに並びます", "Words from the captured text appear here"), fontSize = 12.sp, color = currentExtra.dim)
            else LazyRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                // conjugated words search their dictionary form (襲われて → 襲う)
                items(st.words) { tok -> BoxButton(tok.surface, fontSize = 15.sp) { App.searchFor(if (tok.entry != null) tok.base else tok.surface) } }
            }
        }
        // 2) actions on the whole text (or the selected part of it)
        LabeledRow(L("操作", "Actions")) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                BoxButton(s.copy, fontSize = 13.sp, enabled = target.isNotBlank()) { App.copy(target); App.showToast(s.copied) }
                BoxButton(s.readerLookup, fontSize = 13.sp, enabled = selected.isNotBlank()) { App.searchFor(selected.trim()) }
                BoxButton(s.translateBtn, fontSize = 13.sp, enabled = target.isNotBlank()) {
                    App.translateState.input = target; App.tab = Tab.TRANSLATE; App.translateState.translate()
                }
                BoxButton("AI", fontSize = 13.sp, enabled = target.isNotBlank()) { App.tab = Tab.AI; AiEngine.ask(AiEngine.Mode.BREAKDOWN, target) }
            }
        }
        // 3) words you tapped on a screen (tap-to-copy)
        LabeledRow(L("手動選択", "Manually selected"), Modifier.padding(end = 52.dp)) {
            if (st.log.isEmpty()) Text(L("画面の単語をタップするとここに追加されます", "Words you tap on a screen are added here"), fontSize = 12.sp, color = currentExtra.dim)
            else LazyRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                items(st.log.toList()) { w -> BoxButton(w, fontSize = 15.sp) { App.searchFor(w) } }
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun LabeledRow(label: String, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Row(modifier.fillMaxWidth().padding(vertical = 2.dp).height(38.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, fontSize = 11.sp, color = currentExtra.dim, modifier = Modifier.width(64.dp), maxLines = 2, lineHeight = 13.sp)
        Box(Modifier.weight(1f)) { content() }
    }
}

// =================================================================================================
// 翻訳 tab
// =================================================================================================
@Composable
fun TranslateScreen() {
    val s = LocalStrings.current
    val st = App.translateState
    LaunchedEffect(Unit) { st.checkModels(); AiEngine.refreshStatus() }
    Column(Modifier.fillMaxSize()) {
        ChoiceRow(
            listOf("auto" to L("自動", "Auto"), "ja-en" to L("日本語→英語", "Japanese → English"), "en-ja" to L("英語→日本語", "English → Japanese")),
            App.settings.translateDirection
        ) { App.settings.translateDirection = it }
        Spacer(Modifier.height(4.dp))
        val useAi = App.settings.translatorEngine == "ai"
        if (!useAi && st.modelsReady == false) {
            Panel(Modifier.fillMaxWidth()) {
                Row(Modifier.padding(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(s.translateModelMissing, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
                    if (st.downloading) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    else BoxButton(s.download, fontSize = 12.sp) { st.download() }
                }
            }
            Spacer(Modifier.height(4.dp))
        }
        Panel(Modifier.fillMaxWidth().weight(1f)) {
            Box(Modifier.fillMaxSize().padding(8.dp)) {
                if (st.input.isEmpty()) Text(if (st.jaToEn()) s.translateInput else L("入力した英語テキスト", "Text to translate"), color = currentExtra.dim, fontSize = 17.sp)
                BasicTextField(
                    st.input, { st.input = it },
                    textStyle = TextStyle(fontSize = 18.sp, color = MaterialTheme.colorScheme.onSurface),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.secondary),
                    modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                )
            }
        }
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            BoxButton("⇩  " + s.translateBtn, Modifier.height(38.dp), fontSize = 16.sp) { st.translate() }
            Spacer(Modifier.width(8.dp))
            if (st.busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
        }
        Panel(Modifier.fillMaxWidth().weight(1f)) {
            Box(Modifier.fillMaxSize().padding(8.dp).verticalScroll(rememberScrollState())) {
                if (st.output.isEmpty()) Text(if (st.jaToEn()) s.translateOutput else L("出力した日本語テキスト", "Translation"), color = currentExtra.dim, fontSize = 17.sp)
                SelectionContainer { Text(st.output, fontSize = 18.sp, color = MaterialTheme.colorScheme.onSurface) }
            }
        }
        st.normalized?.let { Text(L("標準語に直して翻訳: ", "Translated as standard Japanese: ") + it, fontSize = 11.sp, color = currentExtra.dim, maxLines = 2) }
        st.error?.let { Text("⚠ $it", fontSize = 12.sp, color = MaterialTheme.colorScheme.error) }
        Row(Modifier.padding(top = 4.dp, bottom = 50.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            BoxButton(s.copy, fontSize = 12.sp, enabled = st.output.isNotEmpty()) { App.copy(st.output); App.showToast(s.copied) }
            BoxButton(s.swap, fontSize = 12.sp) { val o = st.output; st.output = st.input; st.input = o }
            BoxButton("ML Kit", fontSize = 12.sp, selected = !useAi) { App.settings.translatorEngine = "mlkit" }
            BoxButton("AI", fontSize = 12.sp, selected = useAi, enabled = AiEngine.isInstalled()) { App.settings.translatorEngine = "ai" }
        }
    }
}

// =================================================================================================
// 歴史 tab
// =================================================================================================
@Composable
fun HistoryScreen() {
    val s = LocalStrings.current
    val filter = App.query.text
    val version = App.history.version
    val items = remember(version, filter) { App.history.list(filter) }
    val fmt = remember { SimpleDateFormat("MM/dd HH:mm", Locale.getDefault()) }
    Column(Modifier.fillMaxSize()) {
        if (items.isEmpty()) { EmptyHint(s.historyEmpty); return@Column }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            BoxButton(s.historyClear, fontSize = 12.sp) { App.history.clear() }
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = rememberLazyListState(), contentPadding = ListBottomPadding) {
            itemsIndexed(items, key = { _, it -> it.query }) { i, h ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(4.dp))
                        .combinedClickableCompat(onClick = { App.searchFor(h.query) }, onLongClick = { App.copy(h.query); App.showToast(s.copied) })
                        .padding(horizontal = 6.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("${i + 1}．", fontSize = 17.sp, color = currentExtra.dim, modifier = Modifier.width(44.dp))
                    Text(h.query, fontSize = 19.sp, color = MaterialTheme.colorScheme.onBackground, modifier = Modifier.weight(1f), maxLines = 1)
                    Text(fmt.format(Date(h.time)) + if (h.count > 1) " ×${h.count}" else "", fontSize = 10.sp, color = currentExtra.dim)
                    Text("  ✕", fontSize = 16.sp, color = currentExtra.dim, modifier = Modifier.clickable { App.history.remove(h.query) }.padding(4.dp))
                }
            }
        }
    }
}

// =================================================================================================
// AI tab
// =================================================================================================
@Composable
fun AiScreen() {
    val s = LocalStrings.current
    LaunchedEffect(Unit) { AiEngine.refreshStatus() }
    val status = AiEngine.status
    val usable = status != AiEngine.Status.NOT_INSTALLED && status != AiEngine.Status.DOWNLOADING
    val c = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize()) {
        // model status: one compact line once a model is ready, the full card otherwise
        if (status == AiEngine.Status.READY || status == AiEngine.Status.INSTALLED) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    AiEngine.model().name + " · " + (if (status == AiEngine.Status.READY) L("準備完了", "ready") + " " + AiEngine.backendUsed else L("使う時に読み込み", "loads when used")),
                    fontSize = 12.sp, color = currentExtra.dim, modifier = Modifier.weight(1f), maxLines = 1
                )
                BoxButton(s.aiClearChat, fontSize = 11.sp, enabled = AiEngine.messages.isNotEmpty() && !AiEngine.generating) { AiEngine.clearChat() }
                if (status == AiEngine.Status.READY) BoxButton(s.aiUnload, fontSize = 11.sp) { AiEngine.unload() }
            }
        } else AiModelCard()
        Spacer(Modifier.height(4.dp))

        // conversation
        val listState = rememberLazyListState()
        LaunchedEffect(AiEngine.messages.size, AiEngine.messages.lastOrNull()?.text?.length) {
            if (AiEngine.messages.isNotEmpty()) listState.scrollToItem(AiEngine.messages.lastIndex, Int.MAX_VALUE / 2)
        }
        Panel(Modifier.fillMaxWidth().weight(1f)) {
            if (AiEngine.messages.isEmpty()) EmptyHint(L(
                "日本語について何でも質問できます。\n例：「〜っス」ってどういう意味？ / 「ねぇな」の文法は？\n上の検索欄の文には下のボタンで文法分解・説明・翻訳もできます。",
                "Ask anything about Japanese.\ne.g. What does 〜っス mean? / How does ねぇな work?\nThe buttons below also break down, explain or translate the search-bar text."
            ))
            LazyColumn(Modifier.fillMaxSize().padding(6.dp), state = listState) {
                items(AiEngine.messages.toList()) { m ->
                    Box(Modifier.fillMaxWidth().padding(vertical = 3.dp), contentAlignment = if (m.user) Alignment.CenterEnd else Alignment.CenterStart) {
                        Column(
                            Modifier.fillMaxWidth(if (m.user) 0.85f else 0.97f).wrapContentWidth(if (m.user) Alignment.End else Alignment.Start)
                                .clip(RoundedCornerShape(10.dp)).background(if (m.user) currentExtra.selected else c.background)
                                .combinedClickableCompat(onClick = {}, onLongClick = { App.copy(m.text); App.showToast(s.copied) })
                                .padding(horizontal = 10.dp, vertical = 7.dp)
                        ) {
                            val modeLabel = when (m.mode) {
                                AiEngine.Mode.BREAKDOWN -> s.aiBreakdown; AiEngine.Mode.EXPLAIN -> s.aiExplain
                                AiEngine.Mode.TRANSLATE -> s.aiTranslate; else -> null
                            }
                            if (m.user && modeLabel != null) Text(modeLabel, fontSize = 10.sp, color = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.7f))
                            SelectionContainer {
                                Text(
                                    if (!m.user && m.text.isEmpty()) androidx.compose.ui.text.AnnotatedString(s.aiThinking)
                                    else if (m.user) androidx.compose.ui.text.AnnotatedString(m.text) else markdown(m.text, c.secondary),
                                    fontSize = 15.sp, color = if (m.user) androidx.compose.ui.graphics.Color.White else c.onSurface
                                )
                            }
                        }
                    }
                }
            }
        }

        // quick actions on the search-bar text
        val q = App.query.text
        if (q.isNotBlank()) Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            val ok = usable && !AiEngine.generating
            Text(L("検索欄:", "Search bar:"), fontSize = 10.sp, color = currentExtra.dim)
            BoxButton(s.aiBreakdown, enabled = ok, fontSize = 12.sp) { AiEngine.ask(AiEngine.Mode.BREAKDOWN, q) }
            BoxButton(s.aiExplain, enabled = ok, fontSize = 12.sp) { AiEngine.ask(AiEngine.Mode.EXPLAIN, q) }
            BoxButton(s.aiTranslate, enabled = ok, fontSize = 12.sp) { AiEngine.ask(AiEngine.Mode.TRANSLATE, q) }
        }

        // chat input
        var draft by remember { mutableStateOf("") }
        val send = { if (draft.isNotBlank() && usable && !AiEngine.generating) { AiEngine.ask(AiEngine.Mode.ASK, draft); draft = "" } }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp, end = 50.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.weight(1f).heightIn(min = 40.dp, max = 110.dp).clip(RoundedCornerShape(6.dp)).background(c.surface)
                    .border(1.dp, currentExtra.border, RoundedCornerShape(6.dp)).padding(horizontal = 10.dp, vertical = 8.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                if (draft.isEmpty()) Text(if (usable) L("質問を入力…", "Ask a question…") else s.aiNotInstalled, color = currentExtra.dim, fontSize = 15.sp)
                BasicTextField(
                    draft, { draft = it }, enabled = usable,
                    textStyle = TextStyle(fontSize = 15.sp, color = c.onSurface),
                    cursorBrush = SolidColor(c.secondary),
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Send),
                    keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSend = { send() }),
                    modifier = Modifier.fillMaxWidth()
                )
            }
            Spacer(Modifier.width(4.dp))
            if (AiEngine.generating) BoxButton(s.aiStop, Modifier.height(40.dp), fontSize = 13.sp) { AiEngine.stop() }
            else BoxButton(L("送信", "Send"), Modifier.height(40.dp), enabled = usable && draft.isNotBlank(), fontSize = 13.sp) { send() }
        }
    }
}

@Composable
fun AiModelCard(showAll: Boolean = false) {
    val s = LocalStrings.current
    val m = AiEngine.model()
    Panel(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${s.aiModel}: ${m.name}", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
                val label = when (AiEngine.status) {
                    AiEngine.Status.NOT_INSTALLED -> L("未導入", "not installed")
                    AiEngine.Status.DOWNLOADING -> s.downloading
                    AiEngine.Status.INSTALLED -> L("待機中（未読込）", "idle (not loaded)")
                    AiEngine.Status.LOADING -> s.aiLoading
                    AiEngine.Status.READY -> L("準備完了", "ready") + " · " + AiEngine.backendUsed
                    AiEngine.Status.ERROR -> L("エラー", "error")
                }
                Text(label, fontSize = 11.sp, color = currentExtra.dim)
            }
            when (AiEngine.status) {
                AiEngine.Status.NOT_INSTALLED, AiEngine.Status.ERROR -> {
                    AiEngine.error?.let { Text(it, fontSize = 11.sp, color = MaterialTheme.colorScheme.error) }
                    Text(s.aiNotInstalled, fontSize = 12.sp, color = currentExtra.dim)
                    if (m.url.isNotEmpty() && !AiEngine.isInstalled()) BoxButton("${s.download} (${m.sizeMb} MB)", fontSize = 12.sp) { AiEngine.download() }
                    if (AiEngine.isInstalled()) BoxButton(s.aiLoad, fontSize = 12.sp) { App.scope.launchSafe { AiEngine.ensureLoaded() } }
                }
                AiEngine.Status.DOWNLOADING -> {
                    LinearProgressIndicator(progress = { AiEngine.downloadProgress }, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp))
                    Row { Text("${(AiEngine.downloadProgress * 100).toInt()}%", fontSize = 11.sp, color = currentExtra.dim, modifier = Modifier.weight(1f)); BoxButton(L("中止", "Cancel"), fontSize = 11.sp) { AiEngine.cancelDownload() } }
                }
                AiEngine.Status.INSTALLED -> BoxButton(s.aiLoad, fontSize = 12.sp) { App.scope.launchSafe { AiEngine.ensureLoaded() } }
                AiEngine.Status.LOADING -> LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 4.dp))
                AiEngine.Status.READY -> BoxButton(s.aiUnload, fontSize = 12.sp) { AiEngine.unload() }
            }
            if (showAll) {
                Spacer(Modifier.height(6.dp))
                for (mm in AiEngine.MODELS) {
                    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f).clickable { App.settings.aiModel = mm.id; AiEngine.refreshStatus() }) {
                            Text((if (mm.id == m.id) "● " else "○ ") + mm.name, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurface)
                            Text(mm.desc, fontSize = 10.sp, color = currentExtra.dim)
                        }
                        if (AiEngine.isInstalled(mm)) BoxButton(s.delete, fontSize = 11.sp) { AiEngine.deleteModel(mm) }
                        else if (mm.url.isNotEmpty() && AiEngine.status != AiEngine.Status.DOWNLOADING) BoxButton("${mm.sizeMb} MB ⇩", fontSize = 11.sp) {
                            App.settings.aiModel = mm.id; AiEngine.download(mm)
                        }
                    }
                }
            }
        }
    }
}

fun kotlinx.coroutines.CoroutineScope.launchSafe(block: suspend () -> Unit) = launch { runCatching { block() } }
