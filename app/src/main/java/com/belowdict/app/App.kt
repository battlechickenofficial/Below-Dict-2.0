package com.belowdict.app

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.hardware.display.DisplayManager
import android.view.Display
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import com.belowdict.app.ai.AiEngine
import com.belowdict.app.data.AppSettings
import com.belowdict.app.data.Dictionary
import com.belowdict.app.data.Entry
import com.belowdict.app.data.HistoryStore
import com.belowdict.app.data.KanjiInfo
import com.belowdict.app.data.SearchResult
import com.belowdict.app.hw.HandwritingRecognizer
import com.belowdict.app.translate.LocalTranslator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class Tab { DICT, KANJI, READER, TRANSLATE, HISTORY, AI, SETTINGS }
enum class OverlayState { OFF, COLLAPSED, EXPANDED }

/**
 * Process-wide app state, shared between the full-screen activity and the overlay panel so that
 * switching between them keeps the current tab, search text and results.
 */
@SuppressLint("StaticFieldLeak")
object App {
    lateinit var ctx: Context
    lateinit var settings: AppSettings
    lateinit var history: HistoryStore
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    var dict by mutableStateOf<Dictionary?>(null)
    var hw by mutableStateOf<HandwritingRecognizer?>(null)
    var installProgress by mutableStateOf<Float?>(null)
    var startupError by mutableStateOf<String?>(null)

    var tab by mutableStateOf(Tab.DICT)
    var settingsSection by mutableStateOf("appearance")
    var query by mutableStateOf(TextFieldValue(""))
    var overlay by mutableStateOf(OverlayState.OFF)
    var activityVisible by mutableStateOf(false)
    /** Display the app UI lives on (the Thor's bottom screen). */
    var homeDisplayId by mutableStateOf(Display.DEFAULT_DISPLAY)
    var toast by mutableStateOf<String?>(null)

    val dictState = DictState()
    val kanjiState = KanjiState()
    val readerState = ReaderState()
    val translateState = TranslateState()

    fun init(context: Context) {
        ctx = context.applicationContext
        settings = AppSettings(ctx)
        history = HistoryStore(ctx)
    }

    fun setQueryText(text: String) { query = TextFieldValue(text, TextRange(text.length)) }

    fun appendToQuery(s: String) {
        val v = query
        val start = v.selection.min.coerceIn(0, v.text.length)
        val end = v.selection.max.coerceIn(0, v.text.length)
        val t = v.text.substring(0, start) + s + v.text.substring(end)
        query = TextFieldValue(t, TextRange(start + s.length))
    }

    fun showToast(s: String) {
        toast = s
        scope.launch { delay(1800); if (toast == s) toast = null }
    }

    fun copy(text: String, label: String = "Below Dict") {
        val cm = ctx.getSystemService(ClipboardManager::class.java)
        cm.setPrimaryClip(ClipData.newPlainText(label, text))
    }

    /** The "top screen": the configured display, or any display that isn't the one we're on. */
    fun topDisplayId(): Int {
        val dm = ctx.getSystemService(DisplayManager::class.java)
        val ids = dm.displays.map { it.displayId }
        val pref = settings.topDisplayId
        if (pref >= 0 && pref in ids) return pref
        val others = ids.filter { it != homeDisplayId }
        return when {
            others.isEmpty() -> homeDisplayId
            Display.DEFAULT_DISPLAY in others -> Display.DEFAULT_DISPLAY
            else -> others.first()
        }
    }

    /** Called by the search button / enter key, routed by the current tab. */
    fun submit() {
        val text = query.text.trim()
        when (tab) {
            Tab.DICT, Tab.HISTORY, Tab.SETTINGS, Tab.READER -> {
                if (text.isNotEmpty()) {
                    tab = Tab.DICT
                    // close the radical / handwriting panel so the results are visible
                    dictState.panel = DictPanel.NONE
                    dictState.search(text, addHistory = true)
                }
            }
            Tab.KANJI -> kanjiState.lookup(text)
            Tab.TRANSLATE -> { translateState.input = text; translateState.translate() }
            Tab.AI -> AiEngine.ask(AiEngine.Mode.BREAKDOWN, text)
        }
    }

    fun onQueryChanged(v: TextFieldValue) {
        val changed = v.text != query.text
        query = v
        if (!changed) return
        when (tab) {
            Tab.DICT -> if (settings.searchAsYouType) dictState.searchDebounced(v.text)
            Tab.KANJI -> kanjiState.lookupDebounced(v.text)
            else -> {}
        }
    }

    fun clearQuery() {
        query = TextFieldValue("")
        if (tab == Tab.DICT) dictState.clear()
    }

    fun searchFor(text: String, addHistory: Boolean = true) {
        setQueryText(text)
        tab = Tab.DICT
        dictState.search(text, addHistory)
    }
}

enum class DictPanel { NONE, RADICALS, DRAW }

class DictState {
    var result by mutableStateOf<SearchResult?>(null)
    var loading by mutableStateOf(false)
    var panel by mutableStateOf(DictPanel.NONE)
    var selectedRadicals by mutableStateOf(setOf<String>())
    var expanded by mutableStateOf(setOf<Long>())
    var loadingMore by mutableStateOf(false)
    private var job: Job? = null
    private var historyJob: Job? = null

    fun clear() { job?.cancel(); result = null; loading = false }

    fun searchDebounced(text: String) {
        job?.cancel()
        if (text.isBlank()) { result = null; return }
        job = App.scope.launch {
            delay(250)
            run(text)
            historyJob?.cancel()
            historyJob = App.scope.launch {
                delay(2500)
                if (App.settings.historyEnabled && App.query.text.trim() == text.trim() && (result?.totalWords ?: 0) > 0) App.history.add(text, App.settings.historyMax)
            }
        }
    }

    fun search(text: String, addHistory: Boolean) {
        job?.cancel()
        if (addHistory && App.settings.historyEnabled && text.isNotBlank()) App.history.add(text, App.settings.historyMax)
        job = App.scope.launch { run(text) }
    }

    private suspend fun run(text: String) {
        val d = App.dict ?: return
        loading = true
        expanded = emptySet()
        val s = App.settings
        val r = withContext(Dispatchers.IO) {
            runCatching { d.search(text, 0, s.resultsPerPage, s.includeNames, s.sentencesInSearch) }.getOrElse { SearchResult(text, note = it.message) }
        }
        if (App.query.text.trim() == text.trim() || !s.searchAsYouType) result = r else result = r
        loading = false
    }

    fun loadMore() {
        val cur = result ?: return
        val d = App.dict ?: return
        if (loadingMore || !cur.hasMore) return
        loadingMore = true
        App.scope.launch {
            val more = withContext(Dispatchers.IO) { d.search(cur.query, cur.words.size, App.settings.resultsPerPage) }
            result = cur.copy(words = cur.words + more.words, hasMore = more.hasMore)
            loadingMore = false
        }
    }

    fun toggle(id: Long) { expanded = if (id in expanded) expanded - id else expanded + id }

    // ---- radicals
    var radicalResult by mutableStateOf<List<Pair<Int, List<String>>>>(emptyList())
    var possibleRadicals by mutableStateOf<Set<String>?>(null)

    fun toggleRadical(r: String) {
        selectedRadicals = if (r in selectedRadicals) selectedRadicals - r else selectedRadicals + r
        val d = App.dict ?: return
        val sel = selectedRadicals
        App.scope.launch {
            val (res, possible) = withContext(Dispatchers.Default) { d.kanjiByRadicals(sel) }
            if (sel == selectedRadicals) { radicalResult = res; possibleRadicals = if (sel.isEmpty()) null else possible }
        }
    }

    fun resetRadicals() { selectedRadicals = emptySet(); radicalResult = emptyList(); possibleRadicals = null }

    /** A kanji picked from the radical or handwriting panel goes into the search bar. */
    fun pickKanji(k: String) {
        if (App.settings.appendKanjiToSearch) App.appendToQuery(k) else App.setQueryText(k)
        if (App.tab == Tab.DICT) {
            if (App.settings.searchAsYouType) searchDebounced(App.query.text)
        }
    }
}

class KanjiState {
    var current by mutableStateOf<List<KanjiInfo>>(emptyList())
    var selected by mutableStateOf<KanjiInfo?>(null)
    var words by mutableStateOf<List<Entry>>(emptyList())
    var showPad by mutableStateOf(true)
    private var job: Job? = null

    fun lookupDebounced(text: String) {
        job?.cancel()
        job = App.scope.launch { delay(300); lookupNow(text) }
    }

    fun lookup(text: String) { job?.cancel(); job = App.scope.launch { lookupNow(text) } }

    private suspend fun lookupNow(text: String) {
        val d = App.dict ?: return
        val t = text.trim()
        if (t.isEmpty()) { current = emptyList(); return }
        val list = withContext(Dispatchers.IO) { d.kanjiSearch(t) }
        current = list
        if (list.isNotEmpty()) showPad = false
        if (list.size == 1) open(list[0]) else if (list.isNotEmpty() && (selected == null || selected !in list)) open(list[0])
    }

    fun open(k: KanjiInfo) {
        selected = k
        val d = App.dict ?: return
        App.scope.launch { words = withContext(Dispatchers.IO) { d.wordsWithKanji(k.c, 40) } }
    }

    fun openChar(c: String) {
        val d = App.dict ?: return
        App.tab = Tab.KANJI
        App.scope.launch {
            val k = withContext(Dispatchers.IO) { d.kanji(c) } ?: return@launch
            current = listOf(k); showPad = false; open(k)
        }
    }
}

class ReaderState {
    var text by mutableStateOf("")
    var status by mutableStateOf("")
    var busy by mutableStateOf(false)
    var lastCopied by mutableStateOf<String?>(null)
    /** Captured text split into dictionary words (shown as tappable chips). */
    var words by mutableStateOf<List<com.belowdict.app.data.Dictionary.Token>>(emptyList())
    val log = mutableStateListOf<String>()
    private var autoJob: Job? = null

    fun capture() {
        val svc = com.belowdict.app.reader.ScreenTextService.instance
        if (svc == null) { status = "accessibility"; return }
        if (busy) return
        busy = true
        App.scope.launch {
            val r = runCatching { svc.readDisplay(App.topDisplayId(), App.settings.readerSource) }
            r.onSuccess { text = it; status = if (it.isBlank()) "empty" else "" }.onFailure { status = it.message ?: "error" }
            val d = App.dict
            val captured = text
            words = if (d == null || captured.isBlank()) emptyList()
            else withContext(Dispatchers.IO) { runCatching { d.tokenize(captured) }.getOrDefault(emptyList()) }
            busy = false
        }
    }

    fun setAuto(on: Boolean) {
        App.settings.readerAutoCapture = on
        autoJob?.cancel()
        if (on) autoJob = App.scope.launch {
            while (true) {
                if (App.tab == Tab.READER) capture()
                delay(App.settings.readerInterval * 1000L)
            }
        }
    }

    fun onCopied(word: String) {
        lastCopied = word
        log.add(0, word)
        if (log.size > 50) log.removeAt(log.lastIndex)
    }
}

class TranslateState {
    var input by mutableStateOf("")
    var output by mutableStateOf("")
    var busy by mutableStateOf(false)
    var modelsReady by mutableStateOf<Boolean?>(null)
    var downloading by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    /** The standard-Japanese rewrite that was sent to ML Kit (null if unchanged). */
    var normalized by mutableStateOf<String?>(null)
    private var job: Job? = null

    fun checkModels() { App.scope.launch { modelsReady = LocalTranslator.modelsDownloaded() } }

    fun download() {
        if (downloading) return
        downloading = true; error = null
        App.scope.launch {
            runCatching { LocalTranslator.download() }.onFailure { error = it.message }
            modelsReady = LocalTranslator.modelsDownloaded()
            downloading = false
        }
    }

    fun jaToEn(): Boolean = when (App.settings.translateDirection) {
        "ja-en" -> true
        "en-ja" -> false
        else -> com.belowdict.app.data.Kana.hasJapanese(input)
    }

    fun translate() {
        val text = input.trim()
        if (text.isEmpty()) return
        job?.cancel()
        busy = true; error = null
        job = App.scope.launch {
            val toEn = jaToEn()
            val useAi = App.settings.translatorEngine == "ai" && AiEngine.isInstalled()
            // casual game speech (っス, ねぇ, すげー …) confuses ML Kit; rewrite it into standard Japanese first
            val prepared = if (toEn && !useAi) com.belowdict.app.translate.Colloquial.normalize(text) else text
            normalized = prepared.takeIf { it != text }
            val r = runCatching {
                if (useAi) AiEngine.translate(text, toEn)
                else LocalTranslator.translate(prepared, toEn)
            }
            r.onSuccess { output = it }.onFailure { error = it.message ?: it.toString() }
            busy = false
        }
    }
}
