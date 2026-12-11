package kz.yasguard.app.guard

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer

/**
 * Opt-in speakerphone speech transcriber for Pause. Live Call Co-Pilot.
 *
 * Only runs while the user explicitly turns on "Start Live Listen" on Screen 04 -> Live Co-Pilot.
 * Zero audio files are ever recorded or uploaded; transcribed phrases are checked locally / via cache.
 */
class LiveCallSpeechHelper(private val context: Context) {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var active = false
    private var currentLocale = "en-US"
    private var onPartialCb: ((String) -> Unit)? = null
    private var onFinalCb: ((String) -> Unit)? = null
    private var onErrorCb: ((String) -> Unit)? = null

    fun start(
        lang: String,
        onPartial: (String) -> Unit,
        onFinal: (String) -> Unit,
        onError: (String) -> Unit,
    ) {
        mainHandler.post {
            if (!SpeechRecognizer.isRecognitionAvailable(context)) {
                onError("On-device speech recognition is unavailable on this phone. You can type or run Demo below.")
                return@post
            }
            currentLocale = when (lang) {
                "kk" -> "kk-KZ"
                "ru" -> "ru-RU"
                else -> "en-US"
            }
            onPartialCb = onPartial
            onFinalCb = onFinal
            onErrorCb = onError
            active = true
            startSingleCycle()
        }
    }

    private fun startSingleCycle() {
        if (!active) return
        try {
            recognizer?.destroy()
            val sr = SpeechRecognizer.createSpeechRecognizer(context)
            recognizer = sr
            sr.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {}
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {}
                override fun onEvent(eventType: Int, params: Bundle?) {}

                override fun onPartialResults(partialResults: Bundle?) {
                    val text = partialResults
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                        ?.trim()
                        .orEmpty()
                    if (text.isNotEmpty()) onPartialCb?.invoke(text)
                }

                override fun onResults(results: Bundle?) {
                    val text = results
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                        ?.trim()
                        .orEmpty()
                    if (text.isNotEmpty()) onFinalCb?.invoke(text)
                    if (active) mainHandler.postDelayed({ startSingleCycle() }, 220)
                }

                override fun onError(error: Int) {
                    if (!active) return
                    when (error) {
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                            active = false
                            onErrorCb?.invoke("Microphone permission is needed for Live Listen.")
                        }
                        SpeechRecognizer.ERROR_NO_MATCH,
                        SpeechRecognizer.ERROR_SPEECH_TIMEOUT,
                        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> {
                            // Normal silence between caller sentences -> keep listening seamlessly
                            mainHandler.postDelayed({ startSingleCycle() }, 350)
                        }
                        else -> {
                            mainHandler.postDelayed({ startSingleCycle() }, 700)
                        }
                    }
                }
            })

            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, currentLocale)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            }
            sr.startListening(intent)
        } catch (e: Exception) {
            active = false
            onErrorCb?.invoke(e.message ?: "Could not start speech listener.")
        }
    }

    fun stop() {
        mainHandler.post {
            active = false
            try {
                recognizer?.stopListening()
                recognizer?.cancel()
                recognizer?.destroy()
            } catch (_: Exception) {
            }
            recognizer = null
        }
    }
}
