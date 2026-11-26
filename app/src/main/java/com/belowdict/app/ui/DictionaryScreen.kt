package com.belowdict.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.belowdict.app.App
import com.belowdict.app.DictPanel
import com.belowdict.app.Tab
import com.belowdict.app.ai.AiEngine
import com.belowdict.app.data.Entry
import com.belowdict.app.data.Kana
import com.belowdict.app.data.KanjiInfo
import com.belowdict.app.data.KotobaDecks
import com.belowdict.app.data.NameEntry
import com.belowdict.app.data.Sentence
import com.belowdict.app.data.WordHit
import com.belowdict.app.hw.MlKitInk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun DictionaryScreen() {
    val s = LocalStrings.current
    val st = App.dictState
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().height(36.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            BoxButton(s.radicals, Modifier.weight(1f).fillMaxHeight(), selected = st.panel == DictPanel.RADICALS, fontSize = 16.sp) {
                st.panel = if (st.panel == DictPanel.RADICALS) DictPanel.NONE else DictPanel.RADICALS
            }
            BoxButton(s.draw, Modifier.weight(1f).fillMaxHeight(), selected = st.panel == DictPanel.DRAW, fontSize = 16.sp) {
                st.panel = if (st.panel == DictPanel.DRAW) DictPanel.NONE else DictPanel.DRAW
            }
        }
        Spacer(Modifier.height(4.dp))
        when (st.panel) {
            // like the mock-up, the radical picker replaces the result list while it is open
            DictPanel.RADICALS -> RadicalPanel(Modifier.fillMaxWidth().weight(1f))
            DictPanel.DRAW -> {
                HandwritingPanel(Modifier.fillMaxWidth().height(330.dp), onPick = { st.pickKanji(it) })
                Box(Modifier.fillMaxWidth().weight(1f)) { Results() }
            }
            DictPanel.NONE -> Box(Modifier.fillMaxWidth().weight(1f)) { Results() }
        }
    }
}

// -------------------------------------------------------------------------------------------------
// Results
// -------------------------------------------------------------------------------------------------
@Composable
private fun Results() {
    val s = LocalStrings.current
    val st = App.dictState
    val r = st.result
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    LaunchedEffect(r?.query) { if (r != null && r.words.size <= App.settings.resultsPerPage) listState.scrollToItem(0) }
    if (r == null) {
        if (st.loading) Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
        else DictionaryWelcome()
        return
    }
    val nothing = r.words.isEmpty() && r.kanji.isEmpty() && r.sentences.isEmpty() && r.names.isEmpty()
    LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = ListBottomPadding) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(s.results + "：", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground)
                if (st.loading) CircularProgressIndicator(Modifier.padding(start = 8.dp).size(16.dp), strokeWidth = 2.dp)
            }
            // jump chips
            Row(Modifier.padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                val wordsIdx = 1
                val kanjiIdx = wordsIdx + r.words.size + 3
                val sentIdx = kanjiIdx + (if (r.kanji.isNotEmpty()) r.kanji.size + 1 else 0)
                val namesIdx = sentIdx + (if (r.sentences.isNotEmpty()) r.sentences.size + 1 else 0)
                if (r.totalWords > 0) BoxButton("${s.words} ${r.totalWords}", fontSize = 12.sp) { scope.launch { listState.animateScrollToItem(wordsIdx) } }
                if (r.kanji.isNotEmpty()) BoxButton("${s.kanji} ${r.kanji.size}", fontSize = 12.sp) { scope.launch { listState.animateScrollToItem(kanjiIdx) } }
                if (r.sentences.isNotEmpty()) BoxButton("${s.sentences} ${r.sentences.size}", fontSize = 12.sp) { scope.launch { listState.animateScrollToItem(sentIdx) } }
                if (r.names.isNotEmpty()) BoxButton("${s.names} ${r.names.size}", fontSize = 12.sp) { scope.launch { listState.animateScrollToItem(namesIdx) } }
            }
            r.interpretedAs?.let { Text("${s.searchedFor}: $it", fontSize = 12.sp, color = currentExtra.dim) }
            r.note?.let { Text(it, fontSize = 12.sp, color = MaterialTheme.colorScheme.secondary) }
            if (nothing && !st.loading) EmptyHint(s.noResults)
        }
        item { if (r.words.isNotEmpty()) SectionHeader(s.words, "— ${r.totalWords} ${s.found}") }
        items(r.words, key = { "w" + it.entry.id }) { hit -> WordCard(hit) }
        item {
            if (r.hasMore) Box(Modifier.fillMaxWidth().padding(8.dp), contentAlignment = Alignment.Center) {
                if (st.loadingMore) CircularProgressIndicator(Modifier.size(24.dp)) else BoxButton(s.loadMore) { st.loadMore() }
            }
            LaunchedEffect(r.words.size) { /* auto load when the end becomes visible */ if (r.hasMore && r.words.size < 400) st.loadMore() }
        }
        item { Spacer(Modifier.height(1.dp)) }
        if (r.kanji.isNotEmpty()) {
            item { SectionHeader(s.kanji, "— ${r.kanji.size} ${s.found}") }
            items(r.kanji, key = { "k" + it.c }) { k -> KanjiRow(k) }
        }
        if (r.sentences.isNotEmpty()) {
            item { SectionHeader(s.sentences) }
            items(r.sentences, key = { "s" + it.id }) { sen -> SentenceRow(sen) }
        }
        if (r.names.isNotEmpty()) {
            item { SectionHeader(s.names) }
            items(r.names, key = { "n" + it.id }) { n -> NameRow(n) }
        }
    }
}

@Composable
private fun DictionaryWelcome() {
    val d = App.dict
    Column(Modifier.fillMaxSize().padding(12.dp)) {
        Text(L("辞書", "Dictionary"), fontSize = 18.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground)
        Spacer(Modifier.height(6.dp))
        Text(
            L(
                "日本語・ローマ字・英語で検索できます。\n例: 食べなかった / taberu / eat / \"to eat\" / 食* / #jlpt-n5 #verb / #kanji water / #sentences 猫",
                "Search in Japanese, romaji or English.\nExamples: 食べなかった / taberu / eat / \"to eat\" / 食* / #jlpt-n5 #verb / #kanji water / #sentences 猫"
            ), fontSize = 13.sp, color = currentExtra.dim
        )
        if (d != null) {
            Spacer(Modifier.height(10.dp))
            Text(
                "JMdict ${d.meta["entries"]} · Tatoeba ${d.meta["sentences"]} · KANJIDIC2 ${d.meta["kanji"]}", fontSize = 11.sp, color = currentExtra.dim
            )
        }
    }
}

@Composable
fun WordCard(hit: WordHit) {
    val s = LocalStrings.current
    val e = hit.entry
    val st = App.dictState
    val expanded = e.id in st.expanded
    val settings = App.settings
    val dict = App.dict!!
    Column(
        Modifier.fillMaxWidth().padding(vertical = 3.dp).clip(RoundedCornerShape(4.dp)).background(MaterialTheme.colorScheme.surface)
            .combinedClickableCompat(onClick = { st.toggle(e.id) }, onLongClick = { App.copy(e.word); App.showToast("${s.copied}: ${e.word}") })
            .padding(8.dp)
    ) {
        Row(verticalAlignment = Alignment.Bottom) {
            Column(Modifier.weight(1f)) {
                FuriganaText(if (e.hasKanji) e.furiganaFor(e.word, e.reading) else listOf(com.belowdict.app.data.FuriSeg(e.word, "")), 24.sp, settings.showFurigana)
                if (settings.showRomaji) Text(romajiOf(e.reading), fontSize = 11.sp, color = currentExtra.dim)
            }
            DeckButton(e)
        }
        if (settings.showTags) {
            @OptIn(ExperimentalLayoutApi::class)
            FlowRow(Modifier.padding(top = 2.dp)) {
                if (e.common) Tag(L("常用語", "common word"), currentExtra.commonTag)
                if (e.jlpt > 0) Tag("JLPT N${e.jlpt}", currentExtra.jlptTag)
                if (hit.reasons.isNotEmpty()) Tag(hit.reasons.joinToString(" › "), MaterialTheme.colorScheme.secondary.copy(alpha = 0.75f))
            }
        }
        var lastPos: List<String>? = null
        val senses = if (expanded) e.senses else e.senses.take(5)
        senses.forEachIndexed { i, sense ->
            if (sense.pos.isNotEmpty() && sense.pos != lastPos) {
                Text(sense.pos.joinToString(", ") { dict.describeTag(it) }, fontSize = 11.sp, color = currentExtra.dim, modifier = Modifier.padding(top = 4.dp))
            }
            lastPos = sense.pos
            Row(Modifier.padding(top = 1.dp)) {
                Text("${i + 1}. ", fontSize = 15.sp, color = currentExtra.dim)
                Column {
                    Text(sense.glosses.joinToString("; "), fontSize = 15.sp, color = MaterialTheme.colorScheme.onSurface)
                    val extra = (sense.misc + sense.field + sense.dial).map { dict.describeTag(it) } + sense.info +
                        sense.lsource.map { (if (it.wasei) "Wasei, " else "From ") + it.lang + (if (it.text.isNotEmpty()) " \"${it.text}\"" else "") } +
                        (if (sense.stagk.isNotEmpty() || sense.stagr.isNotEmpty()) listOf(L("適用: ", "Only applies to ") + (sense.stagk + sense.stagr).joinToString(", ")) else emptyList())
                    if (extra.isNotEmpty()) Text(extra.joinToString(" · "), fontSize = 11.sp, color = currentExtra.dim)
                    if (expanded && sense.xref.isNotEmpty()) Text(L("参照: ", "See also: ") + sense.xref.joinToString(", ") { it.replace("・", " ") },
                        fontSize = 11.sp, color = MaterialTheme.colorScheme.secondary, modifier = Modifier.clickable { App.searchFor(sense.xref.first().substringBefore('・')) })
                    if (expanded && sense.ant.isNotEmpty()) Text(L("反対語: ", "Antonym: ") + sense.ant.joinToString(", "), fontSize = 11.sp, color = currentExtra.dim)
                }
            }
        }
        if (!expanded && e.senses.size > 5) Text("+${e.senses.size - 5}…", fontSize = 11.sp, color = currentExtra.dim)
        if (expanded) EntryDetails(e)
    }
}

/**
 * "＋" / "−" button for the selected Kotoba deck (shown once signed in and a deck is picked).
 * Adds the word, or deletes it if it is already in the deck; the word also goes into History.
 */
@Composable
private fun DeckButton(e: Entry) {
    val deck = if (App.settings.kotobaCookie.isNotBlank() && App.settings.tapDeckButton) KotobaDecks.activeDeck() else null
    deck ?: return
    val card = remember(e.id) { KotobaDecks.cardFor(e) }
    val scope = rememberCoroutineScope()
    var inDeck by remember(e.id, deck.id) { mutableStateOf<Boolean?>(null) }
    var busy by remember(e.id, deck.id) { mutableStateOf(false) }
    var failed by remember(e.id, deck.id) { mutableStateOf(false) }
    LaunchedEffect(e.id, deck.id, KotobaDecks.cacheVersion) {
        runCatching { KotobaDecks.contains(deck, card.question) }.onSuccess { inDeck = it; failed = false }.onFailure { failed = true }
    }
    val name = deck.name.ifBlank { deck.shortName }
    val label = when {
        busy || (inDeck == null && !failed) -> "…"
        failed -> "⚠"
        inDeck == true -> "−"
        else -> "＋"
    }
    val red = Color(0xFFE57373)
    Box(
        Modifier.padding(start = 6.dp).size(40.dp).clip(RoundedCornerShape(6.dp))
            .background(if (inDeck == true) red.copy(alpha = 0.18f) else MaterialTheme.colorScheme.secondary.copy(alpha = 0.15f))
            .border(1.dp, if (inDeck == true) red else MaterialTheme.colorScheme.secondary, RoundedCornerShape(6.dp))
            .clickable(enabled = !busy) {
                val state = inDeck
                if (state == null) { // check failed: retry
                    failed = false
                    scope.launch { runCatching { KotobaDecks.contains(deck, card.question, fresh = true) }.onSuccess { inDeck = it }.onFailure { failed = true; App.showToast(it.message ?: "KotobaWeb error") } }
                    return@clickable
                }
                busy = true
                scope.launch {
                    runCatching { KotobaDecks.toggle(deck, card, state) }
                        .onSuccess { inDeck = it; App.showToast((if (it) "✓ Added to " else "✓ Removed from ") + name) }
                        .onFailure { App.showToast("⚠ " + (it.message ?: "KotobaWeb error")) }
                    busy = false
                }
            },
        contentAlignment = Alignment.Center
    ) {
        if (busy) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
        else Text(label, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = if (inDeck == true) red else MaterialTheme.colorScheme.secondary)
    }
}

@Composable
private fun EntryDetails(e: Entry) {
    val s = LocalStrings.current
    val dict = App.dict!!
    val other = remember(e.id) { e.otherForms() }
    if (other.isNotEmpty()) {
        Text(s.otherForms, fontSize = 11.sp, color = currentExtra.dim, modifier = Modifier.padding(top = 6.dp))
        Text(other.joinToString("、") { (k, r) -> if (r.isEmpty()) k else "$k【$r】" }, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurface)
    }
    val notes = (e.kanji.flatMap { k -> k.info.map { "${k.text}: ${dict.describeTag(it)}" } } + e.readings.flatMap { r -> r.info.map { "${r.text}: ${dict.describeTag(it)}" } })
    if (notes.isNotEmpty()) {
        Text(s.notes, fontSize = 11.sp, color = currentExtra.dim, modifier = Modifier.padding(top = 6.dp))
        Text(notes.joinToString("\n"), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface)
    }
    // kanji in this word
    val kanjiChars = remember(e.id) { e.word.codePoints().toArray().filter { Kana.isKanji(it) }.map { String(Character.toChars(it)) }.distinct() }
    if (kanjiChars.isNotEmpty()) {
        Text(s.kanjiInWord, fontSize = 11.sp, color = currentExtra.dim, modifier = Modifier.padding(top = 6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            for (k in kanjiChars) BoxButton(k, fontSize = 20.sp) { App.kanjiState.openChar(k) }
        }
    }
    // actions
    Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        BoxButton(s.copy, fontSize = 12.sp) { App.copy(e.word); App.showToast("${s.copied}: ${e.word}") }
        BoxButton("AI", fontSize = 12.sp) { AiEngine.prefill(e.word) }
        BoxButton(s.sentences, fontSize = 12.sp) { App.searchFor("${e.word} #sentences", addHistory = false) }
    }
    // example sentences (Tatoeba / Tanaka corpus, linked to this entry)
    var sentences by remember(e.id) { mutableStateOf<List<Sentence>>(emptyList()) }
    var total by remember(e.id) { mutableStateOf(0) }
    LaunchedEffect(e.id) {
        val per = App.settings.sentencesPerWord
        val (list, n) = withContext(Dispatchers.IO) { dict.sentencesForEntry(e.id, 0, per) to dict.sentenceCountForEntry(e.id) }
        sentences = list; total = n
    }
    if (sentences.isNotEmpty()) {
        Text("${s.examples} (${total})", fontSize = 11.sp, color = currentExtra.dim, modifier = Modifier.padding(top = 6.dp))
        for (sen in sentences) SentenceRow(sen)
        if (sentences.size < total) {
            val scope = rememberCoroutineScope()
            BoxButton(s.moreExamples, fontSize = 12.sp) {
                scope.launch { sentences = sentences + withContext(Dispatchers.IO) { dict.sentencesForEntry(e.id, sentences.size, 10) } }
            }
        }
    }
}

@Composable
fun SentenceRow(sen: Sentence) {
    val s = LocalStrings.current
    Column(
        Modifier.fillMaxWidth().padding(vertical = 3.dp)
            .combinedClickableCompat(onClick = {}, onLongClick = { App.copy(sen.jp); App.showToast(s.copied) })
            .padding(4.dp)
    ) {
        HighlightedText(sen.jp, sen.form, 16.sp)
        Text(sen.en, fontSize = 13.sp, color = currentExtra.dim)
    }
}

@Composable
private fun KanjiRow(k: KanjiInfo) {
    val s = LocalStrings.current
    Row(
        Modifier.fillMaxWidth().padding(vertical = 3.dp).clip(RoundedCornerShape(4.dp)).background(MaterialTheme.colorScheme.surface)
            .clickable { App.kanjiState.openChar(k.c) }.padding(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(k.c, fontSize = 40.sp, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.padding(end = 10.dp))
        Column(Modifier.weight(1f)) {
            Text(k.meanings.take(5).joinToString(", "), fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurface)
            if (k.kun.isNotEmpty()) Text("${s.kunyomi}: " + k.kun.take(6).joinToString("、"), fontSize = 12.sp, color = currentExtra.dim)
            if (k.on.isNotEmpty()) Text("${s.onyomi}: " + k.on.take(6).joinToString("、"), fontSize = 12.sp, color = currentExtra.dim)
            Text("${k.strokes} ${s.strokes}" + (if (k.jlpt > 0) " · JLPT N${k.jlpt}" else "") + (if (k.grade > 0) " · ${s.grade} ${k.grade}" else ""), fontSize = 11.sp, color = currentExtra.dim)
        }
    }
}

@Composable
private fun NameRow(n: NameEntry) {
    val dict = App.dict!!
    Column(Modifier.fillMaxWidth().padding(vertical = 3.dp).clip(RoundedCornerShape(4.dp)).background(MaterialTheme.colorScheme.surface).padding(8.dp)) {
        Text((n.kanji.firstOrNull()?.let { "$it【${n.readings.joinToString("、")}】" } ?: n.readings.joinToString("、")), fontSize = 17.sp, color = MaterialTheme.colorScheme.onSurface)
        Text(n.trans.joinToString("; "), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurface)
        if (n.types.isNotEmpty()) Text(n.types.joinToString(", ") { dict.describeTag(it) }, fontSize = 11.sp, color = currentExtra.dim)
    }
}

// -------------------------------------------------------------------------------------------------
// Search by radicals (like jisho.org's "Radicals" picker)
// -------------------------------------------------------------------------------------------------
@Composable
private fun RadicalPanel(modifier: Modifier) {
    val st = App.dictState
    val dict = App.dict ?: return
    val radicals = dict.radicals
    val possible = st.possibleRadicals
    Column(modifier) {
        // found kanji (grouped by stroke count)
        Panel(Modifier.fillMaxWidth().weight(0.8f)) {
            if (st.selectedRadicals.isEmpty()) {
                Box(Modifier.fillMaxSize(), Alignment.Center) { Text(L("部首を選んでください", "Pick radicals below"), color = currentExtra.dim, fontSize = 13.sp) }
            } else {
                LazyVerticalGrid(GridCells.Adaptive(38.dp), Modifier.fillMaxSize().padding(3.dp), contentPadding = PaddingValues(2.dp)) {
                    for ((strokes, ks) in st.radicalResult) {
                        item(key = "h$strokes") { GridCell(strokes.toString(), header = true) }
                        items(ks, key = { "k$it" }) { k -> GridCell(k, onClick = { st.pickKanji(k) }) }
                    }
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        Panel(Modifier.fillMaxWidth().weight(1f)) {
            Column {
                Row(Modifier.fillMaxWidth().padding(3.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(st.radicalResult.sumOf { it.second.size }.takeIf { st.selectedRadicals.isNotEmpty() }?.let { "$it ${LocalStrings.current.found}" } ?: "",
                        fontSize = 11.sp, color = currentExtra.dim, modifier = Modifier.weight(1f))
                    BoxButton(LocalStrings.current.reset, fontSize = 12.sp) { st.resetRadicals() }
                }
                LazyVerticalGrid(GridCells.Adaptive(38.dp), Modifier.fillMaxSize().padding(horizontal = 3.dp), contentPadding = PaddingValues(bottom = 50.dp)) {
                    val groups = radicals.groupBy { it.strokes }
                    for ((strokes, rs) in groups) {
                        item(key = "rh$strokes") { GridCell(strokes.toString(), header = true) }
                        items(rs, key = { "r" + it.key }) { r ->
                            val sel = r.key in st.selectedRadicals
                            val enabled = possible == null || r.key in possible
                            GridCell(r.display, selected = sel, enabled = enabled, onClick = { st.toggleRadical(r.key) })
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GridCell(text: String, header: Boolean = false, selected: Boolean = false, enabled: Boolean = true, onClick: (() -> Unit)? = null) {
    val c = MaterialTheme.colorScheme
    Box(
        Modifier.padding(2.dp).size(36.dp).clip(RoundedCornerShape(3.dp))
            .background(if (header) currentExtra.selected else c.background)
            .border(1.dp, if (selected) c.secondary else currentExtra.border, RoundedCornerShape(3.dp))
            .then(if (onClick != null && enabled) Modifier.clickable { onClick() } else Modifier),
        contentAlignment = Alignment.Center
    ) {
        if (selected) Box(Modifier.size(30.dp).clip(CircleShape).background(Color(0xFFFFE08A)))
        Text(
            text, fontSize = if (header) 14.sp else 20.sp, textAlign = TextAlign.Center,
            color = when { header -> Color.White; selected -> Color(0xFF222222); !enabled -> currentExtra.dim.copy(alpha = 0.45f); else -> c.onSurface }
        )
    }
}

// -------------------------------------------------------------------------------------------------
// Handwriting (stroke order is ignored)
// -------------------------------------------------------------------------------------------------
@Composable
fun HandwritingPanel(modifier: Modifier, onPick: (String) -> Unit) {
    val s = LocalStrings.current
    val pad = remember { PadState() }
    val version = pad.version.value
    LaunchedEffect(version) {
        if (pad.strokes.isEmpty()) { pad.candidates.clear(); return@LaunchedEffect }
        val strokes = pad.strokes.map { st -> st.map { it.x / pad.width to it.y / pad.height } }
        val engine = App.settings.hwEngine
        val builtin = if (engine != "mlkit") withContext(Dispatchers.Default) { App.hw?.recognize(strokes, 40)?.map { it.char } ?: emptyList() } else emptyList()
        val ml = if (engine != "builtin") runCatching {
            MlKitInk.recognize(pad.strokes.mapIndexed { i, st -> st.mapIndexed { j, o -> MlKitInk.P(o.x, o.y, pad.times[i].getOrElse(j) { 0L }) } }, pad.width, pad.height)
        }.getOrDefault(emptyList()) else emptyList()
        val merged = (ml.take(10) + builtin).distinct().take(40)
        pad.candidates.clear(); pad.candidates.addAll(merged)
    }
    Column(modifier) {
        Row(Modifier.fillMaxWidth().weight(1f)) {
            DrawPad(pad, Modifier.weight(1f).fillMaxHeight(), s.drawHere)
            Column(Modifier.padding(start = 4.dp).width(44.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                BoxButton("↶", Modifier.fillMaxWidth().height(40.dp), fontSize = 20.sp) { pad.undo() }
                BoxButton("✕", Modifier.fillMaxWidth().height(40.dp), fontSize = 18.sp) { pad.clear() }
            }
        }
        Spacer(Modifier.height(4.dp))
        // candidates wrap into rows and scroll vertically (about two rows visible)
        LazyVerticalGrid(
            GridCells.Adaptive(46.dp), Modifier.fillMaxWidth().height(100.dp),
            contentPadding = PaddingValues(bottom = 50.dp), // so the last row can scroll clear of the overlay button
            horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            items(pad.candidates.toList()) { k ->
                BoxButton(k, Modifier.height(46.dp), fontSize = 22.sp) {
                    onPick(k)
                    if (App.settings.hwAutoClear) pad.clear()
                }
            }
        }
    }
}
