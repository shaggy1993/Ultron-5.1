package com.ultron.ai

import android.content.Context
import android.media.AudioManager
import android.provider.Settings
import android.view.KeyEvent
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class UltronCommandEngine(
    private val context: Context,
    val deviceController: DeviceController,
    val geminiBrain: GeminiBrain,
    private val knowledgeEngine: WorldKnowledgeEngine = WorldKnowledgeEngine()
) {
    companion object {
        val WAKE_REGEX = Regex(
            "(?iu)(?:^|\\s)(?:hey|ok|okay|hello|hi|oye|हे|ओके|हैलो|हेलो|ओए)?\\s*(?:ultron|altron|ultran|electron|old\\s*tron|eltron|अल्ट्रॉन|अल्ट्रोन|अल्ट्रान|इलेक्ट्रॉन)(?=$|\\s|[,.!?।])"
        )
        val WHITESPACE_REGEX = Regex("\\s+")

        fun containsWakeWord(text: String): Boolean = WAKE_REGEX.containsMatchIn(text)

        fun stripWakeWord(text: String): String =
            WAKE_REGEX.replace(text, " ").replace(WHITESPACE_REGEX, " ").trim()
    }

    private val callSuffixRegex = Regex("^(.+?)\\s+(?:ko|को)\\s+(?:call karo|phone lagao|call lagao|कॉल करो|फोन लगाओ|कॉल लगाओ)$", RegexOption.IGNORE_CASE)
    private val callPrefixRegex = Regex("^(?:call|dial|कॉल करो|फोन लगाओ)\\s+(.+)$", RegexOption.IGNORE_CASE)
    private val waSuffixRegex = Regex("(?i)^(.+?)\\s+(?:ko|को)\\s+(?:whatsapp|व्हाट्सएप|व्हाट्सऐप)\\s+(?:karo|bhejo|करो|भेजो)\\s+(.+)$")
    private val waPrefixRegex = Regex("(?i)^(?:whatsapp|व्हाट्सएप|व्हाट्सऐप)\\s+(\\S+)\\s+(.+)$")
    private val smsRegex = Regex("(?i)^(?:sms|message|msg)\\s+(\\S+)\\s+(.+)$")
    private val openSuffixRegex = Regex("^(.+?)\\s+(?:kholo|open karo|chalu karo|start karo|chalao|खोलो|ओपन करो|चालू करो|चलाओ)$", RegexOption.IGNORE_CASE)
    private val openPrefixRegex = Regex("^(?:open|launch|start|खोलो|चलाओ)\\s+(.+)$", RegexOption.IGNORE_CASE)
    private val ytSuffixRegex = Regex("^(?:youtube pe|यूट्यूब पर|यूट्यूब पे)\\s+(.+?)\\s+(?:play karo|chalao|search karo|चलाओ|सर्च करो)$", RegexOption.IGNORE_CASE)
    private val ytPrefixRegex = Regex("^(?:youtube\\s+(?:pe|par|search|play)|play\\s+on\\s+youtube|यूट्यूब\\s+(?:पर|पे))\\s+(.+)$", RegexOption.IGNORE_CASE)
    private val mapsSuffixRegex = Regex("^(.+?)\\s+(?:ka rasta dikhao|navigate karo|le chalo|का रास्ता दिखाओ|ले चलो)$", RegexOption.IGNORE_CASE)
    private val mapsPrefixRegex = Regex("^(?:navigate to|route to|rasta dikhao|रास्ता दिखाओ)\\s+(.+)$", RegexOption.IGNORE_CASE)
    private val clickSuffixRegex = Regex("^(.+?)\\s+(?:pe click karo|par click karo|dabao|tap karo|पर क्लिक करो|पे क्लिक करो|दबाओ|टैप करो)$", RegexOption.IGNORE_CASE)
    private val clickPrefixRegex = Regex("^(?:click|tap|press|dabao|दबाओ|टैप करो|क्लिक करो)\\s+(.+)$", RegexOption.IGNORE_CASE)
    private val typeRegex = Regex("(?i)^(?:type|likho|write|लिखो|टाइप करो)\\s+(.+)$")
    private val alarmRegex = Regex("(?:alarm|अलार्म).*?(\\d{1,2}):(\\d{2})", RegexOption.IGNORE_CASE)
    private val timerRegex1 = Regex("(?:timer|टाइमर).*?(\\d+)\\s*(?:min|minute|minutes|मिनट)", RegexOption.IGNORE_CASE)
    private val timerRegex2 = Regex("(\\d+)\\s*(?:min|minute|minutes|मिनट).*?(?:timer|टाइमर)", RegexOption.IGNORE_CASE)
    private val googleRegex = Regex("^(?:open google for|google browser pe|google karo|गूगल पर सर्च करो)\\s+(.+)$", RegexOption.IGNORE_CASE)
    private val brightnessRegex = Regex("(?:brightness|ब्राइटनेस).*?(\\d{1,3})", RegexOption.IGNORE_CASE)
    private val noteAddRegex = Regex("(?i)^(?:note likho|save note|add note|note karo)\\s+(.+)$")
    private val mathRegex = Regex("^(\\d+(?:\\.\\d+)?)\\s*([+\\-*/x×÷]|plus|minus|into|times|divided by|by)\\s*(\\d+(?:\\.\\d+)?)$", RegexOption.IGNORE_CASE)

    suspend fun execute(rawInput: String): String {
        val cleaned = stripWakeWord(rawInput).trim()
        if (cleaned.isBlank()) return "Haan, bolo. Kya puchhna ya karna hai?"
        val lower = cleaned.lowercase(Locale.ROOT)

        // 1. Smart Routines (NEW in v5.0)
        if (matchesAny(lower, "good morning", "morning briefing", "suprabhat")) {
            val timeStr = SimpleDateFormat("hh:mm a, EEEE", Locale.getDefault()).format(Date())
            val battery = deviceController.getBatteryStatus()
            val weather = knowledgeEngine.fetchLiveWeather("Junagadh")
            val news = knowledgeEngine.fetchLiveNews()
            return "Good morning! Abhi $timeStr hai. $battery $weather $news"
        }
        if (matchesAny(lower, "good night", "night mode", "so raha hoon")) {
            deviceController.setRingerMode(AudioManager.RINGER_MODE_VIBRATE)
            deviceController.setBrightnessPercent(15)
            return "Good night! Phone vibrate par aur brightness low kar di hai."
        }

        // 2. Quick Notes & Memory (NEW in v5.0)
        noteAddRegex.find(cleaned)?.let { return deviceController.addQuickNote(it.groupValues[1]) }
        if (matchesAny(lower, "read notes", "mere notes", "notes padho", "show notes")) {
            return deviceController.readQuickNotes()
        }
        if (matchesAny(lower, "clear notes", "notes delete karo")) {
            return deviceController.clearQuickNotes()
        }
        if (matchesAny(lower, "clear memory", "memory clear karo", "forget chat", "reset memory")) {
            geminiBrain.clearHistory()
            return "Ultron ki conversation memory clear kar di."
        }

        // 3. Time / Date / Battery / Math
        if (matchesAny(lower, "time", "samay", "kya baja hai", "kitne baje", "date", "tarikh", "aaj kya din")) {
            val fmt = SimpleDateFormat("hh:mm a, EEEE dd MMMM yyyy", Locale.getDefault())
            return "Abhi ${fmt.format(Date())} hai."
        }
        if (matchesAny(lower, "battery", "charge kitna")) {
            return deviceController.getBatteryStatus()
        }
        mathRegex.find(lower)?.let { m ->
            val a = m.groupValues[1].toDoubleOrNull()
            val op = m.groupValues[2].lowercase(Locale.ROOT)
            val b = m.groupValues[3].toDoubleOrNull()
            if (a != null && b != null) {
                val res = when (op) {
                    "+", "plus" -> a + b
                    "-", "minus" -> a - b
                    "*", "x", "×", "into", "times" -> a * b
                    "/", "÷", "divided by", "by" -> {
                        if (b == 0.0) return "Zero se divide nahi kar sakte."
                        a / b
                    }
                    else -> null
                }
                if (res != null) {
                    val pretty = if (res % 1.0 == 0.0) res.toLong().toString() else String.format(Locale.US, "%.2f", res)
                    return "Answer $pretty hai."
                }
            }
        }

        // 4. Flashlight / Torch
        if (matchesAny(lower, "torch on", "flashlight on", "light jalao", "flash on")) {
            return deviceController.setTorch(true)
        }
        if (matchesAny(lower, "torch off", "flashlight off", "light band karo", "flash off")) {
            return deviceController.setTorch(false)
        }
        if (lower == "torch" || lower == "flashlight") {
            return deviceController.toggleTorch()
        }

        // 5. Volume, Ringer, Brightness, Media (v5.0 upgraded)
        if (matchesAny(lower, "volume up", "awaz badhao", "volume badhao", "sound badhao")) {
            return deviceController.adjustVolume(AudioManager.ADJUST_RAISE)
        }
        if (matchesAny(lower, "volume down", "awaz kam", "volume kam", "sound kam")) {
            return deviceController.adjustVolume(AudioManager.ADJUST_LOWER)
        }
        if (matchesAny(lower, "mute", "awaz band")) {
            return deviceController.adjustVolume(AudioManager.ADJUST_MUTE)
        }
        if (matchesAny(lower, "silent mode", "phone silent")) {
            return deviceController.setRingerMode(AudioManager.RINGER_MODE_SILENT)
        }
        if (matchesAny(lower, "vibrate mode", "phone vibrate")) {
            return deviceController.setRingerMode(AudioManager.RINGER_MODE_VIBRATE)
        }
        if (matchesAny(lower, "ring mode", "normal mode", "phone ring")) {
            return deviceController.setRingerMode(AudioManager.RINGER_MODE_NORMAL)
        }
        brightnessRegex.find(lower)?.let {
            return deviceController.setBrightnessPercent(it.groupValues[1].toIntOrNull() ?: 50)
        }
        if (matchesAny(lower, "brightness full", "brightness max")) return deviceController.setBrightnessPercent(100)
        if (matchesAny(lower, "brightness low", "brightness kam")) return deviceController.setBrightnessPercent(20)

        if (matchesAny(lower, "play music", "pause music", "gaana bajao", "gaana roko", "pause karo", "resume music")) {
            return deviceController.controlMedia(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, "Media play/pause toggle kar diya.")
        }
        if (matchesAny(lower, "next song", "agla gaana", "next track")) {
            return deviceController.controlMedia(KeyEvent.KEYCODE_MEDIA_NEXT, "Next track chala diya.")
        }
        if (matchesAny(lower, "previous song", "pichhla gaana", "previous track")) {
            return deviceController.controlMedia(KeyEvent.KEYCODE_MEDIA_PREVIOUS, "Previous track chala diya.")
        }

        // 6. System Settings Panels
        if (matchesAny(lower, "wifi", "wi-fi", "wifi settings", "wifi on", "wifi off")) {
            return deviceController.openWifiPanel()
        }
        if (matchesAny(lower, "bluetooth", "bluetooth settings", "bluetooth on", "bluetooth off")) {
            return deviceController.openSystemPanel(Settings.ACTION_BLUETOOTH_SETTINGS, "Bluetooth settings")
        }

        // 7. Accessibility Actions (v5.0 upgraded with Screenshot, Lock, Notifications, Quick Settings)
        val acc = UltronAccessibilityService.instance
        if (matchesAny(lower, "screenshot", "screenshot lo", "take screenshot")) {
            return if (acc?.takeScreenshotAction() == true) "Screenshot le liya." else "Pehle Ultron Accessibility Service ON karein."
        }
        if (matchesAny(lower, "lock screen", "screen lock", "phone lock karo")) {
            return if (acc?.lockScreenAction() == true) "Screen lock kar di." else "Pehle Ultron Accessibility Service ON karein."
        }
        if (matchesAny(lower, "open notifications", "notification kholo", "notifications dikhao")) {
            return if (acc?.openNotifications() == true) "Notifications khol diye." else "Pehle Ultron Accessibility Service ON karein."
        }
        if (matchesAny(lower, "quick settings", "control panel kholo")) {
            return if (acc?.openQuickSettings() == true) "Quick Settings khol diya." else "Pehle Ultron Accessibility Service ON karein."
        }
        if (matchesAny(lower, "go back", "back karo", "piche jao", "peeche jao")) {
            return if (acc?.goBack() == true) "Back kar diya." else "Pehle Ultron Accessibility Service ON karein."
        }
        if (matchesAny(lower, "go home", "home screen", "home jao")) {
            return if (acc?.goHome() == true) "Home screen par aa gaya." else "Pehle Ultron Accessibility Service ON karein."
        }
        if (matchesAny(lower, "recent apps", "recents kholo")) {
            return if (acc?.openRecents() == true) "Recent apps khol diye." else "Pehle Ultron Accessibility Service ON karein."
        }
        if (matchesAny(lower, "scroll down", "niche scroll", "neeche scroll")) {
            return if (acc?.scrollDown() == true) "Niche scroll kar diya." else "Pehle Ultron Accessibility Service ON karein."
        }
        if (matchesAny(lower, "scroll up", "upar scroll")) {
            return if (acc?.scrollUp() == true) "Upar scroll kar diya." else "Pehle Ultron Accessibility Service ON karein."
        }
        if (matchesAny(lower, "swipe left", "left swipe")) {
            return if (acc?.swipeLeft() == true) "Left swipe kar diya." else "Pehle Ultron Accessibility Service ON karein."
        }
        if (matchesAny(lower, "swipe right", "right swipe")) {
            return if (acc?.swipeRight() == true) "Right swipe kar diya." else "Pehle Ultron Accessibility Service ON karein."
        }
        if (matchesAny(lower, "read screen", "screen padho", "screen par kya hai")) {
            return acc?.readScreenSummary() ?: "Pehle Ultron Accessibility Service ON karein."
        }
        typeRegex.find(cleaned)?.let {
            val text = it.groupValues[1].trim()
            return if (acc?.typeInFocusedField(text) == true) "Type kar diya." else "Koi typing box active nahi hai."
        }
        (clickSuffixRegex.find(cleaned) ?: clickPrefixRegex.find(cleaned))?.let {
            val label = it.groupValues[1].trim()
            return if (acc?.clickByText(label) == true) "$label par tap kar diya." else "Screen par $label nahi mila."
        }

        // 8. Alarm, Timer, Camera
        alarmRegex.find(cleaned)?.let {
            val h = it.groupValues[1].toIntOrNull() ?: 7
            val m = it.groupValues[2].toIntOrNull() ?: 0
            return deviceController.setAlarm(h, m)
        }
        (timerRegex1.find(cleaned) ?: timerRegex2.find(cleaned))?.let {
            val mins = it.groupValues[1].toIntOrNull() ?: 1
            return deviceController.setTimerMinutes(mins)
        }
        if (matchesAny(lower, "open camera", "camera kholo", "photo khicho")) {
            return deviceController.openCamera()
        }

        // 9. WhatsApp, SMS, Call, YouTube, Maps, Google, Open App
        (waSuffixRegex.find(cleaned) ?: waPrefixRegex.find(cleaned))?.let {
            return deviceController.sendWhatsAppMessage(it.groupValues[1], it.groupValues[2])
        }
        smsRegex.find(cleaned)?.let {
            return deviceController.sendSms(it.groupValues[1], it.groupValues[2])
        }
        (callSuffixRegex.find(cleaned) ?: callPrefixRegex.find(cleaned))?.let {
            return deviceController.callContactOrNumber(it.groupValues[1])
        }
        (ytSuffixRegex.find(cleaned) ?: ytPrefixRegex.find(cleaned))?.let {
            return deviceController.searchYouTube(it.groupValues[1])
        }
        (mapsSuffixRegex.find(cleaned) ?: mapsPrefixRegex.find(cleaned))?.let {
            return deviceController.navigateMaps(it.groupValues[1])
        }
        googleRegex.find(cleaned)?.let {
            return deviceController.searchGoogle(it.groupValues[1])
        }
        (openSuffixRegex.find(cleaned) ?: openPrefixRegex.find(cleaned))?.let {
            return deviceController.openAppByName(it.groupValues[1])
        }

        // 10. Gemini Live Google Search AI (if API key configured)
        if (geminiBrain.hasApiKey()) {
            val aiRes = geminiBrain.askWithLiveGoogleSearch(cleaned)
            if (aiRes != null) {
                executeAiAction(aiRes)
                return aiRes.spokenReply
            }
        }

        // 11. Free Live World Knowledge Fallback
        return knowledgeEngine.answerLive(cleaned)
    }

    private fun executeAiAction(res: UltronAiResult) {
        val action = res.action?.uppercase(Locale.ROOT) ?: return
        val a1 = res.arg1.orEmpty()
        val a2 = res.arg2.orEmpty()
        val acc = UltronAccessibilityService.instance
        when (action) {
            "OPEN_APP" -> if (a1.isNotBlank()) deviceController.openAppByName(a1)
            "CALL" -> if (a1.isNotBlank()) deviceController.callContactOrNumber(a1)
            "WHATSAPP" -> if (a1.isNotBlank()) deviceController.sendWhatsAppMessage(a1, a2)
            "SMS" -> if (a1.isNotBlank()) deviceController.sendSms(a1, a2)
            "YOUTUBE" -> if (a1.isNotBlank()) deviceController.searchYouTube(a1)
            "MAPS" -> if (a1.isNotBlank()) deviceController.navigateMaps(a1)
            "GOOGLE" -> if (a1.isNotBlank()) deviceController.searchGoogle(a1)
            "TORCH_ON" -> deviceController.setTorch(true)
            "TORCH_OFF" -> deviceController.setTorch(false)
            "ALARM" -> {
                val parts = a1.split(":")
                if (parts.size == 2) {
                    deviceController.setAlarm(parts[0].toIntOrNull() ?: 7, parts[1].toIntOrNull() ?: 0)
                }
            }
            "TIMER" -> deviceController.setTimerMinutes(a1.toIntOrNull() ?: 5)
            "BRIGHTNESS" -> deviceController.setBrightnessPercent(a1.toIntOrNull() ?: 60)
            "SCREENSHOT" -> acc?.takeScreenshotAction()
            "LOCK_SCREEN" -> acc?.lockScreenAction()
            "NOTIFICATIONS" -> acc?.openNotifications()
            "MEDIA_PLAY_PAUSE" -> deviceController.controlMedia(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, "")
            "MEDIA_NEXT" -> deviceController.controlMedia(KeyEvent.KEYCODE_MEDIA_NEXT, "")
            "ADD_NOTE" -> if (a1.isNotBlank()) deviceController.addQuickNote(a1)
            "READ_SCREEN" -> acc?.readScreenSummary()
        }
    }

    private fun matchesAny(lower: String, vararg phrases: String): Boolean {
        return phrases.any { p -> lower == p || lower.contains(p) }
    }
}
