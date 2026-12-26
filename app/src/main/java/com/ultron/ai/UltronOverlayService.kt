package com.ultron.ai

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlin.math.abs

class UltronOverlayService : Service() {

    companion object {
        @Volatile
        var isRunning = false
            private set
        private const val CHANNEL_ID = "ultron_overlay_channel"
        private const val NOTIF_ID = 505
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val handler = Handler(Looper.getMainLooper())
    private var windowManager: WindowManager? = null
    private var overlayView: View? = null
    private var tvCaption: TextView? = null
    private var btnOrb: TextView? = null
    private lateinit var voiceManager: UltronVoiceManager
    private lateinit var commandEngine: UltronCommandEngine

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        createNotificationChannel()
        startForeground(NOTIF_ID, buildNotification("Hey Ultron wake-word + Floating Orb active!"))

        val deviceController = DeviceController(this)
        val geminiBrain = GeminiBrain(this)
        commandEngine = UltronCommandEngine(this, deviceController, geminiBrain)

        voiceManager = UltronVoiceManager(
            context = this,
            onPartialText = { partial -> showCaption(partial) },
            onFinalCommand = { cmd -> handleCommand(cmd) },
            onListeningChanged = { listening ->
                btnOrb?.text = if (listening) "●" else "U5"
            },
            onError = { err -> showCaption(err) },
            onWakeWordTriggered = {
                showCaption("Haan bolo...")
                voiceManager.speak("Haan, bolo.") {
                    voiceManager.startListening(wakeOnly = false)
                }
            },
            onVoiceReady = {
                voiceManager.startListening(wakeOnly = true)
            }
        )

        setupFloatingOrb()
    }

    private fun setupFloatingOrb() {
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        overlayView = LayoutInflater.from(this).inflate(R.layout.overlay_ultron_orb, null)
        tvCaption = overlayView?.findViewById(R.id.tvOrbCaption)
        btnOrb = overlayView?.findViewById(R.id.btnFloatingOrb)

        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 24
            y = 360
        }

        var initX = 0
        var initY = 0
        var touchX = 0f
        var touchY = 0f
        var moved = false

        btnOrb?.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initX = params.x
                    initY = params.y
                    touchX = event.rawX
                    touchY = event.rawY
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - touchX).toInt()
                    val dy = (event.rawY - touchY).toInt()
                    if (abs(dx) > 10 || abs(dy) > 10) moved = true
                    params.x = initX + dx
                    params.y = initY + dy
                    windowManager?.updateViewLayout(overlayView, params)
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) {
                        voiceManager.stopSpeaking()
                        voiceManager.playWakeChimeAndVibrate()
                        showCaption("Listening...")
                        voiceManager.startListening(wakeOnly = false)
                    }
                    true
                }
                else -> false
            }
        }

        btnOrb?.setOnLongClickListener {
            voiceManager.stopSpeaking()
            showCaption("Muted")
            true
        }

        windowManager?.addView(overlayView, params)
    }

    private fun handleCommand(cmd: String) {
        showCaption("YOU: $cmd")
        scope.launch {
            val reply = commandEngine.execute(cmd)
            showCaption("ULTRON: $reply")
            voiceManager.speak(reply) {
                voiceManager.startListening(wakeOnly = true)
            }
        }
    }

    private fun showCaption(text: String) {
        handler.post {
            tvCaption?.text = text
            tvCaption?.visibility = View.VISIBLE
            handler.removeCallbacksAndMessages("hide_caption")
            handler.postDelayed({
                tvCaption?.visibility = View.GONE
            }, 4500)
        }
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Ultron AI Hey Ultron Service",
            NotificationManager.IMPORTANCE_LOW
        )
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(channel)
    }

    private fun buildNotification(content: String): Notification {
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Ultron AI v5 Listening")
            .setContentText(content)
            .setSmallIcon(R.drawable.ic_ultron_launcher)
            .setOngoing(true)
            .build()
    }

    override fun onDestroy() {
        isRunning = false
        voiceManager.shutdown()
        scope.cancel()
        overlayView?.let {
            try { windowManager?.removeView(it) } catch (_: Exception) {}
        }
        super.onDestroy()
    }
}
