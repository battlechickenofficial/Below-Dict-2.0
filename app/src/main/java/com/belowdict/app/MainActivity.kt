package com.belowdict.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.belowdict.app.overlay.OverlayService
import com.belowdict.app.ui.AppRoot

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        App.homeDisplayId = display?.displayId ?: App.homeDisplayId
        handleIntent(intent)
        setContent { AppRoot(inOverlay = false, onEnterOverlay = { enterOverlay() }) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(i: Intent?) {
        val text = when (i?.action) {
            Intent.ACTION_PROCESS_TEXT -> i.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString()
            Intent.ACTION_SEND -> i.getStringExtra(Intent.EXTRA_TEXT)
            else -> null
        }
        if (!text.isNullOrBlank()) App.searchFor(text.trim())
    }

    override fun onResume() {
        super.onResume()
        App.activityVisible = true
        App.homeDisplayId = display?.displayId ?: App.homeDisplayId
        // coming back to the full-screen app ends overlay mode
        if (OverlayService.instance != null) OverlayService.stop(this)
        App.translateState.checkModels()
    }

    override fun onPause() {
        super.onPause()
        App.activityVisible = false
    }

    private fun enterOverlay() {
        if (!Settings.canDrawOverlays(this)) {
            App.showToast("Allow \"display over other apps\" for Below Dict")
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            return
        }
        OverlayService.start(this, display?.displayId ?: App.homeDisplayId)
        moveTaskToBack(true)
    }
}
