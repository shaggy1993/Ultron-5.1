package com.ultron.ai

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.provider.AlarmClock
import android.provider.ContactsContract
import android.provider.MediaStore
import android.provider.Settings
import android.view.KeyEvent
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.json.JSONArray
import java.net.URLEncoder
import java.util.Locale

class DeviceController(private val context: Context) {

    private val prefs = context.getSharedPreferences("ultron_prefs", Context.MODE_PRIVATE)
    @Volatile
    private var contactCache: Map<String, String> = emptyMap()
    private var isTorchOn = false

    private val appAliases = mapOf(
        "wa" to "whatsapp",
        "wp" to "whatsapp",
        "insta" to "instagram",
        "ig" to "instagram",
        "yt" to "youtube",
        "fb" to "facebook",
        "gmap" to "maps",
        "google map" to "maps",
        "calc" to "calculator",
        "cam" to "camera",
        "mail" to "gmail",
        "pay" to "google pay",
        "gpay" to "google pay",
        "phonepe" to "phonepe",
        "paytm" to "paytm",
        "chrome" to "chrome",
        "playstore" to "play store",
        "settings" to "settings",
        "setting" to "settings",
        "gallery" to "photos"
    )

    init {
        refreshContactCacheAsync()
    }

    fun refreshContactCacheAsync() {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS)
            != PackageManager.PERMISSION_GRANTED
        ) return

        CoroutineScope(Dispatchers.IO).launch {
            val map = LinkedHashMap<String, String>()
            try {
                context.contentResolver.query(
                    ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                    arrayOf(
                        ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                        ContactsContract.CommonDataKinds.Phone.NUMBER
                    ),
                    null,
                    null,
                    null
                )?.use { cursor ->
                    val nameIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                    val numIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                    while (cursor.moveToNext()) {
                        val name = cursor.getString(nameIdx)?.trim()?.lowercase(Locale.ROOT) ?: continue
                        val num = cursor.getString(numIdx)?.trim() ?: continue
                        if (name.isNotEmpty() && num.isNotEmpty()) {
                            map.putIfAbsent(name, num)
                        }
                    }
                }
                contactCache = map
            } catch (_: Exception) {
            }
        }
    }

    fun openAppByName(rawQuery: String): String {
        val cleaned = rawQuery.trim().lowercase(Locale.ROOT)
        val query = appAliases[cleaned] ?: cleaned
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = pm.queryIntentActivities(intent, 0)

        val exact = apps.firstOrNull {
            it.loadLabel(pm).toString().lowercase(Locale.ROOT) == query
        }
        val partial = exact ?: apps.firstOrNull {
            val label = it.loadLabel(pm).toString().lowercase(Locale.ROOT)
            label.contains(query) || query.contains(label)
        }

        if (partial != null) {
            val launch = pm.getLaunchIntentForPackage(partial.activityInfo.packageName)
            if (launch != null) {
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(launch)
                return "${partial.loadLabel(pm)} khol diya."
            }
        }
        return "$rawQuery app phone mein nahi mila."
    }

    fun callContactOrNumber(target: String): String {
        val trimmed = target.trim()
        val digitsOnly = trimmed.replace(Regex("[^0-9+]"), "")
        val number = if (digitsOnly.length >= 6 && digitsOnly.count { it.isDigit() } >= 6) {
            digitsOnly
        } else {
            findContactNumber(trimmed) ?: return "$trimmed contacts mein nahi mila."
        }

        return try {
            val hasCallPerm = ContextCompat.checkSelfPermission(
                context, Manifest.permission.CALL_PHONE
            ) == PackageManager.PERMISSION_GRANTED
            val action = if (hasCallPerm) Intent.ACTION_CALL else Intent.ACTION_DIAL
            val intent = Intent(action, Uri.parse("tel:${Uri.encode(number)}")).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            "$trimmed ko call laga raha hoon."
        } catch (_: Exception) {
            "Call app open nahi ho paya."
        }
    }

    fun sendWhatsAppMessage(target: String, message: String): String {
        val number = findContactNumber(target)
            ?: target.replace(Regex("[^0-9+]"), "").takeIf { it.length >= 10 }
            ?: return "$target contacts mein nahi mila."
        val formatted = number.replace(Regex("[^0-9]"), "").let {
            if (it.length == 10) "91$it" else it
        }
        return try {
            val url = "https://wa.me/$formatted?text=${URLEncoder.encode(message, "UTF-8")}"
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            "$target ko WhatsApp bhej raha hoon."
        } catch (_: Exception) {
            "WhatsApp open nahi ho paya."
        }
    }

    fun sendSms(target: String, message: String): String {
        val number = findContactNumber(target)
            ?: target.replace(Regex("[^0-9+]"), "").takeIf { it.length >= 6 }
            ?: return "$target contacts mein nahi mila."
        return try {
            val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:$number")).apply {
                putExtra("sms_body", message)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            "$target ke liye SMS khol diya."
        } catch (_: Exception) {
            "SMS app open nahi ho paya."
        }
    }

    private fun findContactNumber(nameQuery: String): String? {
        val q = nameQuery.trim().lowercase(Locale.ROOT)
        if (q.isEmpty()) return null
        contactCache[q]?.let { return it }
        contactCache.entries.firstOrNull { it.key.contains(q) || q.contains(it.key) }?.let { return it.value }
        refreshContactCacheAsync()
        return null
    }

    fun searchYouTube(query: String): String {
        return try {
            val intent = Intent(Intent.ACTION_SEARCH).apply {
                setPackage("com.google.android.youtube")
                putExtra("query", query)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            "YouTube par $query search."
        } catch (_: Exception) {
            val web = Intent(
                Intent.ACTION_VIEW,
                Uri.parse("https://www.youtube.com/results?search_query=${URLEncoder.encode(query, "UTF-8")}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(web)
            "YouTube par $query khol diya."
        }
    }

    fun searchGoogle(query: String): String {
        val intent = Intent(
            Intent.ACTION_VIEW,
            Uri.parse("https://www.google.com/search?q=${URLEncoder.encode(query, "UTF-8")}")
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        return "Google par $query search kar diya."
    }

    fun navigateMaps(destination: String): String {
        return try {
            val intent = Intent(
                Intent.ACTION_VIEW,
                Uri.parse("google.navigation:q=${Uri.encode(destination)}")
            ).apply {
                setPackage("com.google.android.apps.maps")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            "$destination ka rasta Google Maps par chalu kar diya."
        } catch (_: Exception) {
            val web = Intent(
                Intent.ACTION_VIEW,
                Uri.parse("https://www.google.com/maps/search/?api=1&query=${URLEncoder.encode(destination, "UTF-8")}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(web)
            "$destination Maps par khol diya."
        }
    }

    fun setTorch(enable: Boolean): String {
        return try {
            val cam = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val cameraId = cam.cameraIdList.firstOrNull { id ->
                cam.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            } ?: return "Flashlight available nahi hai."
            cam.setTorchMode(cameraId, enable)
            isTorchOn = enable
            if (enable) "Torch on." else "Torch off."
        } catch (e: Exception) {
            "Torch error: ${e.localizedMessage ?: "unknown"}"
        }
    }

    fun toggleTorch(): String = setTorch(!isTorchOn)

    fun adjustVolume(direction: Int): String {
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, AudioManager.FLAG_SHOW_UI)
        return when (direction) {
            AudioManager.ADJUST_RAISE -> "Volume badha diya."
            AudioManager.ADJUST_LOWER -> "Volume kam kar diya."
            AudioManager.ADJUST_MUTE -> "Volume mute kar diya."
            else -> "Volume adjust kar diya."
        }
    }

    fun setRingerMode(mode: Int): String {
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        return try {
            audio.ringerMode = mode
            when (mode) {
                AudioManager.RINGER_MODE_SILENT -> "Phone silent kar diya."
                AudioManager.RINGER_MODE_VIBRATE -> "Phone vibrate mode par set hai."
                else -> "Phone ring mode par set hai."
            }
        } catch (_: SecurityException) {
            if (mode == AudioManager.RINGER_MODE_VIBRATE) {
                "Do Not Disturb permission ke karan vibrate mode change nahi hua."
            } else {
                "Do Not Disturb permission ke karan ring mode change nahi hua."
            }
        }
    }

    fun setBrightnessPercent(percent: Int): String {
        if (!Settings.System.canWrite(context)) {
            return "Brightness ke liye Modify System Settings allow karein."
        }
        val clamped = percent.coerceIn(5, 100)
        val value = (clamped * 255) / 100
        Settings.System.putInt(
            context.contentResolver,
            Settings.System.SCREEN_BRIGHTNESS_MODE,
            Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL
        )
        Settings.System.putInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS, value)
        return "Brightness $clamped percent set kar di."
    }

    fun controlMedia(keyCode: Int, label: String): String {
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
        return label
    }

    fun setAlarm(hour: Int, minute: Int): String {
        return try {
            val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
                putExtra(AlarmClock.EXTRA_HOUR, hour.coerceIn(0, 23))
                putExtra(AlarmClock.EXTRA_MINUTES, minute.coerceIn(0, 59))
                putExtra(AlarmClock.EXTRA_MESSAGE, "Ultron Alarm")
                putExtra(AlarmClock.EXTRA_SKIP_UI, false)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            String.format(Locale.US, "%02d:%02d alarm set.", hour, minute)
        } catch (_: Exception) {
            "Clock app alarm set nahi kar paya."
        }
    }

    fun setTimerMinutes(minutes: Int): String {
        return try {
            val intent = Intent(AlarmClock.ACTION_SET_TIMER).apply {
                putExtra(AlarmClock.EXTRA_LENGTH, minutes.coerceAtLeast(1) * 60)
                putExtra(AlarmClock.EXTRA_MESSAGE, "Ultron Timer")
                putExtra(AlarmClock.EXTRA_SKIP_UI, false)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            "$minutes minute ka timer set kar diya."
        } catch (_: Exception) {
            "Clock app timer set nahi kar paya."
        }
    }

    fun openCamera(): String {
        return try {
            val intent = Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            "Camera khol diya."
        } catch (_: Exception) {
            "Camera open nahi ho paya."
        }
    }

    fun openSystemPanel(action: String, label: String): String {
        return try {
            val intent = Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            "$label khol diya."
        } catch (_: Exception) {
            val fallback = Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(fallback)
            "Settings khol di."
        }
    }

    fun getBatteryStatus(): String {
        val status = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            ?: return "Battery status nahi mila."
        val level = status.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = status.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
        val pct = if (level >= 0 && scale > 0) (level * 100) / scale else -1
        val plugged = status.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) > 0
        val chargingText = if (plugged) "charging par hai" else "charging par nahi hai"
        return "Battery $pct percent hai aur $chargingText."
    }

    fun addQuickNote(text: String): String {
        val note = text.trim()
        if (note.isEmpty()) return "Note khali tha."
        val arr = JSONArray(prefs.getString("ultron_notes_json", "[]") ?: "[]")
        arr.put(note)
        prefs.edit().putString("ultron_notes_json", arr.toString()).apply()
        return "Note save kar liya: $note"
    }

    fun readQuickNotes(): String {
        val arr = JSONArray(prefs.getString("ultron_notes_json", "[]") ?: "[]")
        if (arr.length() == 0) return "Abhi koi saved note nahi hai."
        val list = mutableListOf<String>()
        val start = (arr.length() - 5).coerceAtLeast(0)
        for (i in start until arr.length()) {
            list.add("${i + 1}. ${arr.optString(i)}")
        }
        return "Aapke recent notes: " + list.joinToString("; ")
    }

    fun clearQuickNotes(): String {
        prefs.edit().remove("ultron_notes_json").apply()
        return "Saare quick notes clear kar diye."
    }

    fun openWifiPanel(): String {
        val action = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            Settings.Panel.ACTION_WIFI
        } else {
            Settings.ACTION_WIFI_SETTINGS
        }
        return openSystemPanel(action, "Wi-Fi panel")
    }
}
