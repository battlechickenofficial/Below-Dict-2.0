package com.belowdict.app.reader

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshotFlow
import com.belowdict.app.App
import com.belowdict.app.OverlayState
import com.belowdict.app.Tab
import com.belowdict.app.data.DeckCard
import com.belowdict.app.data.Kana
import com.belowdict.app.data.KotobaDecks
import com.belowdict.app.overlay.OverlayService
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.japanese.JapaneseTextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.math.hypot

/**
 * Reads text from either screen of the device:
 *  - screenshots a display (AccessibilityService.takeScreenshot) and runs on-device Japanese OCR
 *    (ML Kit, bundled model) and/or collects real UI text from the accessibility tree;
 *  - while the Screen tab is selected, puts a transparent tap layer over the top screen (and the
 *    bottom screen when the app is hidden in overlay mode). Tapping a word copies it to the clipboard.
 * Nothing is sent off the device.
 */
class ScreenTextService : AccessibilityService() {

    companion object {
        @Volatile var instance: ScreenTextService? = null
        val connected = mutableStateOf(false)

        fun isEnabled(ctx: Context): Boolean {
            val s = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
            return s.split(':').any { it.contains(ctx.packageName + "/") && it.contains("ScreenTextService") }
        }
    }

    private val recognizer by lazy { TextRecognition.getClient(JapaneseTextRecognizerOptions.Builder().build()) }
    private val layers = HashMap<Int, Pair<WindowManager, View>>()
    private val layerParams = HashMap<Int, WindowManager.LayoutParams>()
    private var popup: Pair<WindowManager, View>? = null
    private var watchJob: Job? = null
    private var popupJob: Job? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        connected.value = true
        watchJob = App.scope.launch {
            snapshotFlow {
                listOf(App.tab == Tab.READER, App.settings.tapToCopy, App.overlay, App.activityVisible, App.homeDisplayId,
                    App.settings.topDisplayId, App.settings.tapOnBottomInOverlay)
            }.collectLatest { updateLayers() }
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    override fun onDestroy() {
        watchJob?.cancel()
        removeAllLayers()
        hidePopup()
        instance = null
        connected.value = false
        super.onDestroy()
    }

    // ------------------------------------------------------------------------------------------
    // Reading text
    // ------------------------------------------------------------------------------------------
    suspend fun screenshot(displayId: Int): Bitmap? = suspendCancellableCoroutine { cont ->
        try {
            takeScreenshot(displayId, mainExecutor, object : TakeScreenshotCallback {
                override fun onSuccess(r: ScreenshotResult) {
                    val hw = Bitmap.wrapHardwareBuffer(r.hardwareBuffer, r.colorSpace)
                    val sw = hw?.copy(Bitmap.Config.ARGB_8888, false)
                    hw?.recycle()
                    r.hardwareBuffer.close()
                    if (cont.isActive) cont.resume(sw)
                }
                override fun onFailure(errorCode: Int) { if (cont.isActive) cont.resume(null) }
            })
        } catch (t: Throwable) { if (cont.isActive) cont.resume(null) }
    }

    /**
     * Screenshot + OCR, arranged into paragraphs in reading order (vertical columns right→left,
     * wrapped lines joined). Vertical text is re-read as horizontal rows when enabled. If [near]
     * is given, only the paragraph nearest to that point is re-read (faster for taps).
     */
    suspend fun ocrLayout(displayId: Int, rereadVertical: Boolean = App.settings.readerVerticalReread, near: Pair<Float, Float>? = null): List<Para>? {
        var bmp = screenshot(displayId)
        if (bmp == null) { delay(350); bmp = screenshot(displayId) } // screenshots are rate limited
        bmp ?: return null
        try {
            val t = recognizer.process(InputImage.fromBitmap(bmp, 0)).await()
            val raw = ArrayList<RawLine>()
            for (b in t.textBlocks) for (line in b.lines) {
                val r = line.boundingBox ?: continue
                raw.add(RawLine(joinElements(line.elements.map { it.text }), Box(r.left.toFloat(), r.top.toFloat(), r.right.toFloat(), r.bottom.toFloat())))
            }
            var paras = OcrLayout.build(raw, App.settings.readerTextDirection)
            if (rereadVertical && paras.any { it.vertical }) {
                val target = if (near != null) OcrLayout.hit(paras, near.first, near.second)?.para?.takeIf { it.vertical }?.let { listOf(it) } else paras
                if (!target.isNullOrEmpty()) {
                    val redone = VerticalReread.reread(bmp, target, recognizer)
                    val map = target.zip(redone).toMap()
                    paras = OcrLayout.order(paras.map { map[it] ?: it })
                }
            }
            return paras
        } finally {
            bmp.recycle()
        }
    }

    /** Joins OCR elements; keeps a space only between Latin letters / digits (HP 100, Press A). */
    private fun joinElements(parts: List<String>): String {
        val sb = StringBuilder()
        for (p in parts) {
            if (sb.isNotEmpty() && p.isNotEmpty()) {
                val a = sb.last(); val b = p.first()
                if (a.code < 0x2000 && b.code < 0x2000 && a.isLetterOrDigit() && b.isLetterOrDigit()) sb.append(' ')
            }
            sb.append(p)
        }
        return sb.toString()
    }

    fun uiText(displayId: Int): String {
        val sb = StringBuilder()
        val windows = runCatching { windowsOnAllDisplays.get(displayId) }.getOrNull() ?: return ""
        val screen = android.graphics.Rect()
        getSystemService(DisplayManager::class.java).getDisplay(displayId)?.let { d ->
            val m = android.util.DisplayMetrics(); @Suppress("DEPRECATION") d.getRealMetrics(m); screen.set(0, 0, m.widthPixels, m.heightPixels)
        }
        for (w in windows) {
            // only the app on that screen: skip status bar / nav bar / our own overlays
            if (w.type != android.view.accessibility.AccessibilityWindowInfo.TYPE_APPLICATION) continue
            val root = w.root ?: continue
            if (root.packageName == packageName || root.packageName == "com.android.systemui") continue
            collect(root, sb, 0, screen)
        }
        return sb.toString().trim()
    }

    private fun collect(n: AccessibilityNodeInfo, sb: StringBuilder, depth: Int, screen: android.graphics.Rect) {
        if (depth > 40 || !n.isVisibleToUser) return
        val t = n.text?.toString()?.takeIf { it.isNotBlank() } ?: n.contentDescription?.toString()?.takeIf { it.isNotBlank() && Kana.hasJapanese(it) }
        if (t != null) {
            // only text that is fully on screen (not scrolled half off the top/bottom)
            val r = android.graphics.Rect(); n.getBoundsInScreen(r)
            if (screen.isEmpty || screen.contains(r)) sb.append(t.trim()).append('\n')
        }
        for (i in 0 until n.childCount) n.getChild(i)?.let { collect(it, sb, depth + 1, screen) }
    }

    /**
     * OCR text of exactly what is drawn on the screen, in reading order: horizontal text top→bottom,
     * vertical text in columns right→left. Lines that wrap are joined into one.
     */
    suspend fun ocrText(displayId: Int): String {
        val paras = ocrLayout(displayId) ?: return ""
        val japaneseOnly = App.settings.readerJapaneseOnly
        // skip clocks, URLs, HUD numbers … unless the user wants every line
        return OcrLayout.text(paras) { !japaneseOnly || Kana.hasJapanese(it) }.lines().joinToString("\n") { Kana.normalizeOcr(it) }
    }

    /**
     * Text currently visible on a display. "ocr" (default) reads the pixels, so it works for games,
     * video and images; "ui" uses the app's real text; "both" combines them.
     */
    suspend fun readDisplay(displayId: Int, source: String): String = when (source) {
        "ui" -> uiText(displayId)
        "both" -> {
            val o = ocrText(displayId)
            val u = uiText(displayId).lines().filter { line -> line.isNotBlank() && !o.contains(line.trim()) }.joinToString("\n")
            listOf(o, u).filter { it.isNotBlank() }.joinToString("\n")
        }
        else -> ocrText(displayId)
    }

    // ------------------------------------------------------------------------------------------
    // Tap-to-copy layers
    // ------------------------------------------------------------------------------------------
    private fun wantedDisplays(): Set<Int> {
        if (App.tab != Tab.READER || !App.settings.tapToCopy) return emptySet()
        val out = HashSet<Int>()
        val top = App.topDisplayId()
        if (top != App.homeDisplayId) out.add(top)
        // bottom screen only while the app itself is hidden in overlay mode
        if (App.settings.tapOnBottomInOverlay && App.overlay == OverlayState.COLLAPSED && !App.activityVisible) out.add(App.homeDisplayId)
        return out
    }

    private fun updateLayers() {
        val want = wantedDisplays()
        for (id in layers.keys.toList()) if (id !in want) removeLayer(id)
        for (id in want) if (id !in layers) addLayer(id)
    }

    private fun windowManagerFor(displayId: Int, type: Int): WindowManager? {
        val display = getSystemService(DisplayManager::class.java).getDisplay(displayId) ?: return null
        return if (displayId == android.view.Display.DEFAULT_DISPLAY && type == WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY) getSystemService(WindowManager::class.java)
        else createDisplayContext(display).createWindowContext(type, null).getSystemService(WindowManager::class.java)
    }

    private fun addWindow(displayId: Int, view: View, params: WindowManager.LayoutParams): WindowManager? {
        for (type in listOf(WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY)) {
            if (type == WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY && !Settings.canDrawOverlays(this)) continue
            try {
                val wm = windowManagerFor(displayId, type) ?: return null
                params.type = type
                wm.addView(view, params)
                return wm
            } catch (_: Throwable) { }
        }
        return null
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun addLayer(displayId: Int) {
        val v = FrameLayout(this)
        v.setBackgroundColor(Color.TRANSPARENT)
        val slop = ViewConfiguration.get(this).scaledTouchSlop
        var downX = 0f; var downY = 0f; var downT = 0L; var moved = false
        v.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { downX = e.rawX; downY = e.rawY; downT = e.eventTime; moved = false }
                MotionEvent.ACTION_MOVE -> if (hypot(e.rawX - downX, e.rawY - downY) > slop * 2) moved = true
                MotionEvent.ACTION_UP -> if (!moved && e.eventTime - downT < 600) onTap(displayId, e.rawX, e.rawY)
            }
            true
        }
        val p = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        )
        p.gravity = Gravity.TOP or Gravity.START
        p.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        val wm = addWindow(displayId, v, p) ?: return
        layers[displayId] = wm to v
        layerParams[displayId] = p
    }

    private fun removeLayer(id: Int) {
        layers.remove(id)?.let { (wm, v) -> runCatching { wm.removeViewImmediate(v) } }
        layerParams.remove(id)
    }

    private fun removeAllLayers() { for (id in layers.keys.toList()) removeLayer(id) }

    private fun setLayerTouchable(id: Int, touchable: Boolean) {
        val (wm, v) = layers[id] ?: return
        val p = layerParams[id] ?: return
        p.flags = if (touchable) p.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv() else p.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        runCatching { wm.updateViewLayout(v, p) }
    }

    private fun onTap(displayId: Int, x: Float, y: Float) {
        // the overlay bubble lives on the bottom screen: let it work while the tap layer is up
        if (displayId == App.homeDisplayId && OverlayService.instance?.bubbleContains(x, y) == true) {
            OverlayService.instance?.expand(); return
        }
        App.scope.launch {
            hidePopup()
            val paras = runCatching { ocrLayout(displayId, near = x to y) }.getOrNull()
            val hit = paras?.let { findWord(it, x, y) }
            if (hit == null) {
                showPopup(displayId, x, y, "?", "No text found here"); passThrough(displayId, x, y); return@launch
            }
            val (word, info, card) = hit
            App.copy(word)
            App.readerState.onCopied(word)
            if (App.settings.tapAddToSearch) App.setQueryText(word)
            if (App.settings.tapPopup) showPopup(displayId, x, y, word, info, card) else hidePopup()
            passThrough(displayId, x, y)
        }
    }

    private fun passThrough(displayId: Int, x: Float, y: Float) {
        if (!App.settings.tapPassThrough) return
        setLayerTouchable(displayId, false)
        val path = Path().apply { moveTo(x, y) }
        val g = GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path, 0, 40)).setDisplayId(displayId).build()
        val restore = { App.scope.launch { delay(60); setLayerTouchable(displayId, true) }; Unit }
        val ok = dispatchGesture(g, object : GestureResultCallback() {
            override fun onCompleted(gestureDescription: GestureDescription?) { restore() }
            override fun onCancelled(gestureDescription: GestureDescription?) { restore() }
        }, null)
        if (!ok) restore()
    }

    /**
     * Finds the OCR character under (x, y) and expands it to the longest dictionary word. The word
     * is looked up in the whole paragraph, so a word that wraps onto the next line (or the next
     * column to the left, for vertical text) is found in one piece.
     */
    private fun findWord(paras: List<Para>, x: Float, y: Float): Triple<String, String?, DeckCard?>? {
        val h = OcrLayout.hit(paras, x, y) ?: return null
        if (com.belowdict.app.BuildConfig.DEBUG) android.util.Log.d("BelowDictTap", "tap=($x,$y) dist=${h.dist} vertical=${h.para.vertical} idx=${h.charIdx} text=${h.para.text.replace("\n", "⏎")}")
        if (h.dist > 60) return null
        val lineText = h.para.text
        val charIdx = h.charIdx
        // "line" mode copies the whole sentence, including the parts wrapped onto other lines
        if (App.settings.tapCopyMode == "line") return Triple(h.para.runAt(charIdx), null, null)
        val d = App.dict
        val m = d?.wordAt(lineText, charIdx)
        if (m?.entry != null) {
            val e = m.entry
            val gloss = e.senses.take(2).joinToString("; ") { it.glosses.take(2).joinToString(", ") }
            // deck card uses the dictionary form (食べなかった → 食べる)
            return Triple(m.surface, "${e.word}【${e.reading}】\n$gloss", KotobaDecks.cardFor(e))
        }
        if (m?.name != null) {
            val n = m.name
            val trans = n.trans.take(2).joinToString("; ")
            return Triple(m.surface, "${m.surface}【${n.readings.take(2).joinToString("、")}】\n$trans", DeckCard(m.surface, n.readings.take(3), trans))
        }
        // fall back to the OCR element/char run of the same script
        val c = lineText.getOrNull(charIdx) ?: return null
        var s = charIdx; var e2 = charIdx + 1
        fun same(ch: Char) = Kana.isKanji(ch) == Kana.isKanji(c) && Kana.isKatakana(ch) == Kana.isKatakana(c) && !ch.isWhitespace()
        while (s > 0 && same(lineText[s - 1])) s--
        while (e2 < lineText.length && same(lineText[e2])) e2++
        return Triple(lineText.substring(s, e2), null, null)
    }

    // ------------------------------------------------------------------------------------------
    // Popup near the tap
    // ------------------------------------------------------------------------------------------
    private fun dp(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, resources.displayMetrics).toInt()

    private fun showPopup(displayId: Int, x: Float, y: Float, word: String, info: String?, card: DeckCard? = null) {
        hidePopup()
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12f), dp(8f), dp(12f), dp(8f))
            background = GradientDrawable().apply { cornerRadius = dp(10f).toFloat(); setColor(0xEE1E2328.toInt()); setStroke(dp(1.5f), 0xFF4FD1C5.toInt()) }
        }
        box.addView(TextView(this).apply { text = word; setTextColor(Color.WHITE); textSize = 22f })
        if (info != null) box.addView(TextView(this).apply { text = info; setTextColor(0xFFCFD8DC.toInt()); textSize = 14f; maxWidth = dp(320f) })
        if (word != "…" && word != "?") box.addView(TextView(this).apply { text = "📋 copied"; setTextColor(0xFF4FD1C5.toInt()); textSize = 11f })
        val deck = if (card != null && App.settings.tapDeckButton && KotobaDecks.isSignedIn()) KotobaDecks.activeDeck() else null
        if (deck != null && card != null) box.addView(deckButton(deck, card))
        val p = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            // with a deck button the popup takes touches (only inside its own box; taps elsewhere still reach the tap layer)
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                (if (deck != null) WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL else WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE),
            PixelFormat.TRANSLUCENT
        )
        p.gravity = Gravity.TOP or Gravity.START
        p.x = (x - dp(40f)).toInt().coerceAtLeast(0)
        p.y = (y + dp(28f)).toInt()
        val metrics = getSystemService(DisplayManager::class.java).getDisplay(displayId)?.let { d ->
            android.util.DisplayMetrics().also { @Suppress("DEPRECATION") d.getRealMetrics(it) }
        }
        val h = dp(if (deck != null) 165f else 120f) // the deck button makes the popup taller
        if (metrics != null && p.y > metrics.heightPixels - h) p.y = (y - h).toInt().coerceAtLeast(0)
        val wm = addWindow(displayId, box, p) ?: return
        popup = wm to box
        popupJob?.cancel()
        schedulePopupHide(if (word == "…") 8000 else if (deck != null) 6000 else 3500)
    }

    private fun schedulePopupHide(ms: Int) {
        popupJob?.cancel()
        popupJob = App.scope.launch { delay(ms.toLong()); hidePopup() }
    }

    /**
     * "＋ Add to <deck>" or "− Remove from <deck>", depending on whether the word is already in the
     * selected Kotoba deck. Starts as "…" while the deck is checked.
     */
    private fun deckButton(deck: com.belowdict.app.data.KotobaDeck, card: DeckCard): TextView {
        val accent = 0xFF4FD1C5.toInt()
        val danger = 0xFFE57373.toInt()
        val name = deck.name.ifBlank { deck.shortName }.let { if (it.length > 18) it.take(17) + "…" else it }
        var inDeck: Boolean? = null
        var busy = true
        val btn = TextView(this).apply {
            textSize = 14f
            setTextColor(Color.WHITE)
            setPadding(dp(10f), dp(6f), dp(10f), dp(6f))
            maxWidth = dp(320f)
            val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            lp.topMargin = dp(6f)
            layoutParams = lp
        }
        fun render(label: String? = null) {
            btn.text = label ?: when (inDeck) {
                true -> "−  Remove from $name"
                false -> "＋  Add to $name"
                null -> "…  $name"
            }
            val c = if (inDeck == true) danger else accent
            btn.background = GradientDrawable().apply { cornerRadius = dp(6f).toFloat(); setColor(if (busy) 0x33FFFFFF else (c and 0x00FFFFFF) or 0x55000000); setStroke(dp(1f), c) }
        }
        render()
        App.scope.launch {
            inDeck = runCatching { KotobaDecks.contains(deck, card.question) }.getOrElse { render("⚠ ${it.message}"); busy = false; return@launch }
            busy = false; render()
        }
        btn.setOnClickListener {
            val state = inDeck ?: return@setOnClickListener
            if (busy) return@setOnClickListener
            busy = true; render(if (state) "…  Removing" else "…  Adding")
            popupJob?.cancel() // keep the popup up while saving
            App.scope.launch {
                val r = runCatching { KotobaDecks.toggle(deck, card, state) }
                busy = false
                r.onSuccess { inDeck = !state; render(if (state) "✓  Removed from $name" else "✓  Added to $name") }
                    .onFailure { render("⚠ ${it.message ?: "Couldn't reach KotobaWeb"}") }
                schedulePopupHide(if (r.isSuccess) 1500 else 4000)
            }
        }
        return btn
    }

    private fun hidePopup() {
        popup?.let { (wm, v) -> runCatching { wm.removeViewImmediate(v) } }
        popup = null
    }
}
