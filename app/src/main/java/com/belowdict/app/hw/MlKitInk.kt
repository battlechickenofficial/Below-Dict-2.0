package com.belowdict.app.hw

import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognition
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognitionModel
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognitionModelIdentifier
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognizer
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognizerOptions
import com.google.mlkit.vision.digitalink.recognition.Ink
import com.google.mlkit.vision.digitalink.recognition.RecognitionContext
import com.google.mlkit.vision.digitalink.recognition.WritingArea
import kotlinx.coroutines.tasks.await

/** Optional ML Kit handwriting engine (Japanese model downloaded once, runs on-device). */
object MlKitInk {
    private val model: DigitalInkRecognitionModel by lazy {
        DigitalInkRecognitionModel.builder(DigitalInkRecognitionModelIdentifier.fromLanguageTag("ja")!!).build()
    }
    private var recognizer: DigitalInkRecognizer? = null

    suspend fun isDownloaded(): Boolean = runCatching { RemoteModelManager.getInstance().isModelDownloaded(model).await() }.getOrDefault(false)

    suspend fun download() { RemoteModelManager.getInstance().download(model, DownloadConditions.Builder().build()).await() }

    data class P(val x: Float, val y: Float, val t: Long)

    suspend fun recognize(strokes: List<List<P>>, w: Float, h: Float): List<String> {
        if (!isDownloaded()) return emptyList()
        val r = recognizer ?: DigitalInkRecognition.getClient(DigitalInkRecognizerOptions.builder(model).build()).also { recognizer = it }
        val ink = Ink.builder()
        for (s in strokes) {
            val sb = Ink.Stroke.builder()
            for (p in s) sb.addPoint(Ink.Point.create(p.x, p.y, p.t))
            ink.addStroke(sb.build())
        }
        val ctx = RecognitionContext.builder().setPreContext("").setWritingArea(WritingArea(w, h)).build()
        val res = r.recognize(ink.build(), ctx).await()
        return res.candidates.map { it.text }.flatMap { t -> if (t.length == 1) listOf(t) else t.codePoints().toArray().map { String(Character.toChars(it)) } }.distinct()
    }
}
