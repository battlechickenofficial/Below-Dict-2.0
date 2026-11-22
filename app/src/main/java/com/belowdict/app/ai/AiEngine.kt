package com.belowdict.app.ai

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.belowdict.app.App
import com.belowdict.app.data.Kana
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.Message
import com.google.ai.edge.litertlm.SamplerConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Optional local LLM (LiteRT-LM) used to break down grammar, words and expressions.
 * The model is only downloaded if the user chooses to, and is only loaded when first used unless
 * "keep loaded" is enabled in Settings.
 */
object AiEngine {
    data class Model(val id: String, val name: String, val desc: String, val url: String, val file: String, val sizeMb: Int)

    val MODELS = listOf(
        Model(
            "gemma4-e2b", "Gemma 4 E2B", "Recommended · Google · very good Japanese · 2.5 GB · ~4 GB RAM",
            "https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/resolve/main/gemma-4-E2B-it.litertlm", "gemma-4-E2B-it.litertlm", 2468
        ),
        Model(
            "gemma4-e4b", "Gemma 4 E4B", "Best quality · for 12–16 GB devices (Thor Max) · 3.5 GB · ~5 GB RAM",
            "https://huggingface.co/litert-community/gemma-4-E4B-it-litert-lm/resolve/main/gemma-4-E4B-it.litertlm", "gemma-4-E4B-it.litertlm", 3490
        ),
        Model(
            "qwen3-1.7b", "Qwen3 1.7B", "Lightweight · fast · good CJK · 0.9 GB",
            "https://huggingface.co/litert-community/Qwen3-1.7B/resolve/main/Qwen3-1.7B_dynamic_wi4b32_afp32.litertlm", "Qwen3-1.7B_dynamic_wi4b32_afp32.litertlm", 932
        ),
        Model(
            "tinyswallow-1.5b", "TinySwallow 1.5B", "Japanese-tuned (Sakana AI) · 1.5 GB",
            "https://huggingface.co/litert-community/TinySwallow-1.5B-Instruct/resolve/main/TinySwallow-1.5B-Instruct.litertlm", "TinySwallow-1.5B-Instruct.litertlm", 1495
        ),
        Model("custom", "Custom (.litertlm)", "Any LiteRT-LM model file imported from storage", "", "custom.litertlm", 0),
    )

    enum class Mode { BREAKDOWN, EXPLAIN, TRANSLATE, ASK }
    enum class Status { NOT_INSTALLED, DOWNLOADING, INSTALLED, LOADING, READY, ERROR }

    data class Msg(val user: Boolean, val text: String, val mode: Mode? = null)

    var status by mutableStateOf(Status.NOT_INSTALLED)
    var downloadProgress by mutableStateOf(0f)
    var error by mutableStateOf<String?>(null)
    var generating by mutableStateOf(false)
    var backendUsed by mutableStateOf("")
    val messages = mutableStateListOf<Msg>()
    /** Text in the AI tab's message box (shared so other tabs can put text there). */
    var draft by mutableStateOf(androidx.compose.ui.text.input.TextFieldValue(""))

    /** Puts [text] in the message box (quoted, cursor after it) so the user can ask about it. */
    fun prefill(text: String) {
        val t = text.trim()
        if (t.isEmpty()) return
        val s = "「$t」\n"
        draft = androidx.compose.ui.text.input.TextFieldValue(s, androidx.compose.ui.text.TextRange(s.length))
        App.tab = com.belowdict.app.Tab.AI
    }

    private var engine: Engine? = null
    private var conversation: Conversation? = null
    private var loadedModelId: String? = null
    private val lock = Mutex()
    private var genJob: Job? = null

    private val ctx: Context get() = App.ctx

    fun model(): Model = MODELS.firstOrNull { it.id == App.settings.aiModel } ?: MODELS[0]
    fun modelDir(): File = (ctx.getExternalFilesDir("models") ?: File(ctx.filesDir, "models")).apply { mkdirs() }
    fun modelFile(m: Model = model()): File = File(modelDir(), m.file)
    fun isInstalled(m: Model = model()): Boolean = modelFile(m).let { it.exists() && it.length() > 1_000_000 }

    fun refreshStatus() {
        if (status == Status.DOWNLOADING || status == Status.LOADING) return
        status = when {
            engine != null && loadedModelId == model().id -> Status.READY
            isInstalled() -> Status.INSTALLED
            else -> Status.NOT_INSTALLED
        }
        resumeDownloadWatch()
    }

    // ------------------------------------------------------------------------------------------
    // Download (Android DownloadManager, survives the app being in the background)
    // ------------------------------------------------------------------------------------------
    private val prefs get() = ctx.getSharedPreferences("ai", Context.MODE_PRIVATE)

    fun download(m: Model = model()) {
        if (m.url.isEmpty()) return
        val dm = ctx.getSystemService(DownloadManager::class.java)
        val part = File(modelDir(), m.file + ".part"); part.delete()
        val req = DownloadManager.Request(Uri.parse(m.url))
            .setTitle("Below Dict AI: ${m.name}")
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE)
            .setDestinationUri(Uri.fromFile(part))
            .setAllowedOverMetered(true)
        val id = dm.enqueue(req)
        prefs.edit().putLong("dl_id", id).putString("dl_model", m.id).apply()
        status = Status.DOWNLOADING
        downloadProgress = 0f
        watch(id, m)
    }

    fun cancelDownload() {
        val id = prefs.getLong("dl_id", -1)
        if (id >= 0) ctx.getSystemService(DownloadManager::class.java).remove(id)
        prefs.edit().remove("dl_id").apply()
        status = Status.NOT_INSTALLED
        refreshStatus()
    }

    private var watching = false
    private fun resumeDownloadWatch() {
        val id = prefs.getLong("dl_id", -1)
        val mid = prefs.getString("dl_model", null) ?: return
        if (id < 0 || watching) return
        val m = MODELS.firstOrNull { it.id == mid } ?: return
        status = Status.DOWNLOADING
        watch(id, m)
    }

    private fun watch(id: Long, m: Model) {
        watching = true
        App.scope.launch {
            val dm = ctx.getSystemService(DownloadManager::class.java)
            while (true) {
                val c = dm.query(DownloadManager.Query().setFilterById(id))
                var st = -1; var done = 0L; var total = 0L; var reason = 0
                c.use { if (it.moveToFirst()) {
                    st = it.getInt(it.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
                    done = it.getLong(it.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
                    total = it.getLong(it.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES))
                    reason = it.getInt(it.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON))
                } }
                if (total > 0) downloadProgress = done.toFloat() / total
                when (st) {
                    DownloadManager.STATUS_SUCCESSFUL -> {
                        val part = File(modelDir(), m.file + ".part")
                        val dst = modelFile(m)
                        dst.delete(); part.renameTo(dst)
                        prefs.edit().remove("dl_id").remove("dl_model").apply()
                        watching = false; status = Status.INSTALLED; refreshStatus()
                        if (App.settings.aiKeepLoaded) ensureLoaded()
                        return@launch
                    }
                    DownloadManager.STATUS_FAILED, -1 -> {
                        prefs.edit().remove("dl_id").remove("dl_model").apply()
                        watching = false; error = "Download failed ($reason)"; status = Status.ERROR
                        return@launch
                    }
                }
                delay(700)
            }
        }
    }

    fun deleteModel(m: Model = model()) {
        if (loadedModelId == m.id) unload()
        modelFile(m).delete()
        refreshStatus()
    }

    /** Copies a user-picked .litertlm file into the models folder as the "custom" model. */
    suspend fun importModel(uri: Uri) = withContext(Dispatchers.IO) {
        val m = MODELS.first { it.id == "custom" }
        val dst = modelFile(m)
        ctx.contentResolver.openInputStream(uri)!!.use { input -> dst.outputStream().use { input.copyTo(it, 1 shl 20) } }
        withContext(Dispatchers.Main) { App.settings.aiModel = "custom"; refreshStatus() }
    }

    // ------------------------------------------------------------------------------------------
    // Engine lifecycle
    // ------------------------------------------------------------------------------------------
    suspend fun ensureLoaded(): Boolean = lock.withLock {
        val m = model()
        if (engine != null && loadedModelId == m.id) return@withLock true
        if (!isInstalled(m)) { status = Status.NOT_INSTALLED; return@withLock false }
        unloadLocked()
        status = Status.LOADING; error = null
        val path = modelFile(m).absolutePath
        val result = runCatching { withContext(Dispatchers.IO) {
            val tries = if (App.settings.aiBackend == "gpu") listOf("gpu", "cpu") else listOf("cpu")
            var last: Throwable? = null
            for (b in tries) {
                try {
                    val backend = if (b == "gpu") Backend.GPU() else Backend.CPU()
                    val e = Engine(EngineConfig(path, backend))
                    e.initialize()
                    return@withContext Pair(e, b)
                } catch (t: Throwable) { last = t }
            }
            throw last ?: IllegalStateException("could not load model")
        } }
        return@withLock try {
            val (e, b) = result.getOrThrow()
            engine = e; loadedModelId = m.id; backendUsed = b.uppercase()
            status = Status.READY
            true
        } catch (t: Throwable) {
            error = t.message ?: t.toString(); status = Status.ERROR
            false
        }
    }

    fun unload() { App.scope.launch { lock.withLock { unloadLocked() }; refreshStatus() } }

    private fun unloadLocked() {
        runCatching { conversation?.close() }
        runCatching { engine?.close() }
        conversation = null; engine = null; loadedModelId = null
    }

    fun clearChat() {
        messages.clear()
        runCatching { conversation?.close() }
        conversation = null
    }

    private fun systemPrompt(): String {
        val s = App.settings
        val lang = if (s.aiAnswerLanguage == "ja") "Answer in natural, simple Japanese." else "Answer in English, but always quote the Japanese words."
        val custom = s.aiSystemPrompt.trim()
        return ("You are a patient, accurate Japanese tutor helping a learner who reads Japanese in video games, manga and anime. " +
            "Explain grammar, conjugations, particles, nuance and register clearly and concisely. Give readings in hiragana. " +
            "Never invent words; if unsure, say so. Use short headings and bullet points. $lang " + custom).trim()
    }

    private fun newConversation(e: Engine): Conversation {
        val t = App.settings.aiTemperature.toDouble()
        return e.createConversation(ConversationConfig(Contents.of(systemPrompt()), emptyList(), emptyList(), SamplerConfig(40, 0.95, t, 0)))
    }

    /** Dictionary entries for the words in [text] — grounds small models so they don't hallucinate. */
    private fun dictionaryHints(text: String): String {
        val d = App.dict ?: return ""
        if (!App.settings.aiUseDictionary || !Kana.hasJapanese(text)) return ""
        val sb = StringBuilder()
        var i = 0; var n = 0
        while (i < text.length && n < 30) {
            val c = text[i]
            if (!(Kana.isKana(c) || Kana.isKanji(c))) { i++; continue }
            val m = runCatching { d.longestMatch(text, i) }.getOrNull()
            if (m?.entry == null) { i++; continue }
            val e = m.entry
            val gloss = e.senses.take(2).joinToString("; ") { it.glosses.take(3).joinToString(", ") }
            val pos = e.senses.firstOrNull()?.pos?.take(2)?.joinToString(",") ?: ""
            sb.append("- ").append(m.surface)
            if (m.base != m.surface) sb.append(" (dictionary form ").append(m.base).append(")")
            sb.append(": ").append(e.word).append(" 【").append(e.reading).append("】 [").append(pos).append("] ").append(gloss).append('\n')
            i += m.surface.length; n++
        }
        return if (sb.isEmpty()) "" else "\n\nDictionary entries (JMdict) for words in the text, use them for accuracy:\n$sb"
    }

    /** Response length setting -> (instruction for the model, hard character cap or null). */
    private fun lengthLimit(): Pair<String, Int?> = when (App.settings.aiAnswerLength) {
        "short" -> "\n\nKeep the whole answer short: at most about 80 words." to 700
        "medium" -> "\n\nKeep the answer concise: at most about 200 words." to 1600
        "long" -> "\n\nYou may answer in detail, but stay under about 500 words." to 4000
        else -> "" to null
    }

    private fun buildPrompt(mode: Mode, text: String): String = buildPromptBody(mode, text) + lengthLimit().first

    private fun buildPromptBody(mode: Mode, text: String): String {
        val hints = dictionaryHints(text)
        val noThink = if (model().id.startsWith("qwen3")) " /no_think" else ""
        return when (mode) {
            Mode.BREAKDOWN -> "Break down this Japanese text for a learner.\n1) Split it into words/chunks. For each: the word, reading (hiragana), dictionary form, part of speech, meaning.\n" +
                "2) Explain every conjugation, particle and grammar pattern used.\n3) Give a natural English translation.\n\nText: 「$text」$hints$noThink"
            Mode.EXPLAIN -> "Explain the Japanese word or expression 「$text」: reading, meanings, nuance, register (casual/polite/etc.), how it is typically used, " +
                "and give 3 short example sentences with readings and translations.$hints$noThink"
            Mode.TRANSLATE -> if (Kana.hasJapanese(text)) "Translate this Japanese into English. First a literal word-by-word translation, then a natural one.\n\n「$text」$hints$noThink"
                else "Translate this into natural Japanese (with furigana in brackets for kanji):\n\n$text$noThink"
            Mode.ASK -> text + hints + noThink
        }
    }

    fun ask(mode: Mode, text: String) {
        val t = text.trim()
        if (t.isEmpty() || generating) return
        messages.add(Msg(true, t, mode))
        messages.add(Msg(false, ""))
        val idx = messages.lastIndex
        generating = true
        genJob = App.scope.launch {
            try {
                if (!ensureLoaded()) {
                    messages[idx] = Msg(false, "⚠ " + (error ?: "Model not installed. Download one in the AI tab or Settings."))
                    return@launch
                }
                val e = engine!!
                val conv = conversation ?: withContext(Dispatchers.IO) { newConversation(e) }.also { conversation = it }
                val prompt = buildPrompt(mode, t)
                val sb = StringBuilder()
                val cap = lengthLimit().second
                conv.sendMessageAsync(prompt)
                    .catch { ex -> sb.append("\n⚠ ").append(ex.message) }
                    // hard stop if the model ignores the length instruction
                    .takeWhile { cap == null || clean(sb.toString()).length < cap }
                    .collect { msg ->
                        val chunk = textOf(msg)
                        if (chunk.startsWith(sb) && sb.isNotEmpty()) { sb.setLength(0) }
                        sb.append(chunk)
                        messages[idx] = Msg(false, clean(sb.toString()))
                    }
                if (cap != null && clean(sb.toString()).length >= cap) {
                    runCatching { conv.cancelProcess() }
                    messages[idx] = Msg(false, clean(sb.toString()).trimEnd() + " …")
                }
                if (sb.isEmpty()) messages[idx] = Msg(false, "…")
            } catch (ex: Throwable) {
                messages[idx] = Msg(false, "⚠ ${ex.message ?: ex}")
                runCatching { conversation?.close() }; conversation = null
            } finally {
                generating = false
                if (!App.settings.aiKeepLoaded) scheduleIdleUnload()
            }
        }
    }

    /** One-shot generation used by the translator when its engine is set to "AI". */
    suspend fun translate(text: String, toEnglish: Boolean): String {
        if (!ensureLoaded()) throw IllegalStateException(error ?: "AI model not installed")
        val e = engine!!
        val noThink = if (model().id.startsWith("qwen3")) " /no_think" else ""
        val standard = if (toEnglish) com.belowdict.app.translate.Colloquial.normalize(text) else text
        val hints = if (toEnglish) dictionaryHints(standard) + (if (standard != text) "\n\nThe same line rewritten in standard Japanese (slang resolved): 「$standard」" else "") else ""
        val prompt = if (toEnglish)
            "Translate this Japanese line from a video game / anime into natural English. It is usually casual spoken dialogue " +
                "(slang like っス = です, ねぇ = ない, すげー = すごい). The text was read from the screen with OCR, so a word may be slightly " +
                "misread (e.g. デガシリー for デリカシー); if a word doesn't exist, use the closest real word that fits. " +
                "Keep honorifics like senpai. Output only the English translation.\n\n「$text」$hints$noThink"
        else "Translate the following into natural Japanese. Output only the translation.\n\n$text$noThink"
        return withContext(Dispatchers.IO) {
            val conv = e.createConversation(ConversationConfig(
                Contents.of("You are an expert translator of Japanese video games and anime into English, faithful to meaning and tone."),
                emptyList(), emptyList(), SamplerConfig(20, 0.9, 0.2, 0)))
            try { clean(textOf(conv.sendMessage(prompt))) } finally { conv.close() }
        }
    }

    fun stop() {
        runCatching { conversation?.cancelProcess() }
        genJob?.cancel()
        generating = false
    }

    private var idleJob: Job? = null
    private fun scheduleIdleUnload() {
        idleJob?.cancel()
        idleJob = App.scope.launch {
            delay(10 * 60 * 1000L)
            if (!generating && !App.settings.aiKeepLoaded) unload()
        }
    }

    private fun textOf(m: Message): String = m.contents.contents.filterIsInstance<Content.Text>().joinToString("") { it.text }

    private val THINK = Regex("<think>[\\s\\S]*?(</think>|$)")
    private fun clean(s: String) = THINK.replace(s, "").trimStart()
}
