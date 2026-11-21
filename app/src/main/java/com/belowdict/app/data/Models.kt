package com.belowdict.app.data

import org.json.JSONArray
import org.json.JSONObject

data class KanjiForm(val text: String, val info: List<String>, val common: Boolean)
data class ReadingForm(val text: String, val info: List<String>, val common: Boolean, val restr: List<String>, val noKanji: Boolean)
data class LSource(val lang: String, val text: String, val wasei: Boolean)

data class Sense(
    val pos: List<String>,
    val glosses: List<String>,
    val misc: List<String> = emptyList(),
    val field: List<String> = emptyList(),
    val dial: List<String> = emptyList(),
    val info: List<String> = emptyList(),
    val xref: List<String> = emptyList(),
    val ant: List<String> = emptyList(),
    val stagk: List<String> = emptyList(),
    val stagr: List<String> = emptyList(),
    val lsource: List<LSource> = emptyList(),
)

data class FuriSeg(val text: String, val ruby: String)

data class Entry(
    val id: Long,
    val kanji: List<KanjiForm>,
    val readings: List<ReadingForm>,
    val senses: List<Sense>,
    val common: Boolean,
    val jlpt: Int,
    val rank: Int,
    val tags: Set<String>,
    val furigana: Map<String, List<FuriSeg>>,
) {
    /** Main written form (first non search-only kanji, else first reading). */
    val word: String get() = kanji.firstOrNull { "sK" !in it.info }?.text ?: readings.first().text
    val reading: String
        get() {
            val k = kanji.firstOrNull { "sK" !in it.info } ?: return readings.first().text
            return readings.firstOrNull { !it.noKanji && (it.restr.isEmpty() || k.text in it.restr) && "sk" !in it.info }?.text
                ?: readings.first().text
        }
    val hasKanji: Boolean get() = kanji.any { "sK" !in it.info }

    fun furiganaFor(k: String, r: String): List<FuriSeg> = furigana["$k|$r"] ?: listOf(FuriSeg(k, r))

    /** Other forms like Jisho's "Other forms" line. */
    fun otherForms(): List<Pair<String, String>> {
        val main = word to reading
        val out = ArrayList<Pair<String, String>>()
        if (hasKanji) {
            for (k in kanji) {
                if ("sK" in k.info) continue
                val rs = readings.filter { !it.noKanji && (it.restr.isEmpty() || k.text in it.restr) && "sk" !in it.info }
                for (r in rs) if ((k.text to r.text) != main) out.add(k.text to r.text)
            }
            for (r in readings) if (r.noKanji) out.add(r.text to "")
        } else {
            for (r in readings.drop(1)) if ("sk" !in r.info) out.add(r.text to "")
        }
        return out
    }

    companion object {
        private fun JSONArray?.strings(): List<String> {
            if (this == null) return emptyList()
            return List(length()) { getString(it) }
        }

        fun parse(id: Long, common: Int, jlpt: Int, rank: Int, tags: String, json: String): Entry {
            val o = JSONObject(json)
            val k = o.optJSONArray("K")
            val kanji = if (k == null) emptyList() else List(k.length()) {
                val a = k.getJSONArray(it); KanjiForm(a.getString(0), a.optJSONArray(1).strings(), a.optInt(2) == 1)
            }
            val r = o.getJSONArray("R")
            val readings = List(r.length()) {
                val a = r.getJSONArray(it)
                ReadingForm(a.getString(0), a.optJSONArray(1).strings(), a.optInt(2) == 1, a.optJSONArray(3).strings(), a.optInt(4) == 1)
            }
            val s = o.getJSONArray("S")
            val senses = List(s.length()) {
                val so = s.getJSONObject(it)
                val ls = so.optJSONArray("l")
                Sense(
                    pos = so.optJSONArray("p").strings(),
                    glosses = so.optJSONArray("g").strings(),
                    misc = so.optJSONArray("m").strings(),
                    field = so.optJSONArray("f").strings(),
                    dial = so.optJSONArray("d").strings(),
                    info = so.optJSONArray("i").strings(),
                    xref = so.optJSONArray("x").strings(),
                    ant = so.optJSONArray("a").strings(),
                    stagk = so.optJSONArray("sk").strings(),
                    stagr = so.optJSONArray("sr").strings(),
                    lsource = if (ls == null) emptyList() else List(ls.length()) { i ->
                        val a = ls.getJSONArray(i); LSource(a.optString(0), a.optString(1), a.optBoolean(2))
                    },
                )
            }
            val fu = HashMap<String, List<FuriSeg>>()
            o.optJSONObject("F")?.let { f ->
                for (key in f.keys()) {
                    val arr = f.getJSONArray(key)
                    fu[key] = List(arr.length()) { i -> val a = arr.getJSONArray(i); FuriSeg(a.getString(0), a.optString(1)) }
                }
            }
            return Entry(id, kanji, readings, senses, common == 1, jlpt, rank, tags.trim().split(' ').filter { it.isNotEmpty() }.toSet(), fu)
        }
    }
}

data class KanjiInfo(
    val c: String,
    val strokes: Int,
    val grade: Int,
    val jlpt: Int,
    val freq: Int,
    val wanikani: Int,
    val radical: Int,
    val parts: String,
    val on: List<String>,
    val kun: List<String>,
    val meanings: List<String>,
    val nanori: List<String>,
    val variants: List<String>,
)

data class Sentence(val id: Long, val jp: String, val en: String, val form: String? = null)

data class NameEntry(val id: Long, val kanji: List<String>, val readings: List<String>, val types: List<String>, val trans: List<String>)

data class Radical(val key: String, val display: String, val strokes: Int, val kanji: String)

data class WordHit(val entry: Entry, val reasons: List<String> = emptyList(), val via: String? = null)

data class SearchResult(
    val query: String,
    val words: List<WordHit> = emptyList(),
    val totalWords: Int = 0,
    val kanji: List<KanjiInfo> = emptyList(),
    val sentences: List<Sentence> = emptyList(),
    val names: List<NameEntry> = emptyList(),
    val note: String? = null,
    val interpretedAs: String? = null,
    val hasMore: Boolean = false,
)
