package com.belowdict.app.overlay

import android.annotation.SuppressLint
import android.app.ActivityOptions
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
import android.util.DisplayMetrics
import android.util.TypedValue
import android.view.Display
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.belowdict.app.App
import com.belowdict.app.MainActivity
import com.belowdict.app.OverlayState
import com.belowdict.app.R
import com.belowdict.app.ui.AppRoot
import kotlin.math.abs

/**
 * Overlay mode: the app hides and leaves a small draggable bubble on the bottom screen. Tapping the
 * bubble opens the full app UI as a floating panel on top of whatever game is running there.
 */
class OverlayService : LifecycleService(), SavedStateRegistryOwner, ViewModelStoreOwner {

    companion object {
        @Volatile var instance: OverlayService? = null
        const val EXTRA_DISPLAY = "display"
        private const val CHANNEL = "overlay"

        fun start(ctx: Context, displayId: Int) {
            ctx.startForegroundService(Intent(ctx, OverlayService::class.java).putExtra(EXTRA_DISPLAY, displayId))
        }

        fun stop(ctx: Context) { ctx.stopService(Intent(ctx, OverlayService::class.java)) }
    }

    private val ssrc = SavedStateRegistryController.create(this)
    override val savedStateRegistry: SavedStateRegistry get() = ssrc.savedStateRegistry
    override val viewModelStore = ViewModelStore()

    private var wm: WindowManager? = null
    private var displayCtx: Context? = null
    private var bubble: View? = null
    private var bubbleParams: WindowManager.LayoutParams? = null
    private var panel: ComposeView? = null
    private var displayId = Display.DEFAULT_DISPLAY

    override fun onCreate() {
        ssrc.performAttach()
        ssrc.performRestore(null)
        super.onCreate()
        instance = this
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        startForeground(1, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        val id = intent?.getIntExtra(EXTRA_DISPLAY, App.homeDisplayId) ?: App.homeDisplayId
        if (wm == null || id != displayId) setup(id)
        collapse()
        return START_NOT_STICKY
    }

    private fun notification(): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Overlay", NotificationManager.IMPORTANCE_MIN))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_fg)
            .setContentTitle("下部辞書２．０")
            .setContentText("Overlay mode – tap the bubble to open")
            .setContentIntent(open)
            .setOngoing(true)
            .build()
    }

    private fun dp(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, resources.displayMetrics).toInt()

    private fun setup(id: Int) {
        removeAll()
        displayId = id
        App.homeDisplayId = id
        val display = getSystemService(DisplayManager::class.java).getDisplay(id) ?: getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)
        val ctx = createDisplayContext(display).createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null)
        displayCtx = ctx
        wm = ctx.getSystemService(WindowManager::class.java)
    }

    private fun metrics(): DisplayMetrics {
        val m = DisplayMetrics()
        @Suppress("DEPRECATION")
        getSystemService(DisplayManager::class.java).getDisplay(displayId)?.getRealMetrics(m)
        return m
    }

    // ------------------------------------------------------------------------------------------
    // Bubble
    // ------------------------------------------------------------------------------------------
    @SuppressLint("ClickableViewAccessibility", "SetTextI18n")
    private fun showBubble() {
        val ctx = displayCtx ?: return
        val w = wm ?: return
        if (bubble != null) return
        val s = App.settings
        val size = dp(s.bubbleSize.toFloat())
        val v = TextView(ctx).apply {
            text = "辞"
            textSize = s.bubbleSize / 2.6f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            alpha = s.bubbleOpacity
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0xFF2E3A44.toInt()); setStroke(dp(2f), 0xFF4FD1C5.toInt()) }
        }
        val m = metrics()
        val p = WindowManager.LayoutParams(
            size, size, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = if (s.bubbleX >= 0) s.bubbleX.coerceIn(0, m.widthPixels - size) else m.widthPixels - size - dp(8f)
            y = if (s.bubbleY >= 0) s.bubbleY.coerceIn(0, m.heightPixels - size) else m.heightPixels - size - dp(8f)
        }
        var dx = 0f; var dy = 0f; var sx = 0; var sy = 0; var moved = false; var downAt = 0L
        v.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { dx = e.rawX; dy = e.rawY; sx = p.x; sy = p.y; moved = false; downAt = e.eventTime }
                MotionEvent.ACTION_MOVE -> {
                    val mx = e.rawX - dx; val my = e.rawY - dy
                    if (abs(mx) > dp(6f) || abs(my) > dp(6f)) moved = true
                    if (moved) { p.x = (sx + mx).toInt(); p.y = (sy + my).toInt(); runCatching { w.updateViewLayout(v, p) } }
                }
                MotionEvent.ACTION_UP -> {
                    // tap = open the panel, long-press = move the bubble to the other screen
                    if (moved) { s.bubbleX = p.x; s.bubbleY = p.y }
                    else if (e.eventTime - downAt > 550) swapScreen()
                    else expand()
                }
            }
            true
        }
        w.addView(v, p)
        bubble = v; bubbleParams = p
    }

    private fun hideBubble() {
        bubble?.let { b -> runCatching { wm?.removeViewImmediate(b) } }
        bubble = null
    }

    fun bubbleContains(x: Float, y: Float): Boolean {
        val p = bubbleParams ?: return false
        if (bubble == null) return false
        return x >= p.x && x <= p.x + p.width && y >= p.y && y <= p.y + p.height
    }

    // ------------------------------------------------------------------------------------------
    // Panel (full app UI)
    // ------------------------------------------------------------------------------------------
    fun expand() {
        val ctx = displayCtx ?: return
        val w = wm ?: return
        hideBubble()
        if (panel == null) {
            val m = metrics()
            val scale = App.settings.overlayPanelScale
            val cv = ComposeView(ctx).apply {
                setViewTreeLifecycleOwner(this@OverlayService)
                setViewTreeSavedStateRegistryOwner(this@OverlayService)
                setViewTreeViewModelStoreOwner(this@OverlayService)
                setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
                setContent { AppRoot(inOverlay = true) }
            }
            val p = WindowManager.LayoutParams(
                (m.widthPixels * scale).toInt(), (m.heightPixels * scale).toInt(),
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.CENTER
                softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
            }
            w.addView(cv, p)
            panel = cv
        }
        App.overlay = OverlayState.EXPANDED
    }

    fun collapse() {
        panel?.let { runCatching { wm?.removeViewImmediate(it) } }
        panel = null
        showBubble()
        App.overlay = OverlayState.COLLAPSED
    }

    /** The other display (top <-> bottom screen), or null on a single-screen device. */
    fun otherDisplayId(): Int? =
        getSystemService(DisplayManager::class.java).displays.map { it.displayId }.firstOrNull { it != displayId }

    /** Moves the bubble (and the panel, if it is open) to the other screen. */
    fun swapScreen() {
        val target = otherDisplayId() ?: run { App.showToast("Only one screen found"); return }
        val wasExpanded = panel != null
        setup(target)
        if (wasExpanded) expand() else collapse()
    }

    /** Leave overlay mode and bring the full-screen app back on the same display. */
    fun openApp() {
        val opts = ActivityOptions.makeBasic().setLaunchDisplayId(displayId)
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT), opts.toBundle())
        stopSelf()
    }

    private fun removeAll() {
        hideBubble()
        panel?.let { runCatching { wm?.removeViewImmediate(it) } }
        panel = null
    }

    override fun onDestroy() {
        removeAll()
        instance = null
        App.overlay = OverlayState.OFF
        viewModelStore.clear()
        super.onDestroy()
    }
}
