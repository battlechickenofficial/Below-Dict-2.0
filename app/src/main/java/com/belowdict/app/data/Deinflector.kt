package com.belowdict.app.data

/**
 * Turns conjugated Japanese (食べなかった, 行きます, 高くない, 勉強させられた …) back into dictionary
 * forms, like Jisho does when you search an inflected word. Rules are generated from the godan /
 * ichidan / irregular / i-adjective conjugation tables and chained (e.g. causative -> passive -> past).
 */
object Deinflector {
    const val V1 = 1
    const val V5 = 2
    const val VS = 4
    const val VK = 8
    const val ADJ_I = 16
    const val ANY_VERB = V1 or V5 or VS or VK

    /** [inType] = word type the inflected text must currently have (0 = terminal form, accepts anything) */
    data class Rule(val from: String, val to: String, val inType: Int, val outType: Int, val name: String)

    data class Result(val term: String, val type: Int, val reasons: List<String>)

    private val rules: List<Rule> by lazy { build() }
    private val byLast: Map<Char, List<Rule>> by lazy { rules.filter { it.from.isNotEmpty() }.groupBy { it.from.last() } }

    private fun build(): List<Rule> {
        val r = ArrayList<Rule>()
        fun add(from: String, to: String, inType: Int, outType: Int, name: String) = r.add(Rule(from, to, inType, outType, name))

        // ---- godan: u-ending -> (a, i, e, o, te, ta)
        data class G(val u: String, val a: String, val i: String, val e: String, val o: String, val te: String, val ta: String)
        val godan = listOf(
            G("う", "わ", "い", "え", "お", "って", "った"),
            G("く", "か", "き", "け", "こ", "いて", "いた"),
            G("ぐ", "が", "ぎ", "げ", "ご", "いで", "いだ"),
            G("す", "さ", "し", "せ", "そ", "して", "した"),
            G("つ", "た", "ち", "て", "と", "って", "った"),
            G("ぬ", "な", "に", "ね", "の", "んで", "んだ"),
            G("ぶ", "ば", "び", "べ", "ぼ", "んで", "んだ"),
            G("む", "ま", "み", "め", "も", "んで", "んだ"),
            G("る", "ら", "り", "れ", "ろ", "って", "った"),
        )
        val teAux = listOf("いる" to V1, "る" to V1, "しまう" to V5, "おく" to V5, "ある" to V5, "みる" to V1, "いく" to V5, "くる" to VK, "あげる" to V1, "くれる" to V1, "もらう" to V5)
        for (g in godan) {
            add(g.a + "ない", g.u, ADJ_I, V5, "negative")
            add(g.a + "ず", g.u, 0, V5, "-zu")
            add(g.a + "ずに", g.u, 0, V5, "-zu ni")
            add(g.a + "ぬ", g.u, 0, V5, "-nu")
            add(g.a + "ん", g.u, 0, V5, "negative (colloquial)")
            add(g.a + "れる", g.u, V1, V5, "passive")
            add(g.a + "せる", g.u, V1, V5, "causative")
            add(g.a + "す", g.u, V5, V5, "causative (short)")
            add(g.a + "される", g.u, V1, V5, "causative passive")
            add(g.i, g.u, 0, V5, "masu stem")
            add(g.i + "ます", g.u, 0, V5, "polite")
            add(g.i + "ません", g.u, 0, V5, "polite negative")
            add(g.i + "ました", g.u, 0, V5, "polite past")
            add(g.i + "ませんでした", g.u, 0, V5, "polite past negative")
            add(g.i + "ましょう", g.u, 0, V5, "polite volitional")
            add(g.i + "まして", g.u, 0, V5, "polite te")
            add(g.i + "たい", g.u, ADJ_I, V5, "want to")
            add(g.i + "たがる", g.u, V5, V5, "want to (3rd person)")
            add(g.i + "そう", g.u, 0, V5, "looks like")
            add(g.i + "ながら", g.u, 0, V5, "while")
            add(g.i + "なさい", g.u, 0, V5, "polite command")
            add(g.i + "すぎる", g.u, V1, V5, "too much")
            add(g.i + "やすい", g.u, ADJ_I, V5, "easy to")
            add(g.i + "にくい", g.u, ADJ_I, V5, "hard to")
            add(g.e, g.u, 0, V5, "imperative")
            add(g.e + "る", g.u, V1, V5, "potential")
            add(g.e + "ば", g.u, 0, V5, "conditional")
            add(g.o + "う", g.u, 0, V5, "volitional")
            add(g.te, g.u, 0, V5, "te")
            add(g.ta, g.u, 0, V5, "past")
            add(g.ta + "ら", g.u, 0, V5, "-tara")
            add(g.ta + "り", g.u, 0, V5, "-tari")
            for ((aux, t) in teAux) add(g.te + aux, g.u, t, V5, "te + $aux")
            add(g.te.dropLast(1) + (if (g.te.endsWith("で")) "じゃう" else "ちゃう"), g.u, V5, V5, "-chau")
            add(g.te.dropLast(1) + (if (g.te.endsWith("で")) "どく" else "とく"), g.u, V5, V5, "-toku")
            add(g.te + "ください", g.u, 0, V5, "please")
        }
        // 行く special te / ta
        for (base in listOf("いく", "行く")) {
            val st = base.dropLast(1)
            add(st + "って", base, 0, V5, "te"); add(st + "った", base, 0, V5, "past")
            add(st + "ったら", base, 0, V5, "-tara"); add(st + "ったり", base, 0, V5, "-tari")
            for ((aux, t) in teAux) add(st + "って" + aux, base, t, V5, "te + $aux")
            add(st + "っちゃう", base, V5, V5, "-chau")
        }
        // ---- ichidan (stem + る)
        fun ichidan(suffix: String, inType: Int, name: String) = add(suffix, "る", inType, V1, name)
        ichidan("ない", ADJ_I, "negative"); ichidan("ず", 0, "-zu"); ichidan("ずに", 0, "-zu ni"); ichidan("ぬ", 0, "-nu"); ichidan("ん", 0, "negative (colloquial)")
        ichidan("られる", V1, "passive/potential"); ichidan("れる", V1, "potential (ra-nuki)"); ichidan("させる", V1, "causative"); ichidan("さす", V5, "causative (short)")
        ichidan("させられる", V1, "causative passive")
        ichidan("", 0, "masu stem")
        ichidan("ます", 0, "polite"); ichidan("ません", 0, "polite negative"); ichidan("ました", 0, "polite past"); ichidan("ませんでした", 0, "polite past negative")
        ichidan("ましょう", 0, "polite volitional"); ichidan("まして", 0, "polite te")
        ichidan("たい", ADJ_I, "want to"); ichidan("たがる", V5, "want to (3rd person)"); ichidan("そう", 0, "looks like"); ichidan("ながら", 0, "while"); ichidan("なさい", 0, "polite command")
        ichidan("すぎる", V1, "too much"); ichidan("やすい", ADJ_I, "easy to"); ichidan("にくい", ADJ_I, "hard to")
        ichidan("ろ", 0, "imperative"); ichidan("よ", 0, "imperative")
        ichidan("れば", 0, "conditional"); ichidan("よう", 0, "volitional")
        ichidan("て", 0, "te"); ichidan("た", 0, "past"); ichidan("たら", 0, "-tara"); ichidan("たり", 0, "-tari")
        for ((aux, t) in teAux) ichidan("て$aux", t, "te + $aux")
        ichidan("ちゃう", V5, "-chau"); ichidan("とく", V5, "-toku"); ichidan("てください", 0, "please")

        // ---- suru
        fun suru(from: String, inType: Int, name: String) = add(from, "する", inType, VS, name)
        suru("しない", ADJ_I, "negative"); suru("せず", 0, "-zu"); suru("せずに", 0, "-zu ni"); suru("せん", 0, "negative (colloquial)")
        suru("される", V1, "passive"); suru("させる", V1, "causative"); suru("させられる", V1, "causative passive"); suru("できる", V1, "potential")
        suru("し", 0, "masu stem"); suru("します", 0, "polite"); suru("しません", 0, "polite negative"); suru("しました", 0, "polite past")
        suru("しませんでした", 0, "polite past negative"); suru("しましょう", 0, "polite volitional"); suru("しまして", 0, "polite te")
        suru("したい", ADJ_I, "want to"); suru("しそう", 0, "looks like"); suru("しながら", 0, "while"); suru("しなさい", 0, "polite command")
        suru("しすぎる", V1, "too much")
        suru("しろ", 0, "imperative"); suru("せよ", 0, "imperative"); suru("すれば", 0, "conditional"); suru("しよう", 0, "volitional")
        suru("して", 0, "te"); suru("した", 0, "past"); suru("したら", 0, "-tara"); suru("したり", 0, "-tari")
        for ((aux, t) in teAux) suru("して$aux", t, "te + $aux")
        suru("しちゃう", V5, "-chau"); suru("しとく", V5, "-toku"); suru("してください", 0, "please")

        // ---- kuru (kana and 来)
        for ((k, ko, ki, ku) in listOf(listOf("くる", "こ", "き", "く"), listOf("来る", "来", "来", "来"))) {
            fun kuru(from: String, inType: Int, name: String) = add(from, k, inType, VK, name)
            kuru(ko + "ない", ADJ_I, "negative"); kuru(ko + "ず", 0, "-zu"); kuru(ko + "られる", V1, "passive/potential"); kuru(ko + "れる", V1, "potential")
            kuru(ko + "させる", V1, "causative"); kuru(ki + "ます", 0, "polite"); kuru(ki + "ません", 0, "polite negative"); kuru(ki + "ました", 0, "polite past")
            kuru(ki + "ませんでした", 0, "polite past negative"); kuru(ki + "ましょう", 0, "polite volitional"); kuru(ki + "たい", ADJ_I, "want to")
            kuru(ki + "て", 0, "te"); kuru(ki + "た", 0, "past"); kuru(ki + "たら", 0, "-tara"); kuru(ki + "たり", 0, "-tari"); kuru(ki + "そう", 0, "looks like")
            kuru(ko + "い", 0, "imperative"); kuru(ku + "れば", 0, "conditional"); kuru(ko + "よう", 0, "volitional")
            for ((aux, t) in teAux) kuru(ki + "て" + aux, t, "te + $aux")
            kuru(ki + "ちゃう", V5, "-chau")
        }

        // ---- i-adjectives
        fun adj(from: String, inType: Int, name: String) = add(from, "い", inType, ADJ_I, name)
        adj("くない", ADJ_I, "negative"); adj("かった", 0, "past"); adj("くて", 0, "te"); adj("く", 0, "adverb"); adj("ければ", 0, "conditional")
        adj("かったら", 0, "-tara"); adj("かったり", 0, "-tari"); adj("さ", 0, "noun (-sa)"); adj("そう", 0, "looks like"); adj("すぎる", V1, "too much")
        adj("くなる", V5, "become"); adj("くする", VS, "make"); adj("かろう", 0, "volitional"); adj("き", 0, "classical attributive")
        adj("くありません", 0, "polite negative"); adj("くありませんでした", 0, "polite past negative"); adj("げ", 0, "-ge")
        // いい / よい
        add("よくない", "いい", ADJ_I, ADJ_I, "negative"); add("よかった", "いい", 0, ADJ_I, "past"); add("よくて", "いい", 0, ADJ_I, "te")
        add("よければ", "いい", 0, ADJ_I, "conditional"); add("よく", "いい", 0, ADJ_I, "adverb")

        // ---- generic polite/past on ない-type and ます-type intermediates
        add("なかった", "ない", 0, ADJ_I, "past")
        add("なくて", "ない", 0, ADJ_I, "te")
        add("なければ", "ない", 0, ADJ_I, "conditional")
        add("なきゃ", "ない", 0, ADJ_I, "must (colloquial)")
        add("なくちゃ", "ない", 0, ADJ_I, "must (colloquial)")
        add("ないで", "ない", 0, ADJ_I, "without")
        add("たかった", "たい", 0, ADJ_I, "past")
        add("たくない", "たい", ADJ_I, ADJ_I, "negative")
        add("たくて", "たい", 0, ADJ_I, "te")
        // contractions of ている
        add("てた", "てる", 0, V1, "past"); add("てない", "てる", ADJ_I, V1, "negative"); add("てます", "てる", 0, V1, "polite")
        add("でた", "でる", 0, V1, "past"); add("でない", "でる", ADJ_I, V1, "negative")
        add("ちゃった", "ちゃう", 0, V5, "past"); add("じゃった", "じゃう", 0, V5, "past")
        return r
    }

    /** All plausible dictionary forms for [word], including [word] itself. */
    fun deinflect(word: String): List<Result> {
        val results = ArrayList<Result>()
        val seen = HashMap<String, Int>()
        results.add(Result(word, 0, emptyList()))
        seen[word] = 0
        var i = 0
        while (i < results.size && results.size < 400) {
            val cur = results[i++]
            if (cur.reasons.size >= 7) continue
            val t = cur.term
            if (t.isEmpty()) continue
            val cands = byLast[t.last()].orEmpty() + ichidanStemRules(t)
            for (rule in cands) {
                if (rule.from.isNotEmpty() && !t.endsWith(rule.from)) continue
                if (cur.type != 0 && (rule.inType == 0 || cur.type and rule.inType == 0)) continue
                val base = t.substring(0, t.length - rule.from.length) + rule.to
                if (base.length <= rule.to.length && rule.from.isEmpty()) continue
                if (base.isEmpty() || base == t) continue
                val key = base + "#" + rule.outType
                if (seen.containsKey(key)) continue
                seen[key] = 1
                results.add(Result(base, rule.outType, cur.reasons + rule.name))
            }
        }
        return results
    }

    // the ichidan masu-stem rule has an empty "from" and is not reachable via byLast
    private val stemRule by lazy { rules.filter { it.from.isEmpty() } }
    private fun ichidanStemRules(t: String): List<Rule> = if (t.length >= 2) stemRule else emptyList()

    /** Does a JMdict part-of-speech list satisfy the word type produced by deinflection? */
    fun posMatches(type: Int, pos: Collection<String>): Boolean {
        if (type == 0) return true
        for (p in pos) {
            if (type and V1 != 0 && (p == "v1" || p == "v1-s")) return true
            if (type and V5 != 0 && p.startsWith("v5")) return true
            if (type and VS != 0 && (p.startsWith("vs") || p == "vz")) return true
            if (type and VK != 0 && p == "vk") return true
            if (type and ADJ_I != 0 && (p == "adj-i" || p == "adj-ix")) return true
        }
        return false
    }
}
