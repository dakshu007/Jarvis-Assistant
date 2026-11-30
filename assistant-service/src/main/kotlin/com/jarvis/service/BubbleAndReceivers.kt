package com.jarvis.service

import android.annotation.SuppressLint
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import com.jarvis.core.database.SettingsRepository
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class JarvisFloatingBubbleService : Service() {

    private var windowManager: WindowManager? = null
    private var bubbleView: FrameLayout? = null

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface BubbleDeps {
        fun coordinator(): JarvisCoordinator
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onCreate() {
        super.onCreate()
        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return
        }
        windowManager = getSystemService(WindowManager::class.java)
        val density = resources.displayMetrics.density
        val sizePx = (56 * density).toInt()

        val circle = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.parseColor("#CC0B1221"))
            setStroke((2 * density).toInt(), Color.parseColor("#FF00E5FF"))
        }

        val icon = ImageView(this).apply {
            setImageResource(android.R.drawable.ic_btn_speak_now)
            setColorFilter(Color.parseColor("#FF00E5FF"))
            val pad = (14 * density).toInt()
            setPadding(pad, pad, pad, pad)
        }

        val container = FrameLayout(this).apply {
            background = circle
            contentDescription = "JARVIS Quick Orb"
            addView(icon)
        }

        val params = WindowManager.LayoutParams(
            sizePx,
            sizePx,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = (24 * density).toInt()
            y = (280 * density).toInt()
        }

        var initialX = 0
        var initialY = 0
        var touchX = 0f
        var touchY = 0f
        var moved = false

        container.setOnTouchListener { _, ev ->
            when (ev.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    touchX = ev.rawX
                    touchY = ev.rawY
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (ev.rawX - touchX).toInt()
                    val dy = (ev.rawY - touchY).toInt()
                    if (kotlin.math.abs(dx) > 10 || kotlin.math.abs(dy) > 10) moved = true
                    params.x = initialX + dx
                    params.y = initialY + dy
                    windowManager?.updateViewLayout(container, params)
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) {
                        val deps = EntryPointAccessors.fromApplication(applicationContext, BubbleDeps::class.java)
                        deps.coordinator().triggerInteractiveVoiceTurn(speakGreeting = false)
                    }
                    true
                }
                else -> false
            }
        }

        bubbleView = container
        windowManager?.addView(container, params)
    }

    override fun onDestroy() {
        bubbleView?.let { runCatching { windowManager?.removeView(it) } }
        bubbleView = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}

class JarvisHeadsetReceiver : BroadcastReceiver() {
    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface ReceiverDeps {
        fun coordinator(): JarvisCoordinator
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_MEDIA_BUTTON) {
            val keyEvent = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT, KeyEvent::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT)
            }
            if (keyEvent?.action == KeyEvent.ACTION_DOWN && keyEvent.keyCode == KeyEvent.KEYCODE_HEADSETHOOK) {
                val deps = EntryPointAccessors.fromApplication(context.applicationContext, ReceiverDeps::class.java)
                deps.coordinator().triggerInteractiveVoiceTurn(speakGreeting = true)
            }
        }
    }
}

class BootCompletedReceiver : BroadcastReceiver() {
    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface BootDeps {
        fun settingsRepository(): SettingsRepository
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val deps = EntryPointAccessors.fromApplication(context.applicationContext, BootDeps::class.java)
                val settings = deps.settingsRepository().current()
                if (settings.wakeWordEnabled) {
                    // On Android 15+, background microphone FGS start from BOOT_COMPLETED may be restricted;
                    // start safely inside runCatching so boot never triggers a crash notification.
                    runCatching { JarvisForegroundService.startStandby(context) }
                }
            } finally {
                pending.finish()
            }
        }
    }
}
