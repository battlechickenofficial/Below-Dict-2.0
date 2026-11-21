package com.belowdict.app

import android.app.Application
import com.belowdict.app.ai.AiEngine
import com.belowdict.app.data.AssetInstaller
import com.belowdict.app.data.Dictionary
import com.belowdict.app.hw.HandwritingRecognizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class BelowDictApp : Application() {
    override fun onCreate() {
        super.onCreate()
        App.init(this)
        val versionCode = packageManager.getPackageInfo(packageName, 0).longVersionCode
        App.scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    if (AssetInstaller.needsInstall(this@BelowDictApp, versionCode)) {
                        App.installProgress = 0f
                        AssetInstaller.install(this@BelowDictApp, versionCode) { p -> App.installProgress = p }
                    }
                }
                val dir = AssetInstaller.dbDir(this@BelowDictApp)
                val d = withContext(Dispatchers.IO) {
                    Dictionary(File(dir, "dict.db"), File(dir, "names.db")).also { it.radicals; it.kanjiStrokes; it.tagDescriptions }
                }
                App.dict = d
                App.installProgress = null
                App.hw = withContext(Dispatchers.Default) { runCatching { HandwritingRecognizer.load(this@BelowDictApp) }.getOrNull() }
                AiEngine.refreshStatus()
                if (App.settings.aiKeepLoaded && AiEngine.isInstalled()) AiEngine.ensureLoaded()
                if (App.settings.readerAutoCapture) App.readerState.setAuto(true)
            } catch (t: Throwable) {
                App.startupError = t.message ?: t.toString()
            }
        }
    }
}
