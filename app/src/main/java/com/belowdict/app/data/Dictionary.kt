package com.belowdict.app.data

import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Offline Jisho-style search over JMdict / JMnedict / KANJIDIC2 / Tatoeba.
 *
 * Supported query syntax (same as jisho.org):
 *  - Japanese (kanji / kana), conjugated words are deinflected (食べなかった -> 食べる)
 *  - romaji (taberu, kanji, shinbun)
 *  - English (eat, "to eat", house)
 *  - wildcards: * (any run) and ? (one character), e.g. 食* or *物 or 食?る
 *  - "quotes" for exact matches only
 *  - #tags: #common #jlpt-n5 (or #n5) #noun #verb #adj #adverb #ichidan #godan #transitive
 *           #intransitive #suru #particle #expression #counter #onomatopoeia #slang #honorific ...
 *    plus any raw JMdict code (#v5k, #adj-na, #uk, #col ...). Scope tags: #words #kanji #sentences #names
 */
class Dictionary(dictFile: File, namesFile: File?) {
    private val db: SQLiteDatabase = SQLiteDatabase.openDatabase(dictFile.path, null, SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS)
    private val names: SQLiteDatabase? = namesFile?.takeIf { it.exists() }?.let {
        SQLiteDatabase.openDatabase(it.path, null, SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS)
    }

    val tagDescriptions: Map<String, String> by lazy {
        val m = HashMap<String, String>()
        db.rawQuery("SELECT code, descr FROM tag", null).use { c -> while (c.moveToNext()) m[c.getString(0)] = c.getString(1) }
        names?.rawQuery("SELECT code, descr FROM tag", null)?.use { c -> while (c.moveToNext()) m.putIfAbsent(c.getString(0), c.getString(1)) }
        m
    }

    val meta: Map<String, String> by lazy {
        val m = HashMap<String, String>()
        db.rawQuery("SELECT k, v FROM meta", null).use { c -> while (c.moveToNext()) m[c.getString(0)] = c.getString(1) }
        m
    }

    private val FRIENDLY = mapOf(
        "n" to "Noun", "vs" to "Suru verb", "vt" to "Transitive verb", "vi" to "Intransitive verb", "v1" to "Ichidan verb",
        "adj-i" to "I-adjective", "adj-na" to "Na-adjective", "adj-no" to "No-adjective", "adj-t" to "Taru-adjective",
        "adj-pn" to "Pre-noun adjectival", "adj-f" to "Prenominal", "adv" to "Adverb", "adv-to" to "Adverb taking と",
        "exp" to "Expression", "prt" to "Particle", "suf" to "Suffix", "pref" to "Prefix", "n-suf" to "Noun, used as a suffix",
        "n-pref" to "Noun, used as a prefix", "ctr" to "Counter", "int" to "Interjection", "conj" to "Conjunction", "pn" to "Pronoun",
        "n-adv" to "Adverbial noun", "n-t" to "Temporal noun", "aux-v" to "Auxiliary verb", "aux" to "Auxiliary", "aux-adj" to "Auxiliary adjective",
        "cop" to "Copula", "num" to "Numeric", "vk" to "Kuru verb", "vs-i" to "Suru verb (included)", "vs-s" to "Suru verb (special class)",
        "vz" to "Ichidan verb (zuru)", "n-pr" to "Proper noun", "unc" to "Unclassified",
    )

    fun describeTag(code: String): String {
        FRIENDLY[code]?.let { return it }
        val d = tagDescriptions[code] ?: return code
        return d.replace('`', '\'').replaceFirstChar { it.uppercase() }
    }

    private val entryCache = object : LinkedHashMap<Long, Entry>(512, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, Entry>?) = size > 2000
    }

    // ------------------------------------------------------------------------------------------
    // Entries
    // ------------------------------------------------------------------------------------------
    fun entries(ids: List<Long>): List<Entry> {
        if (ids.isEmpty()) return emptyList()
        val missing = synchronized(entryCache) { ids.filter { it !in entryCache } }
        if (missing.isNotEmpty()) {
            missing.chunked(400).forEach { chunk ->
                db.rawQuery("SELECT id, common, jlpt, rank, tags, json FROM entry WHERE id IN (${chunk.joinToString(",")})", null).use { c ->
                    while (c.moveToNext()) {
                        val e = Entry.parse(c.getLong(0), c.getInt(1), c.getInt(2), c.getInt(3), c.getString(4), c.getString(5))
                        synchronized(entryCache) { entryCache[e.id] = e }
                    }
                }
            }
        }
        return synchronized(entryCache) { ids.mapNotNull { entryCache[it] } }
    }

    fun entry(id: Long): Entry? = entries(listOf(id)).firstOrNull()

    // ------------------------------------------------------------------------------------------
    // Query parsing
    // ------------------------------------------------------------------------------------------
    data class ParsedQuery(
        val text: String,
        val exact: Boolean,
        val tagFilters: List<List<String>>,   // AND of OR-groups of SQL LIKE patterns on entry.tags
        val scope: String?,             // words / kanji / sentences / names
        val tagLabels: List<String>,
    )

    private val VERBS = listOf("v1", "v1-s", "v5*", "vk", "vs-i", "vs-s", "vs-c", "vz", "v2*", "v4*", "vn", "vr", "aux-v")
    private val TAG_ALIASES = mapOf(
        "common" to listOf("common"),
        "noun" to listOf("n"), "nouns" to listOf("n"),
        "verb" to VERBS, "verbs" to VERBS,
        "adj" to listOf("adj-*"), "adjective" to listOf("adj-*"), "adjectives" to listOf("adj-*"),
        "i-adj" to listOf("adj-i"), "i-adjective" to listOf("adj-i"), "na-adj" to listOf("adj-na"), "na-adjective" to listOf("adj-na"),
        "no-adj" to listOf("adj-no"),
        "adverb" to listOf("adv"), "adv" to listOf("adv"),
        "particle" to listOf("prt"), "expression" to listOf("exp"), "expressions" to listOf("exp"),
        "ichidan" to listOf("v1"), "godan" to listOf("v5*"), "suru" to listOf("vs*"), "kuru" to listOf("vk"),
        "transitive" to listOf("vt"), "intransitive" to listOf("vi"),
        "counter" to listOf("ctr"), "pronoun" to listOf("pn"), "prefix" to listOf("pref"), "suffix" to listOf("suf"),
        "conjunction" to listOf("conj"), "interjection" to listOf("int"), "auxiliary" to listOf("aux*"),
        "onomatopoeia" to listOf("on-mim"), "slang" to listOf("sl"), "colloquial" to listOf("col"),
        "honorific" to listOf("hon"), "humble" to listOf("hum"), "polite" to listOf("pol"), "archaic" to listOf("arch"),
        "vulgar" to listOf("vulg"), "usually-kana" to listOf("uk"), "kana" to listOf("uk"), "idiomatic" to listOf("id"),
        "yojijukugo" to listOf("yoji"), "proverb" to listOf("proverb"), "abbreviation" to listOf("abbr"),
        "wasei" to listOf("wasei"), "computing" to listOf("comp"), "medicine" to listOf("med"), "food" to listOf("food"),
        "sports" to listOf("sports"), "manga" to listOf("manga"), "anime" to listOf("manga"), "game" to listOf("vidg"), "games" to listOf("vidg"),
        "kansai" to listOf("ksb"), "female" to listOf("fem"), "male" to listOf("male"), "children" to listOf("chn"),
    )
    private val SCOPES = setOf("words", "word", "kanji", "sentences", "sentence", "names", "name")

    fun parse(raw: String): ParsedQuery {
        val norm = Kana.normalizeInput(raw)
        val filters = ArrayList<List<String>>()
        val labels = ArrayList<String>()
        var scope: String? = null
        val rest = ArrayList<String>()
        for (tok in norm.split(' ')) {
            if (tok.startsWith("#") && tok.length > 1) {
                val t = tok.substring(1).lowercase()
                labels.add(t)
                when {
                    t in SCOPES -> scope = when (t) { "word", "words" -> "words"; "sentence", "sentences" -> "sentences"; "name", "names" -> "names"; else -> "kanji" }
                    Regex("(jlpt-?)?n([1-5])").matches(t) -> filters.add(listOf("% jlpt-n${t.last()} %"))
                    Regex("wanikani\\d+|wk\\d+").matches(t) -> { /* wanikani applies to kanji only */ }
                    else -> {
                        val codes = TAG_ALIASES[t] ?: listOf(t)
                        filters.add(codes.map { code -> if (code.endsWith("*")) "% ${code.dropLast(1)}%" else "% $code %" })
                    }
                }
            } else rest.add(tok)
        }
        var text = rest.joinToString(" ").trim()
        var exact = false
        if (text.length >= 2 && (text.startsWith('"') && text.endsWith('"') || text.startsWith('「') && text.endsWith('」'))) {
            text = text.substring(1, text.length - 1).trim(); exact = true
        }
        return ParsedQuery(text, exact, filters, scope, labels)
    }

    // ------------------------------------------------------------------------------------------
    // Search
    // ------------------------------------------------------------------------------------------
    private class Cand(val id: Long, var tier: Int, var score: Double, var reasons: List<String> = emptyList(), var via: String? = null)

    /** Cached ranked id list for paging. */
    private val rankedCache = ConcurrentHashMap<String, Triple<List<Long>, Map<Long, Pair<List<String>, String?>>, String?>>()

    fun search(raw: String, offset: Int = 0, limit: Int = 40, includeNames: Boolean = true, sentenceCount: Int = 10): SearchResult {
        val q = parse(raw)
        if (q.text.isEmpty() && q.tagFilters.isEmpty()) return SearchResult(raw)
        val key = raw.trim()
        val ranked = rankedCache.getOrPut(key) { rankWords(q) }
        if (rankedCache.size > 30) rankedCache.keys.take(10).forEach { if (it != key) rankedCache.remove(it) }
        val (ids, extra, interp) = ranked
        val pageIds = if (q.scope == null || q.scope == "words") ids.drop(offset).take(limit) else emptyList()
        val words = entries(pageIds).map { e -> val x = extra[e.id]; WordHit(e, x?.first ?: emptyList(), x?.second) }
        if (offset > 0) return SearchResult(raw, words = words, totalWords = ids.size, hasMore = offset + limit < ids.size, interpretedAs = interp)

        val japaneseText = when {
            q.text.isEmpty() -> null
            Kana.hasJapanese(q.text) -> q.text
            interp != null -> interp
            else -> null
        }
        val kanji = when {
            q.scope != null && q.scope != "kanji" -> emptyList()
            q.text.isEmpty() -> emptyList()
            Kana.hasKanji(q.text) -> kanjiIn(q.text)
            q.scope == "kanji" -> kanjiSearch(q.text)
            else -> emptyList()
        }
        val sentences = when {
            q.scope != null && q.scope != "sentences" -> emptyList()
            q.text.isEmpty() -> emptyList()
            else -> sentenceSearch(q.text, japaneseText, if (q.scope == "sentences") 100 else sentenceCount)
        }
        val nameHits = when {
            !includeNames || q.scope != null && q.scope != "names" -> emptyList()
            japaneseText == null || q.tagFilters.isNotEmpty() -> emptyList()
            else -> nameSearch(japaneseText, if (q.scope == "names") 100 else 12)
        }
        val note = extra.values.firstOrNull { it.first.isNotEmpty() && it.second != null }?.let { (r, via) -> "$via ← ${q.text}  (${r.joinToString(" › ")})" }
        return SearchResult(raw, words, ids.size, kanji, sentences, nameHits, note, interp, offset + limit < ids.size)
    }

    private fun tagSql(q: ParsedQuery, args: MutableList<String>): String {
        if (q.tagFilters.isEmpty()) return ""
        val sb = StringBuilder()
        for (group in q.tagFilters) {
            sb.append(" AND (").append(group.joinToString(" OR ") { "entry.tags LIKE ?" }).append(")")
            args.addAll(group)
        }
        return sb.toString()
    }

    private fun rankWords(q: ParsedQuery): Triple<List<Long>, Map<Long, Pair<List<String>, String?>>, String?> {
        val cands = LinkedHashMap<Long, Cand>()
        var interp: String? = null
        val text = q.text

        fun addAll(rows: List<Pair<Long, Double>>, tier: Int, reasons: List<String> = emptyList(), via: String? = null) {
            for ((id, score) in rows) {
                val c = cands[id]
                if (c == null || tier < c.tier || tier == c.tier && score < c.score) cands[id] = Cand(id, tier, score, reasons, via)
            }
        }

        when {
            text.isEmpty() -> {
                val args = ArrayList<String>()
                val sql = "SELECT id, common, rank FROM entry WHERE 1=1" + tagSql(q, args).replace("entry.", "") + " ORDER BY common DESC, rank, id LIMIT 3000"
                addAll(query(sql, args) { Pair(it.getLong(0), (if (it.getInt(1) == 1) 0.0 else 1000.0) + it.getInt(2)) }, 0)
            }
            Kana.hasJapanese(text) -> japanese(text, q, ::addAll)
            else -> {
                val romaji = if (Kana.looksLikeRomaji(text)) Kana.romajiToHiragana(text) else null
                val english = if (text.contains('*') || text.contains('?')) emptyList() else englishSearch(text, q)
                val jp = LinkedHashMap<Long, Cand>()
                if (romaji != null && romaji.isNotEmpty()) {
                    interp = romaji
                    japanese(romaji, q) { rows, tier, reasons, via ->
                        for ((id, score) in rows) {
                            val c = jp[id]
                            if (c == null || tier < c.tier || tier == c.tier && score < c.score) jp[id] = Cand(id, tier, score, reasons, via)
                        }
                    }
                }
                val englishStrong = english.isNotEmpty() && english.first().second < 30.0
                val jpExact = jp.values.any { it.tier == 0 }
                // English first for real English words (house, eat), romaji first otherwise (taberu)
                val englishFirst = englishStrong && !(jpExact && jp.values.filter { it.tier == 0 }.minOf { it.score } < english.first().second - 10)
                if (englishFirst) {
                    addAll(english, 0)
                    // for real English words only keep exact/conjugated romaji hits, not "starts with" noise
                    jp.values.filter { it.tier <= 1 }.forEach { addAll(listOf(it.id to it.score), it.tier + 1, it.reasons, it.via) }
                    if (jp.values.none { it.tier <= 1 }) interp = null
                } else {
                    jp.values.forEach { addAll(listOf(it.id to it.score), it.tier, it.reasons, it.via) }
                    addAll(english, 3)
                }
                if (jp.isEmpty()) interp = null
            }
        }
        val sorted = cands.values.sortedWith(compareBy<Cand>({ it.tier }, { it.score }, { it.id }))
        val extra = HashMap<Long, Pair<List<String>, String?>>()
        for (c in sorted) if (c.reasons.isNotEmpty() || c.via != null) extra[c.id] = c.reasons.reversed() to c.via
        return Triple(sorted.map { it.id }, extra, interp)
    }

    private fun <T> query(sql: String, args: List<String>, map: (Cursor) -> T): List<T> {
        val out = ArrayList<T>()
        db.rawQuery(sql, args.toTypedArray()).use { c -> while (c.moveToNext()) out.add(map(c)) }
        return out
    }

    private fun termScore(c: Cursor, base: Int): Double {
        // columns: e, entry.common, entry.rank, term.common, term.rank, len
        val entryCommon = c.getInt(1) == 1
        val termCommon = c.getInt(3) == 1
        return base + (if (termCommon) 0.0 else if (entryCommon) 40.0 else 120.0) + minOf(c.getInt(4), c.getInt(2)).coerceAtMost(999) / 10.0 + c.getInt(5) * 0.5
    }

    private fun japanese(text: String, q: ParsedQuery, add: (List<Pair<Long, Double>>, Int, List<String>, String?) -> Unit) {
        val hira = Kana.toHiragana(text)
        val cols = "SELECT term.e, entry.common, entry.rank, term.common, term.rank, length(term.t) FROM term JOIN entry ON entry.id = term.e"
        if (text.contains('*') || text.contains('?') || text.contains('＊') || text.contains('？')) {
            val glob = hira.replace('＊', '*').replace('？', '?')
            val args = arrayListOf(glob, text.replace('＊', '*').replace('？', '?'))
            val rows = query("$cols WHERE (term.n GLOB ? OR term.t GLOB ?)" + tagSql(q, args) + " LIMIT 4000", args) { it.getLong(0) to termScore(it, 0) }
            add(rows, 0, emptyList(), null)
            return
        }
        // 1. exact
        run {
            val args = arrayListOf(text, hira)
            // a kana query matching only the *reading* of a word normally written in kanji (に → 二) ranks
            // below words actually written that way (the particle に, uk words)
            val kanaPenalty = if (text.all { Kana.isKana(it) || it == 'ー' })
                ", (CASE WHEN term.kind = 1 AND entry.tags NOT LIKE '% uk %' AND entry.tags NOT LIKE '% prt %' AND " +
                    "EXISTS(SELECT 1 FROM term t2 WHERE t2.e = term.e AND t2.kind = 0) THEN 1 ELSE 0 END)" else ", 0"
            val sql = "SELECT term.e, entry.common, entry.rank, term.common, term.rank, length(term.t)$kanaPenalty FROM term JOIN entry ON entry.id = term.e"
            add(query("$sql WHERE (term.t = ? OR term.n = ?)" + tagSql(q, args), args) { it.getLong(0) to termScore(it, 0) + it.getInt(6) * 60 }, 0, emptyList(), null)
        }
        if (q.exact) return
        // 2. deinflected forms
        val forms = Deinflector.deinflect(text).drop(1)
        if (forms.isNotEmpty()) {
            val byTerm = forms.groupBy { it.term }
            val candidates = ArrayList<String>(byTerm.keys)
            // noun + する  ->  noun (vs)
            for (f in forms) if (f.type and Deinflector.VS != 0 && f.term.endsWith("する") && f.term.length > 2) candidates.add(f.term.dropLast(2))
            candidates.distinct().chunked(200).forEach { chunk ->
                val args = ArrayList<String>()
                val ph = chunk.joinToString(",") { "?" }
                args.addAll(chunk); args.addAll(chunk.map { Kana.toHiragana(it) })
                val rows = query("SELECT term.e, entry.common, entry.rank, term.common, term.rank, length(term.t), term.t, term.n FROM term JOIN entry ON entry.id = term.e WHERE (term.t IN ($ph) OR term.n IN ($ph))" + tagSql(q, args), args) {
                    Triple(it.getLong(0), termScore(it, 0), it.getString(6) to it.getString(7))
                }
                if (rows.isEmpty()) return@forEach
                val ents = entries(rows.map { it.first }.distinct()).associateBy { it.id }
                for ((id, score, tn) in rows) {
                    val e = ents[id] ?: continue
                    val pos = e.senses.flatMap { it.pos }.toSet()
                    val (t, n) = tn
                    val matchForm = byTerm[t] ?: byTerm.entries.firstOrNull { Kana.toHiragana(it.key) == n }?.value
                    val viaSuru = byTerm[t + "する"] ?: byTerm.entries.firstOrNull { Kana.toHiragana(it.key) == n + "する" }?.value
                    val ok = matchForm?.firstOrNull { Deinflector.posMatches(it.type, pos) }
                        ?: viaSuru?.firstOrNull { pos.any { p -> p.startsWith("vs") } }
                    if (ok != null) add(listOf(id to score + ok.reasons.size), 1, ok.reasons, ok.term)
                }
            }
        }
        // 3. prefix (words starting with the query)
        run {
            val args = arrayListOf(hira, hira + "￿")
            add(query("$cols WHERE term.n >= ? AND term.n < ?" + tagSql(q, args) + " ORDER BY entry.common DESC, entry.rank LIMIT 600", args) {
                it.getLong(0) to termScore(it, 0)
            }, 2, emptyList(), null)
        }
        // 4. contains (compounds with the query inside), kanji queries only like Jisho
        if (Kana.hasKanji(text) || text.length >= 3) {
            val args = arrayListOf("%$text%")
            add(query("$cols WHERE term.t LIKE ? AND term.kind = 0" + tagSql(q, args) + " ORDER BY entry.common DESC, entry.rank LIMIT 400", args) {
                it.getLong(0) to termScore(it, 0)
            }, 3, emptyList(), null)
        }
    }

    private val PAREN = Regex("\\([^)]*\\)")

    private fun englishSearch(text: String, q: ParsedQuery): List<Pair<Long, Double>> {
        val words = text.lowercase().replace(Regex("[^a-z0-9' -]"), " ").trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (words.isEmpty()) return emptyList()
        val match = if (q.exact || words.size > 1) "\"${words.joinToString(" ")}\"" else words[0]
        val qn = words.joinToString(" ").removePrefix("to ")
        val args = arrayListOf(match)
        val rows = try {
            query("SELECT gloss.e, gloss.s, gloss.g, entry.common, entry.rank, entry.jlpt FROM gloss JOIN entry ON entry.id = gloss.e WHERE gloss MATCH ?" + tagSql(q, args) + " LIMIT 6000", args) {
                Triple(it.getLong(0), it.getInt(1), Triple(it.getString(2), it.getInt(3) == 1, it.getInt(4) * 10 + it.getInt(5)))
            }
        } catch (e: Exception) { emptyList() }
        val best = HashMap<Long, Double>()
        for ((id, s, info) in rows) {
            val (g, common, rankJlpt) = info
            val rank = rankJlpt / 10
            val jlpt = rankJlpt % 10
            var base = 4.0
            var pos = 0
            for (item in g.split("; ")) {
                val it2 = PAREN.replace(item.lowercase(), "").trim().removePrefix("to ").trim()
                val b = when {
                    it2 == qn -> 0.0
                    it2.startsWith("$qn ") || it2.endsWith(" $qn") -> 1.5
                    Regex("\\b${Regex.escape(qn)}\\b").containsMatchIn(it2) -> 2.5
                    else -> 4.0
                }
                if (b < base) base = b + pos * 0.1
                pos++
            }
            if (q.exact && base > 0.5) continue
            val glossCount = g.count { it == ';' }
            val score = base * 10 + s * 2.5 + (if (common) 0.0 else 15.0) + rank.coerceAtMost(999) / 25.0 +
                glossCount * 0.8 - jlpt * 1.6
            val prev = best[id]
            if (prev == null || score < prev) best[id] = score
        }
        return best.entries.sortedBy { it.value }.map { it.key to it.value }
    }

    // ------------------------------------------------------------------------------------------
    // Sentences
    // ------------------------------------------------------------------------------------------
    fun sentenceSearch(text: String, japanese: String?, limit: Int): List<Sentence> {
        if (japanese != null && Kana.hasJapanese(japanese)) {
            val pat = "%" + japanese.replace("*", "%").replace("?", "_") + "%"
            val out = query("SELECT id, jp, en FROM sentence WHERE jp LIKE ? ORDER BY length(jp) LIMIT $limit", listOf(pat)) {
                Sentence(it.getLong(0), it.getString(1), it.getString(2), japanese)
            }
            if (out.isNotEmpty() || Kana.hasJapanese(text)) return out
        }
        val words = text.lowercase().replace(Regex("[^a-z0-9' -]"), " ").trim()
        if (words.isEmpty()) return emptyList()
        return try {
            query("SELECT s.id, s.jp, s.en FROM sent_fts JOIN sentence s ON s.id = sent_fts.docid WHERE sent_fts MATCH ? LIMIT $limit", listOf("\"$words\"")) {
                Sentence(it.getLong(0), it.getString(1), it.getString(2))
            }
        } catch (e: Exception) { emptyList() }
    }

    fun sentencesForEntry(id: Long, offset: Int = 0, limit: Int = 10): List<Sentence> =
        query("SELECT s.id, s.jp, s.en, w.form FROM sent_word w JOIN sentence s ON s.id = w.s WHERE w.e = ? ORDER BY w.good DESC, length(s.jp) LIMIT $limit OFFSET $offset", listOf(id.toString())) {
            Sentence(it.getLong(0), it.getString(1), it.getString(2), it.getString(3))
        }

    fun sentenceCountForEntry(id: Long): Int =
        db.rawQuery("SELECT count(*) FROM sent_word WHERE e = ?", arrayOf(id.toString())).use { if (it.moveToFirst()) it.getInt(0) else 0 }

    // ------------------------------------------------------------------------------------------
    // Names
    // ------------------------------------------------------------------------------------------
    fun nameSearch(text: String, limit: Int): List<NameEntry> {
        val n = names ?: return emptyList()
        val hira = Kana.toHiragana(text)
        val ids = LinkedHashSet<Long>()
        n.rawQuery("SELECT e FROM nterm WHERE t = ? OR n = ? LIMIT $limit", arrayOf(text, hira)).use { c -> while (c.moveToNext()) ids.add(c.getLong(0)) }
        if (ids.size < limit) n.rawQuery("SELECT e FROM nterm WHERE n >= ? AND n < ? LIMIT ${limit - ids.size}", arrayOf(hira, hira + "￿")).use { c ->
            while (c.moveToNext()) ids.add(c.getLong(0))
        }
        if (ids.isEmpty()) return emptyList()
        val out = HashMap<Long, NameEntry>()
        n.rawQuery("SELECT id, json FROM name WHERE id IN (${ids.joinToString(",")})", null).use { c ->
            while (c.moveToNext()) {
                val o = JSONObject(c.getString(1))
                fun arr(k: String) = o.optJSONArray(k)?.let { a -> List(a.length()) { a.getString(it) } } ?: emptyList()
                out[c.getLong(0)] = NameEntry(c.getLong(0), arr("K"), arr("R"), arr("T"), arr("G"))
            }
        }
        return ids.mapNotNull { out[it] }
    }

    // ------------------------------------------------------------------------------------------
    // Kanji
    // ------------------------------------------------------------------------------------------
    private fun kanjiFrom(c: Cursor): KanjiInfo {
        val o = JSONObject(c.getString(8))
        fun arr(k: String) = o.optJSONArray(k)?.let { a -> List(a.length()) { a.getString(it) } } ?: emptyList()
        return KanjiInfo(c.getString(0), c.getInt(1), c.getInt(2), c.getInt(3), c.getInt(4), c.getInt(5), c.getInt(6), c.getString(7) ?: "",
            arr("on"), arr("kun"), arr("m"), arr("na"), arr("v"))
    }

    private val KCOLS = "SELECT c, strokes, grade, jlpt, freq, wk, rad, parts, json FROM kanji"

    fun kanji(c: String): KanjiInfo? = db.rawQuery("$KCOLS WHERE c = ?", arrayOf(c)).use { if (it.moveToFirst()) kanjiFrom(it) else null }

    fun kanjiIn(text: String): List<KanjiInfo> {
        val chars = text.codePoints().toArray().filter { Kana.isKanji(it) }.map { String(Character.toChars(it)) }.distinct().take(20)
        return chars.mapNotNull { kanji(it) }
    }

    /** Kanji by English meaning, reading (kana) or #tags like jlpt / grade. */
    fun kanjiSearch(text: String): List<KanjiInfo> {
        val t = text.trim()
        if (t.isEmpty()) return emptyList()
        if (Kana.hasKanji(t)) return kanjiIn(t)
        val out = ArrayList<KanjiInfo>()
        val (sql, args) = if (Kana.hasJapanese(t)) {
            val h = Kana.toHiragana(t); val k = Kana.toKatakana(t)
            "$KCOLS WHERE json LIKE ? OR json LIKE ? OR json LIKE ? ORDER BY freq = 0, freq, strokes LIMIT 120" to arrayOf("%\"$k\"%", "%\"$h\"%", "%\"$h.%")
        } else {
            "$KCOLS WHERE json LIKE ? ORDER BY freq = 0, freq, strokes LIMIT 120" to arrayOf("%\"m\":[%\"${t.lowercase()}%")
        }
        db.rawQuery(sql, args).use { c -> while (c.moveToNext()) out.add(kanjiFrom(c)) }
        // keep meanings that actually contain the word, exact meaning first
        if (!Kana.hasJapanese(t)) {
            val tl = t.lowercase()
            return out.filter { k -> k.meanings.any { it.lowercase().contains(tl) } }
                .sortedWith(compareBy({ k -> if (k.meanings.any { it.lowercase() == tl }) 0 else 1 }, { if (it.freq == 0) 9999 else it.freq }))
        }
        return out
    }

    fun wordsWithKanji(c: String, limit: Int = 30): List<Entry> {
        val ids = query("SELECT DISTINCT term.e FROM term JOIN entry ON entry.id = term.e WHERE term.kind = 0 AND term.t LIKE ? ORDER BY entry.common DESC, entry.rank LIMIT $limit", listOf("%$c%")) { it.getLong(0) }
        return entries(ids)
    }

    // ------------------------------------------------------------------------------------------
    // Radicals (search by parts)
    // ------------------------------------------------------------------------------------------
    val radicals: List<Radical> by lazy {
        query("SELECT r, disp, strokes, kanji FROM radical ORDER BY strokes, rowid", emptyList()) { Radical(it.getString(0), it.getString(1), it.getInt(2), it.getString(3)) }
    }

    val kanjiStrokes: Map<String, Int> by lazy {
        val m = HashMap<String, Int>(14000)
        db.rawQuery("SELECT c, strokes, freq FROM kanji", null).use { c -> while (c.moveToNext()) m[c.getString(0)] = c.getInt(1) }
        m
    }
    private val kanjiFreq: Map<String, Int> by lazy {
        val m = HashMap<String, Int>(14000)
        db.rawQuery("SELECT c, freq FROM kanji", null).use { c -> while (c.moveToNext()) m[c.getString(0)] = c.getInt(1) }
        m
    }

    private fun splitChars(s: String): List<String> = s.codePoints().toArray().map { String(Character.toChars(it)) }

    /** Returns kanji containing all [selected] radicals, grouped by stroke count, plus the radicals still possible. */
    fun kanjiByRadicals(selected: Set<String>): Pair<List<Pair<Int, List<String>>>, Set<String>> {
        if (selected.isEmpty()) return emptyList<Pair<Int, List<String>>>() to radicals.map { it.key }.toSet()
        val byKey = radicals.associateBy { it.key }
        var set: Set<String>? = null
        for (r in selected) {
            val ks = splitChars(byKey[r]?.kanji ?: "").toSet()
            set = if (set == null) ks else set.intersect(ks)
        }
        val result = set ?: emptySet()
        val possible = radicals.filter { r -> r.key in selected || splitChars(r.kanji).any { it in result } }.map { it.key }.toSet()
        val grouped = result.groupBy { kanjiStrokes[it] ?: 99 }.toSortedMap().map { (s, ks) ->
            s to ks.sortedBy { k -> kanjiFreq[k]?.takeIf { it > 0 } ?: 9999 }
        }
        return grouped to possible
    }

    // ------------------------------------------------------------------------------------------
    // Longest dictionary match at a position (used by tap-to-copy and text lookups)
    // ------------------------------------------------------------------------------------------
    data class Match(val surface: String, val entry: Entry?, val base: String, val name: NameEntry? = null)

    /** Japanese text characters a word can be made of (no punctuation / spaces / latin). */
    private fun isWordChar(c: Char) = Kana.isKana(c) || Kana.isKanji(c) || c == 'ー' || c == '々' || Character.isSurrogate(c)

    private val termCache = object : LinkedHashMap<String, List<Long>>(4096, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<Long>>?) = size > 20000
    }

    private fun termIds(term: String): List<Long> {
        synchronized(termCache) { termCache[term]?.let { return it } }
        val ids = query("SELECT e FROM term WHERE t = ? OR n = ? LIMIT 8", listOf(term, Kana.toHiragana(term))) { it.getLong(0) }
        synchronized(termCache) { termCache[term] = ids }
        return ids
    }

    fun longestMatch(text: String, start: Int, maxLen: Int = 14): Match? {
        if (start !in text.indices || !isWordChar(text[start])) return null
        // never let a word run across punctuation / spaces
        var end = start
        while (end < text.length && end - start < maxLen && isWordChar(text[end])) end++
        for (e in end downTo start + 1) {
            val sub = text.substring(start, e)
            // a single word is never written half hiragana, half katakana (の+ダ is not のだ)
            if (sub.any { Kana.isHiragana(it) } && sub.any { Kana.isKatakana(it) && it != 'ー' }) continue
            for (f in Deinflector.deinflect(sub)) {
                val ids = termIds(f.term)
                if (ids.isEmpty()) continue
                // kana text (に, ために, よく …) is usually a particle / kana word, not a kanji homophone (二)
                val kanaOnly = sub.all { Kana.isKana(it) || it == 'ー' }
                fun kanaFit(en: Entry): Int {
                    if (!kanaOnly) return 0
                    if (!en.hasKanji) return 0
                    val written = en.senses.any { s -> "uk" in s.misc } || en.senses.any { s -> s.pos.any { p -> p == "prt" || p.startsWith("aux") || p == "conj" || p == "int" || p == "exp" } }
                    return if (written) 0 else 1
                }
                val ents = entries(ids).sortedWith(compareBy({ kanaFit(it) }, { !it.common }, { it.rank }))
                val ok = ents.firstOrNull { en -> Deinflector.posMatches(f.type, en.senses.flatMap { it.pos }) } ?: continue
                return Match(sub, ok, f.term)
            }
        }
        return null
    }

    /** Longest kanji / katakana run starting at [start] that is a name in JMnedict (陽介, 足立 …). */
    private fun nameStartingAt(text: String, start: Int, mustCover: Int = start, maxLen: Int = 8): Match? {
        val n = names ?: return null
        fun nameChar(c: Char) = Kana.isKanji(c) || Kana.isKatakana(c) || c == 'ー' || c == '々'
        if (start !in text.indices || !nameChar(text[start])) return null
        var end = start
        while (end < text.length && end - start < maxLen && nameChar(text[end])) end++
        for (e in end downTo maxOf(start + 2, mustCover + 1)) {
            val sub = text.substring(start, e)
            val id = n.rawQuery("SELECT e FROM nterm WHERE t = ? LIMIT 1", arrayOf(sub)).use { if (it.moveToFirst()) it.getLong(0) else null } ?: continue
            val ne = n.rawQuery("SELECT json FROM name WHERE id = ?", arrayOf(id.toString())).use { c ->
                if (!c.moveToFirst()) null else JSONObject(c.getString(0)).let { o ->
                    fun arr(k: String) = o.optJSONArray(k)?.let { a -> List(a.length()) { a.getString(it) } } ?: emptyList()
                    NameEntry(id, arr("K"), arr("R"), arr("T"), arr("G"))
                }
            }
            return Match(sub, null, sub, ne)
        }
        return null
    }

    /**
     * The word or expression around position [idx] (used when tapping text on screen).
     * The tap may land in the middle of a word, so starts up to [maxBack] characters earlier are
     * tried and the longest dictionary match that covers [idx] wins (ダミー when tapping ミ).
     * Names (陽介) are used when they are longer than any dictionary word there.
     */
    fun wordAt(rawText: String, idx: Int, maxBack: Int = 6): Match? {
        val text = Kana.normalizeOcr(rawText)
        if (idx !in text.indices) return null
        var best: Match? = null
        var bestStart = idx
        var s = idx
        while (s > 0 && idx - s < maxBack && isWordChar(text[s - 1])) s--
        for (start in s..idx) {
            val m = longestMatch(text, start) ?: continue
            if (start + m.surface.length <= idx) continue
            val len = m.surface.length
            val bestLen = best?.surface?.length ?: 0
            // longer wins; on a tie prefer the one starting closer to the tap
            if (len > bestLen || len == bestLen && start > bestStart) { best = m; bestStart = start }
        }
        // OCR stray dakuten (ごれ → これ)
        if ((best?.surface?.length ?: 0) <= 1) {
            for (k in s..idx) {
                val p = devoice(text[k]) ?: continue
                val fixed = text.substring(0, k) + p + text.substring(k + 1)
                for (start in s..idx) {
                    val m = longestMatch(fixed, start) ?: continue
                    if (start + m.surface.length <= idx || start > k || start + m.surface.length <= k) continue
                    if (m.surface.length > (best?.surface?.length ?: 0)) { best = m; bestStart = start }
                }
            }
        }
        for (start in s..idx) {
            val nm = nameStartingAt(text, start, mustCover = idx) ?: continue
            if (nm.surface.length > (best?.surface?.length ?: 0)) { best = nm; bestStart = start }
            break
        }
        return best
    }

    /** が→か, ぱ→は … (null if the kana has no (han)dakuten). */
    private fun devoice(c: Char): Char? {
        if (!Kana.isKana(c)) return null
        val d = java.text.Normalizer.normalize(c.toString(), java.text.Normalizer.Form.NFD)
        return if (d.length == 2 && (d[1] == '゙' || d[1] == '゚')) d[0] else null
    }

    data class Token(val surface: String, val base: String, val entry: Entry?, val name: NameEntry?)

    /** Splits Japanese text into dictionary words (greedy longest match, conjugations kept together). */
    fun tokenize(text: String, max: Int = 300): List<Token> {
        val out = ArrayList<Token>()
        var i = 0
        while (i < text.length && out.size < max) {
            if (!isWordChar(text[i])) { i++; continue }
            var m = longestMatch(text, i)
            // OCR often adds a stray dakuten (これ read as ごれ): retry with the plain kana
            val plain = devoice(text[i])
            if (plain != null && (m == null || m.surface.length <= 1)) {
                val alt = longestMatch(text.substring(0, i) + plain + text.substring(i + 1), i)
                if (alt != null && alt.surface.length > (m?.surface?.length ?: 0)) m = alt
            }
            val nm = nameStartingAt(text, i)
            val pick = if (nm != null && nm.surface.length > (m?.surface?.length ?: 0)) nm else m
            if (pick != null) {
                out.add(Token(pick.surface, pick.base, pick.entry, pick.name)); i += pick.surface.length
            } else {
                // unknown: keep the run of the same script together
                val c = text[i]
                var e = i + 1
                while (!Kana.isHiragana(c) && e < text.length && isWordChar(text[e]) && Kana.isKanji(text[e]) == Kana.isKanji(c) && Kana.isKatakana(text[e]) == Kana.isKatakana(c)) e++
                val sub = text.substring(i, e)
                out.add(Token(sub, sub, null, null)); i = e
            }
        }
        return out
    }

    fun close() { db.close(); names?.close() }
}
