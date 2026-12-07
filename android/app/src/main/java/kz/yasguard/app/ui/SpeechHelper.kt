package kz.yasguard.app.ui

import android.content.Context
import android.speech.tts.TextToSpeech
import java.util.Locale

/**
 * Reads verdicts and STOP warnings aloud for elderly users who may have trouble reading small text.
 * Supports Russian ("ru") and Kazakh ("kk", falling back to Russian if no Kazakh TTS voice is installed).
 */
class SpeechHelper(context: Context) {
    private var tts: TextToSpeech? = null
    private var ready = false
    private var pendingText: String? = null
    private var pendingLang: String = "ru"

    init {
        tts = TextToSpeech(context.applicationContext) { status ->
            ready = (status == TextToSpeech.SUCCESS)
            if (ready) {
                tts?.setSpeechRate(0.90f) // slightly slower and clearer for elderly listeners
                pendingText?.let { text ->
                    speak(text, pendingLang)
                    pendingText = null
                }
            }
        }
    }

    fun speak(text: String, lang: String) {
        if (text.isBlank()) return
        if (!ready) {
            pendingText = text
            pendingLang = lang
            return
        }
        val engine = tts ?: return
        val target = when (lang) {
            "kk" -> Locale("kk", "KZ")
            "en" -> Locale.US
            else -> Locale("ru", "RU")
        }
        val res = engine.setLanguage(target)
        if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
            engine.setLanguage(Locale("ru", "RU"))
        }
        engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, "yasguard_utterance")
    }

    fun stop() {
        tts?.stop()
    }

    fun shutdown() {
        tts?.stop()
        tts?.shutdown()
        tts = null
    }
}
