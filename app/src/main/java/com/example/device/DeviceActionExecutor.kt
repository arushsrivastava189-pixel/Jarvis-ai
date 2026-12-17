package com.example.device

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.AlarmClock
import android.provider.MediaStore
import android.provider.Settings
import android.util.Log

private const val TAG = "DeviceActionExecutor"

data class DeviceActionResult(
    val launched: Boolean,
    val message: String? = null,
)

object DeviceActionExecutor {

    private data class AppMapping(
        val packageNames: List<String>,
        val fallbackUrl: String?,
    )

    private val knownApps = mapOf(
        "youtube" to AppMapping(listOf("com.google.android.youtube"), "https://www.youtube.com"),
        "yt" to AppMapping(listOf("com.google.android.youtube"), "https://www.youtube.com"),
        "chrome" to AppMapping(listOf("com.android.chrome"), "https://www.google.com"),
        "browser" to AppMapping(listOf("com.android.chrome"), "https://www.google.com"),
        "google" to AppMapping(listOf("com.google.android.googlequicksearchbox", "com.android.chrome"), "https://www.google.com"),
        "maps" to AppMapping(listOf("com.google.android.apps.maps"), "https://maps.google.com"),
        "google maps" to AppMapping(listOf("com.google.android.apps.maps"), "https://maps.google.com"),
        "gmail" to AppMapping(listOf("com.google.android.gm"), "https://mail.google.com"),
        "play store" to AppMapping(listOf("com.android.vending"), "https://play.google.com/store"),
        "playstore" to AppMapping(listOf("com.android.vending"), "https://play.google.com/store"),
        "whatsapp" to AppMapping(listOf("com.whatsapp"), "https://web.whatsapp.com"),
        "instagram" to AppMapping(listOf("com.instagram.android"), "https://www.instagram.com"),
        "reels" to AppMapping(listOf("com.instagram.android"), "https://www.instagram.com/reels/"),
        "spotify" to AppMapping(listOf("com.spotify.music"), "https://open.spotify.com"),
        "telegram" to AppMapping(listOf("org.telegram.messenger"), "https://t.me"),
        "discord" to AppMapping(listOf("com.discord"), "https://discord.com/app"),
        "netflix" to AppMapping(listOf("com.netflix.mediaclient"), "https://www.netflix.com"),
        "twitter" to AppMapping(listOf("com.twitter.android"), "https://x.com"),
        "x" to AppMapping(listOf("com.twitter.android"), "https://x.com"),
    )

    fun openApp(context: Context, rawTarget: String): DeviceActionResult {
        val target = rawTarget.trim()
        val key = target.lowercase()
        if (key.isEmpty()) {
            return DeviceActionResult(false, "No target app specified.")
        }

        // Handle special built-in Android intents
        when (key) {
            "camera" -> return launchIntent(context, Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA), "Camera")
            "settings" -> return launchIntent(context, Intent(Settings.ACTION_SETTINGS), "Settings")
            "phone", "dialer" -> return launchIntent(context, Intent(Intent.ACTION_DIAL), "Phone")
            "clock", "alarm", "alarms" -> return launchIntent(context, Intent(AlarmClock.ACTION_SHOW_ALARMS), "Clock")
            "calculator" -> return launchIntent(
                context,
                Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_CALCULATOR),
                "Calculator",
            )
            "calendar" -> return launchIntent(
                context,
                Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_CALENDAR),
                "Calendar",
            )
            "messages", "sms" -> return launchIntent(
                context,
                Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_MESSAGING),
                "Messages",
            )
            "gallery", "photos" -> return launchIntent(
                context,
                Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_GALLERY),
                "Photos",
            )
            "email", "mail" -> return launchIntent(
                context,
                Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_EMAIL),
                "Email",
            )
        }

        // Check YouTube search query syntax like "youtube: music"
        if (key.startsWith("youtube:") || key.startsWith("youtube ")) {
            val searchPart = target.substringAfter("youtube", "").trim().removePrefix(":").trim()
            if (searchPart.isNotEmpty()) {
                val ytSearchUrl = "https://www.youtube.com/results?search_query=${Uri.encode(searchPart)}"
                return openUrl(context, ytSearchUrl)
            }
        }

        // Try known app package names first, then fallback URL (works reliably in emulator/browser!)
        val mapping = knownApps.entries.firstOrNull { (name, _) ->
            key == name || key.contains(name)
        }?.value

        if (mapping != null) {
            for (pkg in mapping.packageNames) {
                val launchIntent = context.packageManager.getLaunchIntentForPackage(pkg)
                if (launchIntent != null) {
                    val result = launchIntent(context, launchIntent, target)
                    if (result.launched) return result
                }
            }
            if (!mapping.fallbackUrl.isNullOrBlank()) {
                return openUrl(context, mapping.fallbackUrl)
            }
        }

        // Generic fallback: search or open web version if app isn't installed locally
        val safeDomain = key.replace(Regex("[^a-z0-9]"), "")
        return if (safeDomain.isNotEmpty()) {
            openUrl(context, "https://www.google.com/search?q=${Uri.encode(target)}")
        } else {
            DeviceActionResult(false, "Could not resolve application $target.")
        }
    }

    fun openUrl(context: Context, rawUrl: String): DeviceActionResult {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) return DeviceActionResult(false, "No URL provided.")
        val normalized = if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            trimmed
        } else {
            "https://$trimmed"
        }
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(normalized))
        return launchIntent(context, intent, normalized)
    }

    fun webSearch(context: Context, query: String): DeviceActionResult {
        val clean = query.trim()
        if (clean.isEmpty()) return DeviceActionResult(false, "Empty search query.")
        val url = "https://www.google.com/search?q=${Uri.encode(clean)}"
        return openUrl(context, url)
    }

    fun openSetting(context: Context, rawSetting: String): DeviceActionResult {
        val key = rawSetting.trim().lowercase()
        val action = when {
            "wifi" in key || "wi-fi" in key || "internet" in key -> Settings.ACTION_WIFI_SETTINGS
            "bluetooth" in key -> Settings.ACTION_BLUETOOTH_SETTINGS
            "sound" in key || "volume" in key || "audio" in key -> Settings.ACTION_SOUND_SETTINGS
            "display" in key || "brightness" in key -> Settings.ACTION_DISPLAY_SETTINGS
            "battery" in key -> Settings.ACTION_BATTERY_SAVER_SETTINGS
            "location" in key || "gps" in key -> Settings.ACTION_LOCATION_SOURCE_SETTINGS
            "app" in key -> Settings.ACTION_APPLICATION_SETTINGS
            "tts" in key || "speech" in key -> "com.android.settings.TTS_SETTINGS"
            else -> Settings.ACTION_SETTINGS
        }
        val result = launchIntent(context, Intent(action), rawSetting)
        return if (result.launched) result else launchIntent(context, Intent(Settings.ACTION_SETTINGS), "Settings")
    }

    fun tryExecuteLocalCommand(
        context: Context,
        rawQuery: String,
        honorific: String,
    ): Pair<String, DeviceActionResult>? {
        val stripped = rawQuery.trim()
            .replace(Regex("^(hey\\s+|ok\\s+|okay\\s+)?j\\.?a\\.?r\\.?v\\.?i\\.?s\\.?[,:\\s]*", RegexOption.IGNORE_CASE), "")
            .trim()
        val lower = stripped.lowercase()
        return when {
            lower.startsWith("open ") || lower.startsWith("launch ") || lower.startsWith("start ") -> {
                val target = stripped.substringAfter(" ").trim()
                if (target.isEmpty()) return null
                val res = if (target.contains(".") && !target.contains(" ")) {
                    openUrl(context, target)
                } else {
                    openApp(context, target)
                }
                val reply = if (res.launched) {
                    "Opening $target for you now, $honorific."
                } else {
                    res.message ?: "Unable to open $target, $honorific."
                }
                reply to res
            }
            lower.startsWith("search ") || lower.startsWith("google ") -> {
                val q = stripped.substringAfter(" ").trim()
                if (q.isEmpty()) return null
                val res = webSearch(context, q)
                val reply = if (res.launched) {
                    "Searching for $q now, $honorific."
                } else {
                    res.message ?: "Unable to search right now, $honorific."
                }
                reply to res
            }
            else -> null
        }
    }

    private fun launchIntent(context: Context, intent: Intent, label: String): DeviceActionResult {
        return try {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            DeviceActionResult(true, null)
        } catch (e: Exception) {
            Log.w(TAG, "Failed to launch $label", e)
            DeviceActionResult(false, "Unable to open $label on this device.")
        }
    }
}
