package com.ultron.ai

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import java.util.Locale
import java.util.UUID

class UltronVoiceManager(
    private val context: Context,
    private val onPartialText: (String) -> Unit,
    private val onFinalCommand: (String) -> Unit,
    private val onListeningChanged: (Boolean) -> Unit,
    private val onError: (String) -> Unit,
    private val onWakeWordTriggered: (String) -> Unit,
    private val onVoiceReady: () -> Unit
) : TextToSpeech.OnInitListener {

    private val prefs = context.getSharedPreferences("ultron_prefs", Context.MODE_PRIVATE)
    private val mainHandler = Handler(Looper.getMainLooper())
    private var tts: TextToSpeech? = TextToSpeech(context, this)
    private var speechRecognizer: SpeechRecognizer? = null

    private var availableMaleVoices: List<Voice> = emptyList()
    private var currentMaleVoiceIndex = 0
    private var activeVoiceLabel = "Deep Male (en-IN Fallback)"
    private var isListening = false
    private var wakeWordOnlyMode = false
    private var wakeTriggeredInSession = false
    private var onSpeakDoneCallback: (() -> Unit)? = null

    // Tone presets: 0 = Deep Ultron, 1 = Balanced Male, 2 = Fast Tactical
    private var tonePreset: Int = prefs.getInt("ultron_tone_preset", 0)

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            selectBestMaleVoice()
            tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {}
                override fun onDone(utteranceId: String?) {
                    mainHandler.post {
                        onSpeakDoneCallback?.invoke()
                        onSpeakDoneCallback = null
                    }
                }
                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    mainHandler.post {
                        onSpeakDoneCallback?.invoke()
                        onSpeakDoneCallback = null
                    }
                }
            })
        } else {
            activeVoiceLabel = "TTS Unavailable (Deep Fallback)"
        }
        mainHandler.post { onVoiceReady() }
    }

    private fun selectBestMaleVoice() {
        val engine = tts ?: return
        val voices = try { engine.voices?.toList().orEmpty() } catch (_: Exception) { emptyList() }
        val candidates = voices.filter { v ->
            val lang = v.locale.language.lowercase(Locale.ROOT)
            val name = v.name.lowercase(Locale.ROOT)
            val isIndianOrEn = lang == "hi" || lang == "en" || lang == "gu"
            val looksMale = listOf("male", "hid", "hie", "enc", "end", "ene", "iob", "iod", "iol", "iom", "network")
                .any { name.contains(it) } && !name.contains("female")
            isIndianOrEn && looksMale
        }.sortedWith(
            compareByDescending<Voice> { it.locale.country.equals("IN", ignoreCase = true) }
                .thenByDescending { it.locale.language.equals("hi", ignoreCase = true) }
                .thenByDescending { !it.isNetworkConnectionRequired }
        )

        availableMaleVoices = candidates
        val savedName = prefs.getString("ultron_voice_name", null)
        val savedIdx = if (savedName != null) candidates.indexOfFirst { it.name == savedName } else -1

        if (candidates.isNotEmpty()) {
            currentMaleVoiceIndex = if (savedIdx >= 0) savedIdx else 0
            applyMaleVoice(candidates[currentMaleVoiceIndex])
        } else {
            engine.language = Locale("hi", "IN")
            applyTonePreset(tonePreset)
            activeVoiceLabel = "Deep Male (hi-IN Fallback)"
        }
    }

    private fun applyMaleVoice(voice: Voice) {
        tts?.voice = voice
        applyTonePreset(tonePreset)
        activeVoiceLabel = "${voice.locale.displayName} (${voice.name.takeLast(12)})"
        prefs.edit().putString("ultron_voice_name", voice.name).apply()
    }

    fun cycleMaleVoice(): String {
        if (availableMaleVoices.isEmpty()) {
            applyTonePreset(tonePreset)
            return activeVoiceLabel
        }
        currentMaleVoiceIndex = (currentMaleVoiceIndex + 1) % availableMaleVoices.size
        applyMaleVoice(availableMaleVoices[currentMaleVoiceIndex])
        return activeVoiceLabel
    }

    fun cycleTonePreset(): String {
        tonePreset = (tonePreset + 1) % 3
        prefs.edit().putInt("ultron_tone_preset", tonePreset).apply()
        applyTonePreset(tonePreset)
        return getTonePresetLabel()
    }

    fun getTonePresetLabel(): String = when (tonePreset) {
        0 -> "TONE: DEEP ULTRON"
        1 -> "TONE: BALANCED"
        else -> "TONE: FAST TACTICAL"
    }

    private fun applyTonePreset(preset: Int) {
        when (preset) {
            0 -> { tts?.setPitch(0.76f); tts?.setSpeechRate(1.06f) }
            1 -> { tts?.setPitch(0.88f); tts?.setSpeechRate(1.02f) }
            else -> { tts?.setPitch(0.82f); tts?.setSpeechRate(1.22f) }
        }
    }

    fun getActiveVoiceLabel(): String = activeVoiceLabel

    fun speak(text: String, onDone: (() -> Unit)? = null) {
        onSpeakDoneCallback = onDone
        val id = "ultron_${UUID.randomUUID()}"
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, id)
    }

    fun stopSpeaking() {
        onSpeakDoneCallback = null
        tts?.stop()
    }

    fun setWakeWordOnlyMode(enabled: Boolean) {
        wakeWordOnlyMode = enabled
    }

    fun startListening(wakeOnly: Boolean = false) {
        mainHandler.post {
            if (!SpeechRecognizer.isRecognitionAvailable(context)) {
                onError("Google Speech Recognition available nahi hai.")
                return@post
            }
            stopListeningInternal()
            wakeWordOnlyMode = wakeOnly
            wakeTriggeredInSession = false

            speechRecognizer = SpeechRecognizer.createSpeechRecognizer(context).apply {
                setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) {
                        isListening = true
                        onListeningChanged(true)
                    }

                    override fun onBeginningOfSpeech() {}
                    override fun onRmsChanged(rmsdB: Float) {}
                    override fun onBufferReceived(buffer: ByteArray?) {}
                    override fun onEndOfSpeech() {
                        isListening = false
                        onListeningChanged(false)
                    }

                    override fun onError(error: Int) {
                        isListening = false
                        onListeningChanged(false)
                        if (wakeWordOnlyMode) {
                            scheduleWakeRestart(600)
                        } else if (error != SpeechRecognizer.ERROR_NO_MATCH && error != SpeechRecognizer.ERROR_SPEECH_TIMEOUT) {
                            onError("Mic error ($error)")
                        }
                    }

                    override fun onResults(results: Bundle?) {
                        isListening = false
                        onListeningChanged(false)
                        val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                            ?.firstOrNull()?.trim().orEmpty()
                        if (text.isEmpty()) {
                            if (wakeWordOnlyMode) scheduleWakeRestart(450)
                            return
                        }
                        if (wakeWordOnlyMode) {
                            if (UltronCommandEngine.containsWakeWord(text) || wakeTriggeredInSession) {
                                playWakeChimeAndVibrate()
                                val cmd = UltronCommandEngine.stripWakeWord(text)
                                if (cmd.isNotEmpty()) {
                                    onFinalCommand(cmd)
                                } else {
                                    onWakeWordTriggered(text)
                                }
                            } else {
                                scheduleWakeRestart(350)
                            }
                        } else {
                            onFinalCommand(text)
                        }
                    }

                    override fun onPartialResults(partialResults: Bundle?) {
                        val partial = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                            ?.firstOrNull()?.trim().orEmpty()
                        if (partial.isEmpty()) return
                        onPartialText(partial)
                        if (wakeWordOnlyMode && !wakeTriggeredInSession && UltronCommandEngine.containsWakeWord(partial)) {
                            wakeTriggeredInSession = true
                            playWakeChimeAndVibrate()
                        }
                    }

                    override fun onEvent(eventType: Int, params: Bundle?) {}
                })
            }

            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "hi-IN")
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "hi-IN")
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            }
            try {
                speechRecognizer?.startListening(intent)
            } catch (_: Exception) {
                if (wakeWordOnlyMode) scheduleWakeRestart(900)
            }
        }
    }

    private fun scheduleWakeRestart(delayMs: Long) {
        mainHandler.removeCallbacksAndMessages(null)
        mainHandler.postDelayed({
            if (wakeWordOnlyMode) startListening(wakeOnly = true)
        }, delayMs)
    }

    fun stopListening() {
        mainHandler.post {
            wakeWordOnlyMode = false
            mainHandler.removeCallbacksAndMessages(null)
            stopListeningInternal()
        }
    }

    private fun stopListeningInternal() {
        try {
            speechRecognizer?.cancel()
            speechRecognizer?.destroy()
        } catch (_: Exception) {
        }
        speechRecognizer = null
        isListening = false
        onListeningChanged(false)
    }

    fun playWakeChimeAndVibrate() {
        try {
            ToneGenerator(AudioManager.STREAM_NOTIFICATION, 75)
                .startTone(ToneGenerator.TONE_PROP_ACK, 120)
        } catch (_: Exception) {
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
                vm.defaultVibrator.vibrate(VibrationEffect.createOneShot(45, VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                @Suppress("DEPRECATION")
                val v = context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
                v.vibrate(VibrationEffect.createOneShot(45, VibrationEffect.DEFAULT_AMPLITUDE))
            }
        } catch (_: Exception) {
        }
    }

    fun shutdown() {
        stopListening()
        stopSpeaking()
        tts?.shutdown()
    }
}
