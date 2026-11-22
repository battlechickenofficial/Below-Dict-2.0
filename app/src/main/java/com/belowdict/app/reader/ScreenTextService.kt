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
import com.belowdict.app.data.Kana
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

    suspend fun ocr(displayId: Int): Text? {
        var bmp = screenshot(displayId)
        if (bmp == null) { delay(350); bmp = screenshot(displayId) } // screenshots are rate limited
        bmp ?: return null
        return try { recognizer.process(InputImage.fromBitmap(bmp, 0)).await() } finally { bmp.recycle() }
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

    /** OCR text of exactly what is drawn on the screen, top-to-bottom. */
    suspend fun ocrText(displayId: Int): String {
        val t = ocr(displayId) ?: return ""
        val japaneseOnly = App.settings.readerJapaneseOnly
        return t.textBlocks.sortedWith(compareBy({ it.boundingBox?.top ?: 0 }, { it.boundingBox?.left ?: 0 }))
            .flatMap { b -> b.lines.map { Kana.normalizeOcr(it.text.trim()) } }
            // skip clocks, URLs, HUD numbers … unless the user wants every line
            .filter { it.isNotBlank() && (!japaneseOnly || Kana.hasJapanese(it)) }
            .joinToString("\n")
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
            val text = runCatching { ocr(displayId) }.getOrNull()
            val hit = text?.let { findWord(it, x, y) }
            if (hit == null) {
                showPopup(displayId, x, y, "?", "No text found here"); passThrough(displayId, x, y); return@launch
            }
            val (word, info) = hit
            App.copy(word)
            App.readerState.onCopied(word)
            if (App.settings.tapAddToSearch) App.setQueryText(word)
            if (App.settings.tapPopup) showPopup(displayId, x, y, word, info) else hidePopup()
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

    /** Finds the OCR character under (x, y) and expands it to the longest dictionary word. */
    private fun findWord(t: Text, x: Float, y: Float): Pair<String, String?>? {
        data class Sym(val s: String, val r: Rect)
        var bestLine: List<Sym>? = null
        var bestIdx = -1
        var bestDist = Float.MAX_VALUE
        for (b in t.textBlocks) for (line in b.lines) {
            // ML Kit's per-symbol boxes for Japanese are estimates that drift by up to half a character.
            // Japanese text is (near) monospaced, so split the line box by character width instead.
            val r = line.boundingBox ?: continue
            val chars = line.elements.joinToString("") { it.text }.codePoints().toArray().map { String(Character.toChars(it)) }
            if (chars.isEmpty()) continue
            fun weight(c: String): Float {
                val ch = c[0]
                // relative glyph widths; most game fonts draw kana a bit narrower than kanji
                return when {
                    ch.code < 0x2000 -> if (ch.isWhitespace()) 0.3f else 0.6f
                    ch in "っゃゅょッャュョぁぃぅぇぉァィゥェォ" -> 0.6f
                    ch in "。、・「」『』（）！？…ー" -> 0.7f
                    Kana.isHiragana(ch) -> 0.85f
                    Kana.isKatakana(ch) -> 0.8f
                    else -> 1f
                }
            }
            val total = chars.sumOf { weight(it).toDouble() }.toFloat()
            val vertical = r.height() > r.width() * 1.5f && chars.size > 1
            val syms = ArrayList<Sym>(chars.size)
            var acc = 0f
            for (c in chars) {
                val w = weight(c)
                val a = acc / total; val bnd = (acc + w) / total
                syms.add(
                    if (vertical) Sym(c, Rect(r.left, (r.top + r.height() * a).toInt(), r.right, (r.top + r.height() * bnd).toInt()))
                    else Sym(c, Rect((r.left + r.width() * a).toInt(), r.top, (r.left + r.width() * bnd).toInt(), r.bottom))
                )
                acc += w
            }
            syms.forEachIndexed { i, s ->
                val r = s.r
                val dx = if (x < r.left) r.left - x else if (x > r.right) x - r.right else 0f
                val dy = if (y < r.top) r.top - y else if (y > r.bottom) y - r.bottom else 0f
                val d = dx + dy + if (dx == 0f && dy == 0f) -1f else 0f
                if (d < bestDist) { bestDist = d; bestLine = syms; bestIdx = i }
            }
        }
        val line = bestLine ?: return null
        if (com.belowdict.app.BuildConfig.DEBUG) android.util.Log.d("BelowDictTap", "tap=($x,$y) idx=$bestIdx dist=$bestDist " + line.joinToString(" ") { "${it.s}[${it.r.left},${it.r.top},${it.r.right},${it.r.bottom}]" })
        if (bestDist > 60) return null
        val lineText = line.joinToString("") { it.s }
        if (App.settings.tapCopyMode == "line") return lineText to null
        var charIdx = 0
        for (i in 0 until bestIdx) charIdx += line[i].s.length
        val d = App.dict
        val m = d?.wordAt(lineText, charIdx)
        if (m?.entry != null) {
            val e = m.entry
            val gloss = e.senses.take(2).joinToString("; ") { it.glosses.take(2).joinToString(", ") }
            return m.surface to "${e.word}【${e.reading}】\n$gloss"
        }
        if (m?.name != null) {
            val n = m.name
            return m.surface to "${m.surface}【${n.readings.take(2).joinToString("、")}】\n${n.trans.take(2).joinToString("; ")}"
        }
        // fall back to the OCR element/char run of the same script
        val c = lineText.getOrNull(charIdx) ?: return null
        var s = charIdx; var e2 = charIdx + 1
        fun same(ch: Char) = Kana.isKanji(ch) == Kana.isKanji(c) && Kana.isKatakana(ch) == Kana.isKatakana(c) && !ch.isWhitespace()
        while (s > 0 && same(lineText[s - 1])) s--
        while (e2 < lineText.length && same(lineText[e2])) e2++
        return lineText.substring(s, e2) to null
    }

    // ------------------------------------------------------------------------------------------
    // Popup near the tap
    // ------------------------------------------------------------------------------------------
    private fun dp(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, resources.displayMetrics).toInt()

    private fun showPopup(displayId: Int, x: Float, y: Float, word: String, info: String?) {
        hidePopup()
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12f), dp(8f), dp(12f), dp(8f))
            background = GradientDrawable().apply { cornerRadius = dp(10f).toFloat(); setColor(0xEE1E2328.toInt()); setStroke(dp(1.5f), 0xFF4FD1C5.toInt()) }
        }
        box.addView(TextView(this).apply { text = word; setTextColor(Color.WHITE); textSize = 22f })
        if (info != null) box.addView(TextView(this).apply { text = info; setTextColor(0xFFCFD8DC.toInt()); textSize = 14f; maxWidth = dp(320f) })
        if (word != "…" && word != "?") box.addView(TextView(this).apply { text = "📋 copied"; setTextColor(0xFF4FD1C5.toInt()); textSize = 11f })
        val p = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        )
        p.gravity = Gravity.TOP or Gravity.START
        p.x = (x - dp(40f)).toInt().coerceAtLeast(0)
        p.y = (y + dp(28f)).toInt()
        val metrics = getSystemService(DisplayManager::class.java).getDisplay(displayId)?.let { d ->
            android.util.DisplayMetrics().also { @Suppress("DEPRECATION") d.getRealMetrics(it) }
        }
        if (metrics != null && p.y > metrics.heightPixels - dp(120f)) p.y = (y - dp(120f)).toInt().coerceAtLeast(0)
        val wm = addWindow(displayId, box, p) ?: return
        popup = wm to box
        popupJob?.cancel()
        popupJob = App.scope.launch { delay(if (word == "…") 8000 else 3500); hidePopup() }
    }

    private fun hidePopup() {
        popup?.let { (wm, v) -> runCatching { wm.removeViewImmediate(v) } }
        popup = null
    }
}
