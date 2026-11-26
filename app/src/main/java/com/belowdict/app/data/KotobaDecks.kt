package com.belowdict.app.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.belowdict.app.App
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** A KotobaWeb custom deck the user has added in Settings. */
data class KotobaDeck(val id: String, val name: String, val shortName: String, val secret: String = "")

/** A card to add: question = written word, answers = readings, comment = meaning. */
data class DeckCard(val question: String, val answers: List<String>, val comment: String)

/**
 * Adds and removes cards in the user's KotobaWeb custom decks (https://kotobaweb.com/dashboard/decks).
 *
 * KotobaWeb has no API keys: every request needs the browser session cookie that is set after
 * signing in with Discord (see KotobaLoginActivity). There is no per-card endpoint, so:
 *  - adding = PATCH /api/decks/:id with { appendCards: true, cards: [card] }
 *  - removing = GET the deck, then PATCH it with the full card list minus that card.
 * The deck's other fields (name, shortName, …) are sent back unchanged, because PATCH overwrites them.
 */
object KotobaDecks {
    const val BASE = "https://kotobaweb.com"
    private val ID_RE = Regex("[0-9a-f]{24}")

    /** Questions in each deck, as of the last fetch (deck id -> questions, fetch time). */
    private val cache = HashMap<String, Pair<Set<String>, Long>>()
    private const val CACHE_MS = 90_000L
    private val lock = Mutex()

    /** Bumped whenever the deck list changes, so Compose re-reads it. */
    var version by mutableStateOf(0); private set

    class KotobaException(msg: String) : Exception(msg)

    // ---------------------------------------------------------------------------------------
    // Saved deck list
    // ---------------------------------------------------------------------------------------
    fun decks(): List<KotobaDeck> {
        val a = runCatching { JSONArray(App.settings.kotobaDecks) }.getOrDefault(JSONArray())
        return List(a.length()) { a.getJSONObject(it) }.map {
            KotobaDeck(it.getString("id"), it.optString("name"), it.optString("shortName"), it.optString("secret"))
        }
    }

    private fun save(list: List<KotobaDeck>) {
        val a = JSONArray()
        for (d in list) a.put(JSONObject().put("id", d.id).put("name", d.name).put("shortName", d.shortName).put("secret", d.secret))
        App.settings.kotobaDecks = a.toString()
        val active = App.settings.kotobaActiveDeck
        if (list.none { it.id == active }) App.settings.kotobaActiveDeck = list.firstOrNull()?.id ?: ""
        version++
    }

    fun activeDeck(): KotobaDeck? = decks().let { l -> l.firstOrNull { it.id == App.settings.kotobaActiveDeck } ?: l.firstOrNull() }

    fun setActive(id: String) { App.settings.kotobaActiveDeck = id; version++ }

    fun remove(id: String) { save(decks().filter { it.id != id }); cache.remove(id) }

    fun isSignedIn() = App.settings.kotobaCookie.isNotBlank()

    fun signOut() { App.settings.kotobaCookie = ""; cache.clear(); version++ }

    /** Accepts a deck edit link (…/dashboard/decks/<id>?secret=…) or a bare deck id. */
    fun parseLink(text: String): Pair<String, String>? {
        val t = text.trim()
        val id = ID_RE.find(t)?.value ?: return null
        val secret = Regex("[?&]secret=([^&#\\s]+)").find(t)?.groupValues?.get(1) ?: ""
        return id to secret
    }

    /** Looks the deck up on KotobaWeb (checks that it exists and we can edit it), then saves it. */
    suspend fun addByLink(text: String): KotobaDeck {
        val (id, secret) = parseLink(text) ?: throw KotobaException("Not a deck link or id")
        val (deck, perm) = fetchDeck(id, secret)
        if (perm != null && perm != "owner" && perm != "readwrite") throw KotobaException("You don't have edit access to this deck")
        return addDeck(KotobaDeck(id, deck.optString("name"), deck.optString("shortName"), secret))
    }

    fun addDeck(d: KotobaDeck): KotobaDeck {
        val list = decks().filter { it.id != d.id } + d
        save(list)
        if (App.settings.kotobaActiveDeck.isBlank()) setActive(d.id)
        return d
    }

    // ---------------------------------------------------------------------------------------
    // Network
    // ---------------------------------------------------------------------------------------
    private suspend fun request(method: String, path: String, body: JSONObject? = null, secret: String = ""): Pair<String, HttpURLConnection> =
        withContext(Dispatchers.IO) {
            val cookie = App.settings.kotobaCookie
            if (cookie.isBlank()) throw KotobaException("Sign in to KotobaWeb in Settings → Kotoba")
            val c = URL(BASE + path).openConnection() as HttpURLConnection
            c.requestMethod = method // Android's HttpURLConnection (OkHttp-based) supports PATCH
            c.connectTimeout = 15_000; c.readTimeout = 20_000
            c.setRequestProperty("Cookie", cookie)
            c.setRequestProperty("Accept", "application/json")
            if (secret.isNotBlank()) c.setRequestProperty("Deck-Permissions-Secret", secret)
            if (body != null) {
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                c.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            }
            val code = c.responseCode
            val text = (if (code >= 400) c.errorStream else c.inputStream)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            when {
                code == 401 -> { App.settings.kotobaCookie = ""; version++; throw KotobaException("KotobaWeb sign-in expired. Sign in again in Settings") }
                code == 403 -> throw KotobaException("No permission to edit this deck")
                code == 404 -> throw KotobaException("Deck not found")
                code == 400 -> throw KotobaException(runCatching { JSONObject(text).optString("rejectionReason") }.getOrNull()?.takeIf { it.isNotBlank() } ?: "KotobaWeb rejected the change")
                code >= 400 -> throw KotobaException("KotobaWeb error $code")
            }
            text to c
        }

    /** Returns the deck JSON and the caller's permission ("owner" | "readwrite" | "readonly" | null). */
    suspend fun fetchDeck(id: String, secret: String = ""): Pair<JSONObject, String?> {
        val (text, c) = request("GET", "/api/decks/$id", secret = secret)
        val deck = JSONObject(text)
        val perm = c.getHeaderField("Deck-Permissions")?.lowercase()
        remember(id, deck)
        return deck to perm
    }

    /** The user's own decks on KotobaWeb (no cards). */
    suspend fun fetchMyDecks(): List<KotobaDeck> {
        val (text, _) = request("GET", "/api/users/me/decks")
        val a = JSONArray(text)
        return List(a.length()) { a.getJSONObject(it) }.map {
            KotobaDeck(it.getString("_id"), it.optString("name"), it.optString("shortName"), it.optString("readWriteSecret"))
        }
    }

    private fun questionsOf(deck: JSONObject): Set<String> {
        val cards = deck.optJSONArray("cards") ?: return emptySet()
        val out = HashSet<String>()
        for (i in 0 until cards.length()) cards.optJSONObject(i)?.optString("question")?.trim()?.let { if (it.isNotEmpty()) out.add(it) }
        return out
    }

    /** Bumped whenever a deck's cached card list changes, so open buttons re-check themselves. */
    var cacheVersion by mutableStateOf(0); private set

    private fun setCache(id: String, questions: Set<String>) {
        val old = cache[id]?.first
        cache[id] = questions to System.currentTimeMillis()
        if (old != questions) cacheVersion++
    }

    private fun remember(id: String, deck: JSONObject) = setCache(id, questionsOf(deck))

    /** Card for a dictionary entry: question = written form, answers = readings, comment = meaning. */
    fun cardFor(e: Entry): DeckCard {
        val readings = if (e.hasKanji) listOf(e.reading) + e.readings.filter { !it.noKanji && "sk" !in it.info }.map { it.text } else listOf(e.reading)
        val comment = e.senses.take(3).joinToString("; ") { it.glosses.take(3).joinToString(", ") }
        return DeckCard(e.word, readings, comment)
    }

    /**
     * Adds the card, or removes it if it's already in the deck. Returns true if the word is now in
     * the deck. The word is also put in the search history (History tab).
     */
    suspend fun toggle(d: KotobaDeck, card: DeckCard, currentlyIn: Boolean): Boolean {
        if (currentlyIn) removeCard(d, card.question) else addCard(d, card)
        if (App.settings.historyEnabled) App.history.add(card.question, App.settings.historyMax)
        return !currentlyIn
    }

    /** Whether the word is a question in the deck. Uses the cache unless it is stale or [fresh]. */
    suspend fun contains(d: KotobaDeck, question: String, fresh: Boolean = false): Boolean = lock.withLock {
        val c = cache[d.id]
        if (!fresh && c != null && System.currentTimeMillis() - c.second < CACHE_MS) return question in c.first
        fetchDeck(d.id, d.secret)
        question in (cache[d.id]?.first ?: emptySet())
    }

    /** The fields PATCH needs besides cards (it overwrites the deck's metadata with whatever is sent). */
    private fun meta(deck: JSONObject): JSONObject = JSONObject().apply {
        put("name", deck.optString("name"))
        put("shortName", deck.optString("shortName"))
        put("description", deck.optString("description"))
        put("public", deck.optBoolean("public"))
        put("hidden", deck.optBoolean("hidden"))
        put("restrictToServers", deck.optJSONArray("restrictToServers") ?: JSONArray())
    }

    fun cardJson(card: DeckCard): JSONObject {
        val q = card.question.trim()
        // IMAGE (the bot draws the text) allows up to 20 characters; TEXT allows 400
        val strategy = if (q.length <= 20) "IMAGE" else "TEXT"
        // answers: max 200 characters in total
        val answers = JSONArray()
        var total = 0
        for (a in card.answers.map { it.trim() }.filter { it.isNotEmpty() }.distinct()) {
            if (total + a.length > 200) break
            answers.put(a); total += a.length
        }
        return JSONObject()
            .put("question", q.take(400))
            .put("answers", answers)
            .put("comment", card.comment.take(600))
            .put("instructions", "")
            .put("questionCreationStrategy", strategy)
    }

    /** Adds the card to the deck (no-op if a card with that question is already there). */
    suspend fun addCard(d: KotobaDeck, card: DeckCard) = lock.withLock {
        val (deck, _) = fetchDeck(d.id, d.secret)
        if (card.question.trim() in questionsOf(deck)) return@withLock
        val body = meta(deck).put("appendCards", true).put("cards", JSONArray().put(cardJson(card)))
        request("PATCH", "/api/decks/${d.id}", body, d.secret)
        setCache(d.id, questionsOf(deck) + card.question.trim())
    }

    /** Removes every card whose question is [question]. */
    suspend fun removeCard(d: KotobaDeck, question: String) = lock.withLock {
        val (deck, _) = fetchDeck(d.id, d.secret)
        val q = question.trim()
        val cards = deck.optJSONArray("cards") ?: JSONArray()
        val kept = JSONArray()
        var removed = 0
        for (i in 0 until cards.length()) {
            val c = cards.optJSONObject(i) ?: continue // empty rows
            if (c.optString("question").trim() == q) removed++ else kept.put(c)
        }
        if (removed == 0) return@withLock
        if (kept.length() == 0) throw KotobaException("A Kotoba deck needs at least one card, so the last card can't be deleted")
        request("PATCH", "/api/decks/${d.id}", meta(deck).put("cards", kept), d.secret)
        setCache(d.id, questionsOf(deck) - q)
    }
}
