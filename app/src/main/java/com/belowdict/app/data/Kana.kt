package com.belowdict.app.data

/** Kana / romaji helpers used for Jisho-style searching. */
object Kana {

    fun isHiragana(c: Char) = c in 'ぁ'..'ゟ'
    fun isKatakana(c: Char) = c in '゠'..'ヿ' || c in 'ㇰ'..'ㇿ' || c in 'ｦ'..'ﾟ'
    fun isKana(c: Char) = isHiragana(c) || isKatakana(c)
    fun isKanji(c: Char) = c in '一'..'鿿' || c in '㐀'..'䶿' || c in '豈'..'﫿' || c == '々' || c == '〆' || c == 'ヶ'
    fun isKanji(cp: Int) = cp in 0x4e00..0x9fff || cp in 0x3400..0x4dbf || cp in 0x20000..0x2ffff || cp in 0xf900..0xfaff || cp == 0x3005
    fun isJapanese(c: Char) = isKana(c) || isKanji(c) || c == 'ー' || c in '　'..'〿' || c in '＀'..'￯'
    fun hasJapanese(s: String) = s.any { isKana(it) || isKanji(it) || Character.isSurrogate(it) }
    fun hasKanji(s: String) = s.codePoints().anyMatch { isKanji(it) }

    fun toHiragana(s: String): String {
        val sb = StringBuilder(s.length)
        for (c in s) sb.append(if (c in 'ァ'..'ヶ') (c - 0x60) else c)
        return sb.toString()
    }

    fun toKatakana(s: String): String {
        val sb = StringBuilder(s.length)
        for (c in s) sb.append(if (c in 'ぁ'..'ゖ') (c + 0x60) else c)
        return sb.toString()
    }

    /** Full-width ASCII -> half-width, collapse whitespace. */
    fun normalizeInput(s: String): String {
        val sb = StringBuilder(s.length)
        for (c in s) {
            sb.append(
                when (c) {
                    in '！'..'～' -> (c - 0xfee0)
                    '　' -> ' '
                    else -> c
                }
            )
        }
        return sb.toString().trim().replace(Regex("\\s+"), " ")
    }

    /** Fixes common OCR slips: a dash / 一 right after katakana is really the long-vowel mark ー. */
    fun normalizeOcr(s: String): String {
        val sb = StringBuilder(s.length)
        for (i in s.indices) {
            val c = s[i]
            val prev = sb.lastOrNull()
            if (prev != null && (isKatakana(prev) && prev != '・') && c in "-－‐‑–—―一ｰ~〜") sb.append('ー') else sb.append(c)
        }
        return sb.toString()
    }

    // ---------------------------------------------------------------------------------------------
    // Romaji -> hiragana (Hepburn, Kunrei and wapuro spellings)
    // ---------------------------------------------------------------------------------------------
    private val ROMA: Map<String, String> = buildMap {
        val rows = listOf(
            "a" to "あ", "i" to "い", "u" to "う", "e" to "え", "o" to "お",
            "ka" to "か", "ki" to "き", "ku" to "く", "ke" to "け", "ko" to "こ",
            "sa" to "さ", "shi" to "し", "si" to "し", "su" to "す", "se" to "せ", "so" to "そ",
            "ta" to "た", "chi" to "ち", "ti" to "ち", "tsu" to "つ", "tu" to "つ", "te" to "て", "to" to "と",
            "na" to "な", "ni" to "に", "nu" to "ぬ", "ne" to "ね", "no" to "の",
            "ha" to "は", "hi" to "ひ", "fu" to "ふ", "hu" to "ふ", "he" to "へ", "ho" to "ほ",
            "ma" to "ま", "mi" to "み", "mu" to "む", "me" to "め", "mo" to "も",
            "ya" to "や", "yu" to "ゆ", "yo" to "よ", "ye" to "いぇ",
            "ra" to "ら", "ri" to "り", "ru" to "る", "re" to "れ", "ro" to "ろ",
            "la" to "ら", "li" to "り", "lu" to "る", "le" to "れ", "lo" to "ろ",
            "wa" to "わ", "wi" to "うぃ", "we" to "うぇ", "wo" to "を", "wu" to "う",
            "ga" to "が", "gi" to "ぎ", "gu" to "ぐ", "ge" to "げ", "go" to "ご",
            "za" to "ざ", "ji" to "じ", "zi" to "じ", "zu" to "ず", "ze" to "ぜ", "zo" to "ぞ",
            "da" to "だ", "di" to "ぢ", "du" to "づ", "dzu" to "づ", "de" to "で", "do" to "ど",
            "ba" to "ば", "bi" to "び", "bu" to "ぶ", "be" to "べ", "bo" to "ぼ",
            "pa" to "ぱ", "pi" to "ぴ", "pu" to "ぷ", "pe" to "ぺ", "po" to "ぽ",
            "va" to "ゔぁ", "vi" to "ゔぃ", "vu" to "ゔ", "ve" to "ゔぇ", "vo" to "ゔぉ",
            "fa" to "ふぁ", "fi" to "ふぃ", "fe" to "ふぇ", "fo" to "ふぉ", "fyu" to "ふゅ",
            "ja" to "じゃ", "ju" to "じゅ", "jo" to "じょ", "je" to "じぇ",
            "jya" to "じゃ", "jyu" to "じゅ", "jyo" to "じょ", "zya" to "じゃ", "zyu" to "じゅ", "zyo" to "じょ",
            "sha" to "しゃ", "shu" to "しゅ", "sho" to "しょ", "she" to "しぇ", "sya" to "しゃ", "syu" to "しゅ", "syo" to "しょ",
            "cha" to "ちゃ", "chu" to "ちゅ", "cho" to "ちょ", "che" to "ちぇ", "tya" to "ちゃ", "tyu" to "ちゅ", "tyo" to "ちょ",
            "cya" to "ちゃ", "cyu" to "ちゅ", "cyo" to "ちょ",
            "dya" to "ぢゃ", "dyu" to "ぢゅ", "dyo" to "ぢょ",
            "thi" to "てぃ", "dhi" to "でぃ", "tsa" to "つぁ", "tse" to "つぇ", "tso" to "つぉ", "twu" to "とぅ", "dwu" to "どぅ",
            "xa" to "ぁ", "xi" to "ぃ", "xu" to "ぅ", "xe" to "ぇ", "xo" to "ぉ", "xya" to "ゃ", "xyu" to "ゅ", "xyo" to "ょ",
            "xtu" to "っ", "xtsu" to "っ", "ltu" to "っ", "xwa" to "ゎ", "xka" to "ゕ", "xke" to "ゖ",
            "n'" to "ん", "-" to "ー",
        )
        rows.forEach { (k, v) -> put(k, v) }
        // consonant + y + vowel
        val yo = mapOf(
            "k" to "き", "g" to "ぎ", "n" to "に", "h" to "ひ", "b" to "び", "p" to "ぴ", "m" to "み", "r" to "り", "l" to "り"
        )
        for ((c, i) in yo) {
            put("${c}ya", i + "ゃ"); put("${c}yu", i + "ゅ"); put("${c}yo", i + "ょ"); put("${c}ye", i + "ぇ")
        }
    }
    private val MACRON = mapOf('ā' to "aa", 'ī' to "ii", 'ū' to "uu", 'ē' to "ee", 'ō' to "ou", 'â' to "aa", 'î' to "ii", 'û' to "uu", 'ê' to "ee", 'ô' to "ou")

    /**
     * Converts romaji to hiragana. Returns null if the text cannot be fully converted
     * (i.e. it is probably English).
     */
    fun romajiToHiragana(input: String): String? {
        var s = input.lowercase()
        if (s.any { it in MACRON }) s = s.map { MACRON[it] ?: it.toString() }.joinToString("")
        s = s.replace(" ", "")
        if (s.isEmpty()) return null
        val out = StringBuilder()
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (isKana(c) || c == 'ー' || c == '*' || c == '?') { out.append(c); i++; continue }
            // sokuon: doubled consonant (not n)
            if (i + 1 < s.length && c == s[i + 1] && c in "bcdfghjklmpqrstvwxyz" && c != 'n') {
                out.append('っ'); i++; continue
            }
            if (c == 't' && i + 2 < s.length && s[i + 1] == 'c' && s[i + 2] == 'h') { out.append('っ'); i++; continue }
            if (c == 'n' && i + 1 < s.length && s[i + 1] == 'n') {
                out.append('ん'); i += if (i + 2 < s.length && s[i + 2] in "aiueoy") 1 else 2; continue
            }
            var matched = false
            for (len in 4 downTo 1) {
                if (i + len > s.length) continue
                val chunk = s.substring(i, i + len)
                val kana = ROMA[chunk] ?: continue
                out.append(kana); i += len; matched = true; break
            }
            if (matched) continue
            if (c == 'n' || c == 'm' && i + 1 < s.length && s[i + 1] in "bmp") { out.append('ん'); i++; continue }
            return null
        }
        return out.toString()
    }

    fun looksLikeRomaji(s: String): Boolean = s.isNotBlank() && s.all { it.isLetter() && it.code < 0x250 || it == ' ' || it == '\'' || it == '-' || it == '*' || it == '?' }

    // ---------------------------------------------------------------------------------------------
    // Kana -> romaji (display only)
    // ---------------------------------------------------------------------------------------------
    private val KANA_ROMA: Map<String, String> by lazy {
        val m = HashMap<String, String>()
        for ((k, v) in ROMA) {
            if (v.isEmpty() || k.length > 3 || k.startsWith("x") || k.startsWith("l") || k == "n'") continue
            val prefer = when (k) {
                "si", "ti", "tu", "hu", "zi", "di", "du", "sya", "syu", "syo", "tya", "tyu", "tyo", "zya", "zyu", "zyo",
                "jya", "jyu", "jyo", "cya", "cyu", "cyo", "dzu", "wu" -> false
                else -> true
            }
            if (prefer || v !in m) {
                if (!m.containsKey(v) || prefer && m[v]!!.length >= k.length) m[v] = k
            }
        }
        m["ん"] = "n"; m["を"] = "o"; m["ー"] = "-"
        m
    }

    fun toRomaji(kana: String): String {
        val s = toHiragana(kana)
        val sb = StringBuilder()
        var i = 0
        var geminate = false
        while (i < s.length) {
            if (s[i] == 'っ') { geminate = true; i++; continue }
            var piece: String? = null
            if (i + 1 < s.length) piece = KANA_ROMA[s.substring(i, i + 2)]?.also { i += 2 }
            if (piece == null) { piece = KANA_ROMA[s.substring(i, i + 1)] ?: s.substring(i, i + 1); i++ }
            if (geminate) { if (piece.startsWith("ch")) sb.append('t') else if (piece.isNotEmpty() && piece[0].isLetter()) sb.append(piece[0]); geminate = false }
            if (piece == "-" && sb.isNotEmpty()) { sb.append(sb.last()); continue }
            if (sb.endsWith("n") && piece.isNotEmpty() && piece[0] in "aiueoy") sb.append('\'')
            sb.append(piece)
        }
        return sb.toString()
    }
}
