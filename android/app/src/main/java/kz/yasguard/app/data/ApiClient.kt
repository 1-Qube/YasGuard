package kz.yasguard.app.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kz.yasguard.app.ml.OfflineRules
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Talks to the FastAPI AI backend.
 * If the backend is unreachable (offline / laptop disconnected), text & URL checks
 * automatically fall back to our on-device OfflineRules so protection never stops!
 */
class ApiClient(private val baseUrlProvider: () -> String) {

    private val client = OkHttpClient.Builder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    private val jsonType = "application/json; charset=utf-8".toMediaType()

    suspend fun isBackendOnline(): Boolean = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder().url("${baseUrlProvider()}/health").get().build()
            client.newCall(req).execute().use { it.isSuccessful }
        } catch (_: Exception) {
            false
        }
    }

    suspend fun analyzeText(text: String, deepCheck: Boolean = false): Verdict =
        withContext(Dispatchers.IO) {
            try {
                val payload = JSONObject()
                    .put("text", text)
                    .put("source", "android")
                    .put("deep_check", deepCheck)
                    .toString()
                val req = Request.Builder()
                    .url("${baseUrlProvider()}/v1/analyze/text")
                    .post(payload.toRequestBody(jsonType))
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) {
                        val body = resp.body?.string() ?: ""
                        return@withContext Verdict.fromJson(body)
                    }
                }
            } catch (_: Exception) {
                // Fall back to on-device rules below.
            }
            OfflineRules.analyze(text).copy(offlineFallback = true)
        }

    suspend fun analyzeUrl(url: String): Verdict = withContext(Dispatchers.IO) {
        try {
            val payload = JSONObject().put("url", url).toString()
            val req = Request.Builder()
                .url("${baseUrlProvider()}/v1/analyze/url")
                .post(payload.toRequestBody(jsonType))
                .build()
            client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    val body = resp.body?.string() ?: ""
                    return@withContext Verdict.fromJson(body)
                }
            }
        } catch (_: Exception) {
            // Fall back to on-device URL rules below.
        }
        OfflineRules.analyze(url).copy(offlineFallback = true)
    }

    suspend fun analyzePhone(phone: String): Verdict = withContext(Dispatchers.IO) {
        try {
            val payload = JSONObject().put("phone", phone).toString()
            val req = Request.Builder()
                .url("${baseUrlProvider()}/v1/analyze/phone")
                .post(payload.toRequestBody(jsonType))
                .build()
            client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    val body = resp.body?.string() ?: ""
                    return@withContext Verdict.fromJson(body)
                }
            }
        } catch (_: Exception) {
            // Offline structural phone fallback below.
        }
        OfflineRules.analyzePhoneOffline(phone).copy(offlineFallback = true)
    }

    suspend fun analyzeLiveCall(transcript: String, lang: String, durationSec: Int = 30): LiveCallCoaching =
        withContext(Dispatchers.IO) {
            try {
                val payload = JSONObject()
                    .put("transcript", transcript)
                    .put("lang", lang)
                    .put("call_duration_sec", durationSec)
                    .put("unknown_caller", true)
                    .toString()
                val req = Request.Builder()
                    .url("${baseUrlProvider()}/v1/analyze/call_live")
                    .post(payload.toRequestBody(jsonType))
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) {
                        val body = resp.body?.string() ?: ""
                        return@withContext LiveCallCoaching.fromJson(body)
                    }
                }
            } catch (_: Exception) {
                // Instant offline on-device coaching fallback below.
            }
            OfflineRules.analyzeLiveCallOffline(transcript)
        }

    suspend fun analyzeMedia(
        bytes: ByteArray,
        fileName: String,
        mimeType: String,
        isAudio: Boolean,
    ): Result<Verdict> = withContext(Dispatchers.IO) {
        try {
            val endpoint = if (isAudio) "/v1/analyze/audio" else "/v1/analyze/image"
            val body = MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart(
                    "file",
                    fileName,
                    bytes.toRequestBody(mimeType.toMediaType()),
                )
                .build()
            val req = Request.Builder()
                .url("${baseUrlProvider()}$endpoint")
                .post(body)
                .build()
            client.newCall(req).execute().use { resp ->
                val text = resp.body?.string() ?: ""
                if (resp.isSuccessful) {
                    Result.success(Verdict.fromJson(text))
                } else {
                    val detail = runCatching { JSONObject(text).optString("detail") }
                        .getOrNull().orEmpty().ifBlank { "HTTP ${resp.code}" }
                    Result.failure(IllegalStateException(detail))
                }
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun sendFeedback(inputPreview: String, predicted: Risk, userSaysScam: Boolean): Boolean =
        withContext(Dispatchers.IO) {
            try {
                val payload = JSONObject()
                    .put("input_preview", inputPreview.take(400))
                    .put("predicted_risk", predicted.name.lowercase())
                    .put("user_says_is_scam", userSaysScam)
                    .put("note", "Reported from YasGuard Android app")
                    .toString()
                val req = Request.Builder()
                    .url("${baseUrlProvider()}/v1/feedback")
                    .post(payload.toRequestBody(jsonType))
                    .build()
                client.newCall(req).execute().use { it.isSuccessful }
            } catch (_: Exception) {
                false
            }
        }
}
