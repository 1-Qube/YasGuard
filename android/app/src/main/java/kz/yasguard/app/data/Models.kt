package kz.yasguard.app.data

import org.json.JSONObject

/**
 * Shared data models matching the FastAPI backend's Verdict JSON schema.
 */
enum class Risk {
    LOW, MEDIUM, HIGH;

    companion object {
        fun fromApi(value: String): Risk = when (value.lowercase()) {
            "high" -> HIGH
            "medium" -> MEDIUM
            else -> LOW
        }
    }
}

data class Verdict(
    val risk: Risk,
    val score: Double,
    val scamType: String = "none",
    val tactics: List<String> = emptyList(),
    val evidence: List<String> = emptyList(),
    val explanationEn: String = "",
    val explanationKk: String,
    val explanationRu: String,
    val action: String = "looks_safe",
    val extractedText: String? = null,
    val tierUsed: Int = 0,
    val signals: Map<String, Double> = emptyMap(),
    val offlineFallback: Boolean = false,
) {
    fun explanation(lang: String): String = when (lang) {
        "kk" -> explanationKk
        "en" -> explanationEn.ifBlank { explanationRu }
        else -> explanationRu
    }

    companion object {
        fun fromJson(jsonStr: String): Verdict {
            val o = JSONObject(jsonStr)
            val tacticsArr = o.optJSONArray("tactics")
            val tactics = buildList {
                if (tacticsArr != null) {
                    for (i in 0 until tacticsArr.length()) add(tacticsArr.getString(i))
                }
            }
            val evArr = o.optJSONArray("evidence")
            val evidence = buildList {
                if (evArr != null) {
                    for (i in 0 until evArr.length()) add(evArr.getString(i))
                }
            }
            val sigObj = o.optJSONObject("signals")
            val signals = buildMap {
                if (sigObj != null) {
                    val keys = sigObj.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        put(k, sigObj.optDouble(k, 0.0))
                    }
                }
            }
            val extracted = if (o.isNull("extracted_text")) null else o.optString("extracted_text", "")
                .takeIf { it.isNotBlank() }

            return Verdict(
                risk = Risk.fromApi(o.optString("risk", "low")),
                score = o.optDouble("score", 0.0),
                scamType = o.optString("scam_type", "none"),
                tactics = tactics,
                evidence = evidence,
                explanationEn = o.optString("explanation_en", ""),
                explanationKk = o.optString("explanation_kk", ""),
                explanationRu = o.optString("explanation_ru", ""),
                action = o.optString("action", "looks_safe"),
                extractedText = extracted,
                tierUsed = o.optInt("tier_used", 0),
                signals = signals,
            )
        }
    }
}

data class ContextEvent(
    val unknownCaller: Boolean = true,
    val foreignOrVoip: Boolean = false,
    val reportedNumber: Boolean = false,
    val callDurationSec: Int = 0,
    val bankAppOpenedDuringCall: Boolean = false,
    val bankAppOpenedAfterCall: Boolean = false,
    val otpSmsArrivedDuringCall: Boolean = false,
    val remoteAccessAppOpened: Boolean = false,
    val remoteAccessAppInstalled: Boolean = false,
    val repeatedUnknownCalls: Int = 0,
    val bankAppName: String? = null,
)
