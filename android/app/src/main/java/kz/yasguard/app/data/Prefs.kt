package kz.yasguard.app.data

import android.content.Context
import android.content.SharedPreferences

/**
 * Simple local preferences stored on the elderly user's phone.
 * No account or cloud login is required!
 */
class Prefs(context: Context) {
    private val sp: SharedPreferences =
        context.applicationContext.getSharedPreferences("yasguard_prefs", Context.MODE_PRIVATE)

    /** UI and voice language: "en" (English), "ru" (Russian), or "kk" (Kazakh). */
    var language: String
        get() = sp.getString("lang", "en") ?: "en"
        set(value) = sp.edit().putString("lang", value).apply()

    /** Saved family guardian name (e.g. "Arman"). */
    var familyName: String
        get() = sp.getString("family_name", "Arman") ?: "Arman"
        set(value) = sp.edit().putString("family_name", value.trim()).apply()

    /** Saved family guardian phone number for 1-tap Call and SOS SMS. */
    var familyPhone: String
        get() = sp.getString("family_phone", "") ?: ""
        set(value) = sp.edit().putString("family_phone", value.trim()).apply()

    /**
     * Backend URL.
     * - Default points to the Pause. Railway HTTPS server (works anywhere on Wi-Fi / 4G).
     * - For local USB testing (adb reverse tcp:8000 tcp:8000), change to "http://127.0.0.1:8000".
     * - On Android Emulator, change to "http://10.0.2.2:8000".
     */
    var backendUrl: String
        get() = sp.getString("backend_url", "https://pause-api-production-5b5d3600.up.railway.app")
            ?: "https://pause-api-production-5b5d3600.up.railway.app"
        set(value) = sp.edit().putString("backend_url", value.trim().trimEnd('/')).apply()

    /** Whether automatic TTS voice readout is enabled on verdicts. */
    var autoSpeak: Boolean
        get() = sp.getBoolean("auto_speak", true)
        set(value) = sp.edit().putBoolean("auto_speak", value).apply()
}
