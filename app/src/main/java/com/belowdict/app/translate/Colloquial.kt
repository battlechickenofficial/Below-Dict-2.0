package com.belowdict.app.translate

/**
 * Rewrites common casual / slangy game-dialogue forms into standard Japanese before machine
 * translation. Offline translation models are trained mostly on standard text and get
 * badly confused by っス, ねぇ, すげー etc.
 */
object Colloquial {
    // longest patterns first; applied in order
    private val RULES: List<Pair<Regex, String>> = listOf(
        // っス / っす  (polite-casual です, typical for kouhai characters)
        "っス(か|よ|ね|けど|から)?" to "です$1",
        "っす(か|よ|ね|けど|から)?" to "です$1",
        "っしょ" to "でしょう",
        // ねぇ / ねえ / ねー after a verb/adjective/じゃ  = ない
        "じゃね[ぇえー](?![ぇえー])" to "じゃない",
        "(?<=[らりるれろわいかきくけこさしすせそたちつてとなにぬねのまみむめもがぎぐげごだでばびぶべぼん])ね[ぇえ](?=[なよかしぞっ。、！？!?…]|$)" to "ない",
        "んね[ぇえー]" to "らない",
        "(?<=[^\\sぁ-ゖ])ね[ぇえ](な|よ|か)" to "ない$1",
        // dropped が before ない after a katakana noun (デリカシーない → デリカシーがない); katakana words aren't verbs
        "(?<=[ァ-ヺー])ない" to "がない",
        // adjective -ai -> -ee slang
        "すげ[ぇえー]" to "すごい", "やべ[ぇえー]" to "やばい", "うめ[ぇえー]" to "うまい", "うぜ[ぇえー]" to "うざい",
        "いて[ぇえー]" to "いたい", "うるせ[ぇえー]" to "うるさい", "つえ[ぇえー]" to "つよい", "こえ[ぇえー]" to "こわい",
        "でけ[ぇえー]" to "でかい", "ちげ[ぇえー]" to "ちがう", "しらね[ぇえー]" to "しらない", "知らね[ぇえー]" to "知らない",
        "わかんね[ぇえー]" to "わからない", "分かんね[ぇえー]" to "分からない", "つまんね[ぇえー]" to "つまらない",
        "たりね[ぇえー]" to "たりない", "足りね[ぇえー]" to "足りない",
        // contractions
        "っつーか|っていうか|ってか" to "というか",
        "ちゃって" to "てしまって", "ちゃった" to "てしまった", "じゃった" to "でしまった",
        "てる(?=[よねなのかし。、！？!?]|$)" to "ている", "てた(?=[よねなのかし。、！？!?]|$)" to "ていた",
        "なきゃ" to "なければ", "なくちゃ" to "なくては",
        "じゃん" to "じゃないか",
        "んだよ" to "のだよ", "んだ(?=[。、！？!?]|$)" to "のだ",
        // stretched vowels / small kana used for emphasis (ねぇな -> ねえな handled above; そーだ -> そうだ)
        "そー" to "そう", "どー" to "どう", "こー" to "こう",
        "～|〜" to "ー",
    ).map { (p, r) -> Regex(p) to r }

    fun normalize(text: String): String {
        var s = text
        for ((re, rep) in RULES) s = re.replace(s, rep)
        return s
    }
}
