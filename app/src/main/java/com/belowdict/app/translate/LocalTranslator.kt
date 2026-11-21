package com.belowdict.app.translate

import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.TranslateRemoteModel
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import kotlinx.coroutines.tasks.await

/** On-device ML Kit translation (models are downloaded once, then everything runs offline). */
object LocalTranslator {
    private val jaEn: Translator by lazy {
        Translation.getClient(TranslatorOptions.Builder().setSourceLanguage(TranslateLanguage.JAPANESE).setTargetLanguage(TranslateLanguage.ENGLISH).build())
    }
    private val enJa: Translator by lazy {
        Translation.getClient(TranslatorOptions.Builder().setSourceLanguage(TranslateLanguage.ENGLISH).setTargetLanguage(TranslateLanguage.JAPANESE).build())
    }

    suspend fun modelsDownloaded(): Boolean = runCatching {
        val have = RemoteModelManager.getInstance().getDownloadedModels(TranslateRemoteModel::class.java).await().map { it.language }.toSet()
        TranslateLanguage.JAPANESE in have && TranslateLanguage.ENGLISH in have
    }.getOrDefault(false)

    suspend fun download() {
        val cond = DownloadConditions.Builder().build()
        jaEn.downloadModelIfNeeded(cond).await()
        enJa.downloadModelIfNeeded(cond).await()
    }

    suspend fun deleteModels() {
        val mm = RemoteModelManager.getInstance()
        for (lang in listOf(TranslateLanguage.JAPANESE)) mm.deleteDownloadedModel(TranslateRemoteModel.Builder(lang).build()).await()
    }

    /** Translates line by line so the layout of game dialogue is kept. */
    suspend fun translate(text: String, jaToEn: Boolean): String {
        if (!modelsDownloaded()) throw IllegalStateException("Translation models are not downloaded yet")
        val t = if (jaToEn) jaEn else enJa
        return text.split('\n').map { line -> if (line.isBlank()) line else t.translate(line).await() }.joinToString("\n")
    }
}
