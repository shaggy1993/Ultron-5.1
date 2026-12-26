package com.ultron.ai

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    private lateinit var tvStatusBadge: TextView
    private lateinit var tvLiveTranscript: TextView
    private lateinit var tvChatLog: TextView
    private lateinit var tvVoiceInfo: TextView
    private lateinit var tvBrainMode: TextView
    private lateinit var btnUltronCore: TextView
    private lateinit var btnToggleOverlay: Button
    private lateinit var btnSwitchVoice: Button
    private lateinit var btnVoiceTone: Button
    private lateinit var btnContinuousMode: Button
    private lateinit var btnStopSpeak: Button
    private lateinit var btnSaveApiKey: Button
    private lateinit var btnSendCommand: Button
    private lateinit var btnClearHistory: TextView
    private lateinit var btnPermAccessibility: Button
    private lateinit var btnPermOverlay: Button
    private lateinit var btnPermRuntime: Button
    private lateinit var btnPermWriteSettings: Button
    private lateinit var etApiKey: EditText
    private lateinit var etCommandInput: EditText

    private lateinit var deviceController: DeviceController
    private lateinit var geminiBrain: GeminiBrain
    private lateinit var commandEngine: UltronCommandEngine
    private lateinit var voiceManager: UltronVoiceManager

    private val chatEntries = mutableListOf<String>()
    private var continuousFollowUp = false

    private val runtimePermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        deviceController.refreshContactCacheAsync()
        refreshPermissionBadges()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        bindViews()
        deviceController = DeviceController(this)
        geminiBrain = GeminiBrain(this)
        commandEngine = UltronCommandEngine(this, deviceController, geminiBrain)

        val prefs = getSharedPreferences("ultron_prefs", Context.MODE_PRIVATE)
        continuousFollowUp = prefs.getBoolean("ultron_continuous_mode", false)
        updateContinuousButton()

        etApiKey.setText(geminiBrain.getApiKey())
        updateBrainModeLabel()

        voiceManager = UltronVoiceManager(
            context = this,
            onPartialText = { partial ->
                tvLiveTranscript.text = "Hearing: $partial"
            },
            onFinalCommand = { cmd ->
                executeAndSpeak(cmd)
            },
            onListeningChanged = { listening ->
                btnUltronCore.text = if (listening) "LISTENING...\nBOLO" else "TAP OR SAY\nHEY ULTRON"
                tvStatusBadge.text = if (listening) "MIC ACTIVE • LISTENING" else "ULTRON v5 • NEURAL CORE READY"
            },
            onError = { err ->
                tvLiveTranscript.text = err
            },
            onWakeWordTriggered = {
                executeAndSpeak("")
            },
            onVoiceReady = {
                tvVoiceInfo.text = "Active Male Voice: ${voiceManager.getActiveVoiceLabel()}"
                btnVoiceTone.text = voiceManager.getTonePresetLabel()
            }
        )

        setupListeners()
        refreshPermissionBadges()
        updateOverlayButton()
    }

    private fun bindViews() {
        tvStatusBadge = findViewById(R.id.tvStatusBadge)
        tvLiveTranscript = findViewById(R.id.tvLiveTranscript)
        tvChatLog = findViewById(R.id.tvChatLog)
        tvVoiceInfo = findViewById(R.id.tvVoiceInfo)
        tvBrainMode = findViewById(R.id.tvBrainMode)
        btnUltronCore = findViewById(R.id.btnUltronCore)
        btnToggleOverlay = findViewById(R.id.btnToggleOverlay)
        btnSwitchVoice = findViewById(R.id.btnSwitchVoice)
        btnVoiceTone = findViewById(R.id.btnVoiceTone)
        btnContinuousMode = findViewById(R.id.btnContinuousMode)
        btnStopSpeak = findViewById(R.id.btnStopSpeak)
        btnSaveApiKey = findViewById(R.id.btnSaveApiKey)
        btnSendCommand = findViewById(R.id.btnSendCommand)
        btnClearHistory = findViewById(R.id.btnClearHistory)
        btnPermAccessibility = findViewById(R.id.btnPermAccessibility)
        btnPermOverlay = findViewById(R.id.btnPermOverlay)
        btnPermRuntime = findViewById(R.id.btnPermRuntime)
        btnPermWriteSettings = findViewById(R.id.btnPermWriteSettings)
        etApiKey = findViewById(R.id.etApiKey)
        etCommandInput = findViewById(R.id.etCommandInput)
    }

    private fun setupListeners() {
        btnUltronCore.setOnClickListener {
            voiceManager.stopSpeaking()
            voiceManager.playWakeChimeAndVibrate()
            voiceManager.startListening(wakeOnly = false)
        }

        btnStopSpeak.setOnClickListener {
            voiceManager.stopSpeaking()
            voiceManager.stopListening()
            tvStatusBadge.text = "ULTRON v5 • MUTED"
        }

        btnSendCommand.setOnClickListener { submitTypedCommand() }
        etCommandInput.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEND) {
                submitTypedCommand()
                true
            } else false
        }

        btnClearHistory.setOnClickListener {
            chatEntries.clear()
            geminiBrain.clearHistory()
            tvChatLog.text = "ULTRON: Memory aur log clear ho gaya."
        }

        // Quick Action Chips
        findViewById<TextView>(R.id.chipMorning).setOnClickListener { executeAndSpeak("good morning") }
        findViewById<TextView>(R.id.chipNews).setOnClickListener { executeAndSpeak("aaj ki taaza news batao") }
        findViewById<TextView>(R.id.chipWeather).setOnClickListener { executeAndSpeak("Junagadh ka mausam batao") }
        findViewById<TextView>(R.id.chipBattery).setOnClickListener { executeAndSpeak("battery kitni hai") }
        findViewById<TextView>(R.id.chipTorch).setOnClickListener { executeAndSpeak("torch") }
        findViewById<TextView>(R.id.chipScreenshot).setOnClickListener { executeAndSpeak("screenshot lo") }
        findViewById<TextView>(R.id.chipReadScreen).setOnClickListener { executeAndSpeak("screen padho") }

        btnSwitchVoice.setOnClickListener {
            val label = voiceManager.cycleMaleVoice()
            tvVoiceInfo.text = "Active Male Voice: $label"
            voiceManager.speak("Main Ultron hoon. Aawaz check.")
        }

        btnVoiceTone.setOnClickListener {
            val label = voiceManager.cycleTonePreset()
            btnVoiceTone.text = label
            voiceManager.speak("Ultron tone updated.")
        }

        btnContinuousMode.setOnClickListener {
            continuousFollowUp = !continuousFollowUp
            getSharedPreferences("ultron_prefs", Context.MODE_PRIVATE)
                .edit().putBoolean("ultron_continuous_mode", continuousFollowUp).apply()
            updateContinuousButton()
        }

        btnSaveApiKey.setOnClickListener {
            geminiBrain.saveApiKey(etApiKey.text.toString())
            updateBrainModeLabel()
            val msg = if (geminiBrain.hasApiKey()) {
                "Live Google Search AI (Gemini Helium) enabled!"
            } else {
                "Switched to Free Live Web GK mode."
            }
            Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
        }

        btnToggleOverlay.setOnClickListener { toggleOverlayService() }

        btnPermAccessibility.setOnClickListener {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        btnPermOverlay.setOnClickListener { openOverlayPermission() }
        btnPermRuntime.setOnClickListener { requestAllRuntimePermissions() }
        btnPermWriteSettings.setOnClickListener {
            startActivity(
                Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:$packageName"))
            )
        }
    }

    private fun submitTypedCommand() {
        val text = etCommandInput.text.toString().trim()
        if (text.isEmpty()) return
        etCommandInput.setText("")
        executeAndSpeak(text)
    }

    private fun executeAndSpeak(input: String) {
        val displayIn = input.ifBlank { "Hey Ultron" }
        appendChat("YOU: $displayIn")
        tvLiveTranscript.text = "SEARCHING / EXECUTING..."
        tvStatusBadge.text = "PROCESSING..."

        lifecycleScope.launch {
            val reply = commandEngine.execute(input)
            appendChat("ULTRON: $reply")
            tvLiveTranscript.text = reply
            tvStatusBadge.text = "ULTRON v5 • SPEAKING"
            voiceManager.speak(reply) {
                tvStatusBadge.text = "ULTRON v5 • NEURAL CORE READY"
                if (continuousFollowUp) {
                    voiceManager.startListening(wakeOnly = false)
                }
            }
        }
    }

    private fun appendChat(line: String) {
        chatEntries.add(line)
        while (chatEntries.size > 14) chatEntries.removeAt(0)
        tvChatLog.text = chatEntries.joinToString("\n\n")
    }

    private fun toggleOverlayService() {
        if (UltronOverlayService.isRunning) {
            stopService(Intent(this, UltronOverlayService::class.java))
            Toast.makeText(this, "Hey Ultron background mode stopped.", Toast.LENGTH_SHORT).show()
        } else {
            if (!Settings.canDrawOverlays(this)) {
                openOverlayPermission()
                return
            }
            val intent = Intent(this, UltronOverlayService::class.java)
            ContextCompat.startForegroundService(this, intent)
            Toast.makeText(this, "Hey Ultron wake-word + Floating Orb active!", Toast.LENGTH_SHORT).show()
        }
        btnToggleOverlay.postDelayed({ updateOverlayButton() }, 350)
    }

    private fun updateOverlayButton() {
        btnToggleOverlay.text = if (UltronOverlayService.isRunning) {
            "STOP HEY ULTRON + FLOATING ORB"
        } else {
            "START HEY ULTRON + FLOATING ORB"
        }
    }

    private fun updateContinuousButton() {
        btnContinuousMode.text = if (continuousFollowUp) "FOLLOW-UP: ON" else "FOLLOW-UP: OFF"
    }

    private fun updateBrainModeLabel() {
        tvBrainMode.text = if (geminiBrain.hasApiKey()) {
            "Live Mode: FULL Google Search Grounded AI (Gemini Helium / 3.8) + Free Fallback"
        } else {
            "Live Mode: Free Live Web GK (Wikipedia + DuckDuckGo + Google News + Weather). Full Google Search AI ke liye Gemini key dalein."
        }
    }

    private fun openOverlayPermission() {
        startActivity(
            Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
        )
    }

    private fun requestAllRuntimePermissions() {
        val perms = mutableListOf(
            Manifest.permission.RECORD_AUDIO,
            Manifest.permission.CALL_PHONE,
            Manifest.permission.READ_CONTACTS
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            perms.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        runtimePermissionLauncher.launch(perms.toTypedArray())
    }

    private fun refreshPermissionBadges() {
        val accOk = UltronAccessibilityService.isConnected()
        val overlayOk = Settings.canDrawOverlays(this)
        val micOk = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        val writeOk = Settings.System.canWrite(this)

        btnPermAccessibility.text = if (accOk) "✓ 1. Accessibility Control (ACTIVE)" else "○ 1. Enable Accessibility Control (Required)"
        btnPermOverlay.text = if (overlayOk) "✓ 2. Display Over Other Apps (GRANTED)" else "○ 2. Allow Display Over Other Apps"
        btnPermRuntime.text = if (micOk) "✓ 3. Mic, Phone & Contacts (GRANTED)" else "○ 3. Grant Mic, Phone & Contacts"
        btnPermWriteSettings.text = if (writeOk) "✓ 4. Modify System Settings (GRANTED)" else "○ 4. Allow Modify System Settings"
    }

    override fun onResume() {
        super.onResume()
        refreshPermissionBadges()
        updateOverlayButton()
    }

    override fun onDestroy() {
        voiceManager.shutdown()
        super.onDestroy()
    }
}
