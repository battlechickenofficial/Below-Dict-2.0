package com.belowdict.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchLogicTest {

    @Test
    fun romajiToHiragana() {
        assertEquals("たべる", Kana.romajiToHiragana("taberu"))
        assertEquals("こんにちは", Kana.romajiToHiragana("konnichiha"))
        assertEquals("しんぶん", Kana.romajiToHiragana("shinbun"))
        assertEquals("しんぶん", Kana.romajiToHiragana("simbun"))
        assertEquals("がっこう", Kana.romajiToHiragana("gakkou"))
        assertEquals("がっこう", Kana.romajiToHiragana("gakkō"))
        assertEquals("きょうと", Kana.romajiToHiragana("kyouto"))
        assertEquals("まっちゃ", Kana.romajiToHiragana("matcha"))
        assertEquals("じゃあ", Kana.romajiToHiragana("jaa"))
        assertEquals("ふじさん", Kana.romajiToHiragana("fujisan"))
        assertEquals("きんえん", Kana.romajiToHiragana("kin'en"))
        assertEquals("たべ*", Kana.romajiToHiragana("tabe*"))
        assertNull(Kana.romajiToHiragana("xyzzy"))
        assertNull(Kana.romajiToHiragana("street"))
    }

    @Test
    fun kanaToRomaji() {
        assertEquals("taberu", Kana.toRomaji("たべる"))
        assertEquals("gakkou", Kana.toRomaji("がっこう"))
        assertEquals("shinbun", Kana.toRomaji("しんぶん"))
        assertEquals("kin'en", Kana.toRomaji("きんえん"))
        assertEquals("koohii", Kana.toRomaji("コーヒー"))
        assertEquals("matcha", Kana.toRomaji("まっちゃ"))
    }

    private fun assertDeinflects(inflected: String, base: String, type: Int) {
        val r = Deinflector.deinflect(inflected)
        assertTrue("$inflected should deinflect to $base, got ${r.map { it.term }}", r.any { it.term == base && it.type and type != 0 })
    }

    @Test
    fun deinflection() {
        assertDeinflects("食べなかった", "食べる", Deinflector.V1)
        assertDeinflects("食べます", "食べる", Deinflector.V1)
        assertDeinflects("食べられない", "食べる", Deinflector.V1)
        assertDeinflects("食べさせられた", "食べる", Deinflector.V1)
        assertDeinflects("食べている", "食べる", Deinflector.V1)
        assertDeinflects("食べてた", "食べる", Deinflector.V1)
        assertDeinflects("書いた", "書く", Deinflector.V5)
        assertDeinflects("泳いで", "泳ぐ", Deinflector.V5)
        assertDeinflects("話しましょう", "話す", Deinflector.V5)
        assertDeinflects("待たない", "待つ", Deinflector.V5)
        assertDeinflects("死んだ", "死ぬ", Deinflector.V5)
        assertDeinflects("遊べる", "遊ぶ", Deinflector.V5)
        assertDeinflects("読まれた", "読む", Deinflector.V5)
        assertDeinflects("帰ろう", "帰る", Deinflector.V5)
        assertDeinflects("買えば", "買う", Deinflector.V5)
        assertDeinflects("行って", "行く", Deinflector.V5)
        assertDeinflects("行っちゃった", "行く", Deinflector.V5)
        assertDeinflects("襲われて", "襲う", Deinflector.V5)
        assertDeinflects("困っている", "困る", Deinflector.V5)
        assertDeinflects("分からん", "分かる", Deinflector.V5)
        assertDeinflects("勉強した", "勉強する", Deinflector.VS)
        assertDeinflects("来なかった", "来る", Deinflector.VK)
        assertDeinflects("きました", "くる", Deinflector.VK)
        assertDeinflects("高くない", "高い", Deinflector.ADJ_I)
        assertDeinflects("高かった", "高い", Deinflector.ADJ_I)
        assertDeinflects("高くなかった", "高い", Deinflector.ADJ_I)
        assertDeinflects("よかった", "いい", Deinflector.ADJ_I)
        assertDeinflects("行きたかった", "行く", Deinflector.V5)
    }

    @Test
    fun posMatching() {
        assertTrue(Deinflector.posMatches(Deinflector.V1, listOf("v1", "vt")))
        assertTrue(Deinflector.posMatches(Deinflector.V5, listOf("v5k")))
        assertTrue(!Deinflector.posMatches(Deinflector.V5, listOf("n")))
        assertTrue(Deinflector.posMatches(Deinflector.ADJ_I, listOf("adj-i")))
    }
}
