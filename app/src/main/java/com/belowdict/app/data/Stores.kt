package com.belowdict.app.data

import android.content.ContentValues
import android.content.Context
import android.content.SharedPreferences
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty

/** Compose-observable settings persisted in SharedPreferences. */
class AppSettings(context: Context) {
    private val p: SharedPreferences = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    private inner class Pref<T>(private val key: String, private val def: T) : ReadWriteProperty<Any?, T> {
        @Suppress("UNCHECKED_CAST")
        private val state: MutableState<T> = mutableStateOf(
            when (def) {
                is Boolean -> p.getBoolean(key, def) as T
                is Int -> p.getInt(key, def) as T
                is Float -> p.getFloat(key, def) as T
                is String -> (p.getString(key, def) ?: def) as T
                else -> def
            }
        )

        override fun getValue(thisRef: Any?, property: KProperty<*>): T = state.value
        override fun setValue(thisRef: Any?, property: KProperty<*>, value: T) {
            state.value = value
            p.edit().apply {
                when (value) {
                    is Boolean -> putBoolean(key, value)
                    is Int -> putInt(key, value)
                    is Float -> putFloat(key, value)
                    is String -> putString(key, value)
                }
            }.apply()
        }
    }

    // Appearance
    var themeMode by Pref("themeMode", "dark")            // dark | light | black | system
    var accent by Pref("accent", 0)                        // index into Accents
    var fontScale by Pref("fontScale", 1.0f)
    /** Text size from before a sizing preset was applied (-1 = none active). */
    var fontScaleBeforePreset by Pref("fontScaleBeforePreset", -1f)
    var uiLanguage by Pref("uiLanguageV2", "mixed")        // ja = all Japanese | mixed = English UI, Japanese side panel + search bar | en = all English
    var sidebarWidth by Pref("sidebarWidth", 96)           // dp
    var compactSidebar by Pref("compactSidebar", false)
    var showOverlayButton by Pref("showOverlayButton", true)

    // Dictionary
    var showFurigana by Pref("showFurigana", true)
    var showRomaji by Pref("showRomaji", false)
    var showTags by Pref("showTags", true)
    var includeNames by Pref("includeNames", true)
    var searchAsYouType by Pref("searchAsYouType", true)
    var resultsPerPage by Pref("resultsPerPage", 40)
    var sentencesPerWord by Pref("sentencesPerWord", 5)
    var sentencesInSearch by Pref("sentencesInSearch", 8)
    var appendKanjiToSearch by Pref("appendKanjiToSearch", true)
    var hwEngine by Pref("hwEngine", "builtin")            // builtin | mlkit | both
    var hwAutoClear by Pref("hwAutoClear", true)

    // History
    var historyEnabled by Pref("historyEnabled", true)
    var historyMax by Pref("historyMax", 1000)

    // Screen reader
    var topDisplayId by Pref("topDisplayId", -1)           // -1 = auto (the display we're not on)
    var readerSource by Pref("readerSourceV2", "ocr")      // ocr | ui | both  (V2: default changed to OCR = only what is visible)
    var readerJapaneseOnly by Pref("readerJapaneseOnly", true)
    var readerAutoCapture by Pref("readerAutoCapture", false)
    var readerInterval by Pref("readerInterval", 3)
    var tapToCopy by Pref("tapToCopy", true)
    var tapPassThrough by Pref("tapPassThrough", false)
    var tapPopup by Pref("tapPopup", true)
    var tapOnBottomInOverlay by Pref("tapOnBottomInOverlay", true)
    var tapCopyMode by Pref("tapCopyMode", "word")         // word | line
    var tapAddToSearch by Pref("tapAddToSearch", true)
    var readerTextDirection by Pref("readerTextDirection", "auto") // auto | horizontal | vertical
    var readerVerticalReread by Pref("readerVerticalReread", true)  // re-read vertical text as horizontal rows

    // Kotoba decks (kotobaweb.com custom quiz decks)
    var kotobaDecks by Pref("kotobaDecks", "[]")          // JSON array, see KotobaDecks.kt
    var kotobaActiveDeck by Pref("kotobaActiveDeck", "")  // deck _id new words are added to
    var kotobaCookie by Pref("kotobaCookie", "")          // kotobaweb.com login session cookie
    var tapDeckButton by Pref("tapDeckButton", true)      // add / remove button in the tap popup

    // Translator
    var translatorEngine by Pref("translatorEngine", "mlkit")  // mlkit | ai
    var translateDirection by Pref("translateDirection", "auto") // auto | ja-en | en-ja

    // Overlay
    var bubbleSize by Pref("bubbleSize", 52)
    var bubbleOpacity by Pref("bubbleOpacity", 0.85f)
    var overlayPanelScale by Pref("overlayPanelScale", 0.92f)
    var bubbleX by Pref("bubbleX", -1)
    var bubbleY by Pref("bubbleY", -1)

    // AI
    var aiModel by Pref("aiModel", "gemma4-e2b")
    var aiBackend by Pref("aiBackend", "gpu")              // cpu | gpu
    var aiKeepLoaded by Pref("aiKeepLoaded", false)
    var aiMaxTokens by Pref("aiMaxTokens", 2048)
    var aiAnswerLength by Pref("aiAnswerLength", "medium")   // short | medium | long | none
    var aiTemperature by Pref("aiTemperature", 0.6f)
    var aiAnswerLanguage by Pref("aiAnswerLanguage", "en")  // en | ja
    var aiUseDictionary by Pref("aiUseDictionary", true)
    var aiSystemPrompt by Pref("aiSystemPrompt", "")
}

/** Search history (local SQLite). */
class HistoryStore(context: Context) : SQLiteOpenHelper(context, "user.db", null, 1) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE history(q TEXT PRIMARY KEY, ts INTEGER, n INTEGER DEFAULT 1)")
        db.execSQL("CREATE INDEX history_ts ON history(ts)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {}

    data class Item(val query: String, val time: Long, val count: Int)

    var version by mutableStateOf(0); private set

    fun add(q: String, max: Int) {
        val t = q.trim()
        if (t.isEmpty()) return
        val db = writableDatabase
        db.execSQL("INSERT INTO history(q, ts, n) VALUES(?, ?, 1) ON CONFLICT(q) DO UPDATE SET ts = excluded.ts, n = n + 1", arrayOf<Any>(t, System.currentTimeMillis()))
        db.execSQL("DELETE FROM history WHERE q NOT IN (SELECT q FROM history ORDER BY ts DESC LIMIT $max)")
        version++
    }

    fun list(filter: String = ""): List<Item> {
        val out = ArrayList<Item>()
        val c = if (filter.isBlank()) readableDatabase.rawQuery("SELECT q, ts, n FROM history ORDER BY ts DESC", null)
        else readableDatabase.rawQuery("SELECT q, ts, n FROM history WHERE q LIKE ? ORDER BY ts DESC", arrayOf("%${filter.trim()}%"))
        c.use { while (it.moveToNext()) out.add(Item(it.getString(0), it.getLong(1), it.getInt(2))) }
        return out
    }

    fun remove(q: String) { writableDatabase.delete("history", "q = ?", arrayOf(q)); version++ }
    fun clear() { writableDatabase.delete("history", null, null); version++ }
}

/** Copies the bundled databases out of the APK on first launch (or after an update). */
object AssetInstaller {
    val FILES = listOf("dict.db", "names.db")

    fun dbDir(context: Context) = File(context.filesDir, "db").apply { mkdirs() }

    fun needsInstall(context: Context, versionCode: Long): Boolean {
        val stamp = File(dbDir(context), "installed.txt")
        return !stamp.exists() || stamp.readText().trim() != versionCode.toString() || FILES.any { !File(dbDir(context), it).exists() }
    }

    fun install(context: Context, versionCode: Long, progress: (Float) -> Unit) {
        val dir = dbDir(context)
        val am = context.assets
        val known = runCatching {
            am.open("db_sizes.txt").bufferedReader().readLines().mapNotNull { l -> l.split(' ').takeIf { it.size == 2 }?.let { it[0] to it[1].toLong() } }.toMap()
        }.getOrDefault(emptyMap())
        val sizes = FILES.map { name -> known[name] ?: runCatching { am.openFd(name).use { it.length } }.getOrDefault(-1L) }
        val total = sizes.sumOf { if (it > 0) it else 200L shl 20 }.toFloat()
        var done = 0L
        val buf = ByteArray(1 shl 20)
        for (name in FILES) {
            val tmp = File(dir, "$name.part")
            am.open(name).use { input ->
                tmp.outputStream().use { out ->
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        progress((done / total).coerceAtMost(0.999f))
                    }
                }
            }
            val dst = File(dir, name)
            dst.delete()
            tmp.renameTo(dst)
        }
        File(dir, "installed.txt").writeText(versionCode.toString())
        progress(1f)
    }
}
