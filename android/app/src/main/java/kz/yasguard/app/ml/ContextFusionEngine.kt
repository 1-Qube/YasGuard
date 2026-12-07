package kz.yasguard.app.ml

import android.content.Context
import android.content.Intent
import kz.yasguard.app.data.ContextEvent
import kz.yasguard.app.data.Risk
import kz.yasguard.app.data.Verdict
import kz.yasguard.app.ui.InterventionActivity
import org.json.JSONObject
import kotlin.math.exp

/**
 * ON-DEVICE Context Fusion ML Engine.
 *
 * Loads the EXACT Logistic Regression weights trained in Python (backend/ml/train_fusion.py)
 * from assets/fusion_weights.json and runs inference on-device in < 1 ms without network
 * AND without recording any call audio!
 */
object ContextFusionEngine {

    private var intercept: Double = -9.7677
    private var weights: Map<String, Double> = emptyMap()
    private var highThreshold: Double = 0.70
    private var mediumThreshold: Double = 0.42
    private var loaded: Boolean = false

    // Live session state tracked across CallScreeningService, NotificationListener & UsageStats
    @Volatile var callActive: Boolean = false
    @Volatile var callStartMs: Long = 0L
    @Volatile var lastCallEndMs: Long = 0L
    @Volatile var unknownCaller: Boolean = false
    @Volatile var foreignOrVoip: Boolean = false
    @Volatile var reportedNumber: Boolean = false
    @Volatile var otpArrivedDuringCall: Boolean = false
    @Volatile var lastInterventionMs: Long = 0L

    private val featureLabelsRu = mapOf(
        "unknown_caller" to "Звонок с незнакомого номера",
        "foreign_or_voip" to "Иностранный номер или звонок WhatsApp/Telegram",
        "reported_number" to "Номер в базе жалоб на мошенников",
        "long_call" to "Долгий разговор с незнакомцем",
        "bank_app_opened_during_call" to "Открыт банк во время звонка",
        "bank_app_opened_after_call" to "Открыт банк сразу после звонка",
        "otp_sms_arrived_during_call" to "Во время звонка пришёл SMS-код",
        "remote_access_app_opened" to "Открыто приложение удалённого доступа",
        "remote_access_app_installed" to "Установлено приложение удалённого доступа",
        "unknown_x_bank_during" to "Незнакомый звонок + открыт банк",
        "unknown_x_otp" to "Незнакомый звонок + пришёл SMS-код",
        "unknown_x_remote" to "Незнакомый звонок + удалённый доступ",
    )

    fun ensureLoaded(context: Context) {
        if (loaded) return
        try {
            val raw = context.applicationContext.assets
                .open("fusion_weights.json")
                .bufferedReader()
                .use { it.readText() }
            val json = JSONObject(raw)
            intercept = json.optDouble("intercept", intercept)
            val wObj = json.getJSONObject("weights")
            val map = mutableMapOf<String, Double>()
            val keys = wObj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                map[k] = wObj.getDouble(k)
            }
            weights = map
            json.optJSONObject("thresholds")?.let {
                mediumThreshold = it.optDouble("medium", 0.42)
                highThreshold = it.optDouble("high", 0.70)
            }
            loaded = true
        } catch (_: Exception) {
            // Keep safe defaults
        }
    }

    fun onCallStarted(isUnknown: Boolean, isForeignOrVoip: Boolean, isReported: Boolean = false) {
        callActive = true
        callStartMs = System.currentTimeMillis()
        unknownCaller = isUnknown
        foreignOrVoip = isForeignOrVoip
        reportedNumber = isReported
        otpArrivedDuringCall = false
    }

    fun onCallEnded() {
        if (callActive) {
            callActive = false
            lastCallEndMs = System.currentTimeMillis()
        }
    }

    fun onOtpArrived(context: Context) {
        if (callActive) {
            otpArrivedDuringCall = true
            evaluateCurrentSession(context, appName = null, isRemoteApp = false)
        }
    }

    /** Called by GuardForegroundService when Kaspi/Halyk/AnyDesk is opened during/after a call. */
    fun onSensitiveAppOpened(context: Context, appName: String, isRemoteApp: Boolean) {
        evaluateCurrentSession(context, appName = appName, isRemoteApp = isRemoteApp)
    }

    fun isWithinCallWindow(): Boolean {
        if (callActive) return true
        val elapsedAfter = System.currentTimeMillis() - lastCallEndMs
        return lastCallEndMs > 0L && elapsedAfter in 0..180_000L // 3 minutes after call
    }

    private fun evaluateCurrentSession(context: Context, appName: String?, isRemoteApp: Boolean) {
        if (!isWithinCallWindow()) return
        val now = System.currentTimeMillis()
        // Cooldown: don't spam the STOP screen more than once every 45 seconds
        if (now - lastInterventionMs < 45_000L) return

        val durSec = if (callActive) {
            ((now - callStartMs) / 1000L).toInt().coerceAtLeast(1)
        } else {
            ((lastCallEndMs - callStartMs) / 1000L).toInt().coerceAtLeast(1)
        }
        val event = ContextEvent(
            unknownCaller = unknownCaller,
            foreignOrVoip = foreignOrVoip,
            reportedNumber = reportedNumber,
            callDurationSec = durSec,
            bankAppOpenedDuringCall = callActive && appName != null && !isRemoteApp,
            bankAppOpenedAfterCall = !callActive && appName != null && !isRemoteApp,
            otpSmsArrivedDuringCall = otpArrivedDuringCall,
            remoteAccessAppOpened = isRemoteApp,
            bankAppName = appName,
        )
        val verdict = score(context, event)
        if (verdict.risk == Risk.HIGH) {
            lastInterventionMs = now
            launchIntervention(context, verdict)
        }
    }

    fun score(context: Context, ev: ContextEvent): Verdict {
        ensureLoaded(context)
        val unk = if (ev.unknownCaller) 1.0 else 0.0
        val bankDuring = if (ev.bankAppOpenedDuringCall) 1.0 else 0.0
        val otp = if (ev.otpSmsArrivedDuringCall) 1.0 else 0.0
        val remote = if (ev.remoteAccessAppOpened || ev.remoteAccessAppInstalled) 1.0 else 0.0

        val feats = mapOf(
            "unknown_caller" to unk,
            "foreign_or_voip" to if (ev.foreignOrVoip) 1.0 else 0.0,
            "reported_number" to if (ev.reportedNumber) 1.0 else 0.0,
            "long_call" to (ev.callDurationSec / 300.0).coerceIn(0.0, 1.0),
            "bank_app_opened_during_call" to bankDuring,
            "bank_app_opened_after_call" to if (ev.bankAppOpenedAfterCall) 1.0 else 0.0,
            "otp_sms_arrived_during_call" to otp,
            "remote_access_app_opened" to if (ev.remoteAccessAppOpened) 1.0 else 0.0,
            "remote_access_app_installed" to if (ev.remoteAccessAppInstalled) 1.0 else 0.0,
            "repeated_unknown_calls" to (ev.repeatedUnknownCalls / 3.0).coerceIn(0.0, 1.0),
            "unknown_x_bank_during" to unk * bankDuring,
            "unknown_x_otp" to unk * otp,
            "unknown_x_remote" to unk * remote,
        )

        var z = intercept
        val contribs = mutableListOf<Pair<String, Double>>()
        for ((name, value) in feats) {
            val c = (weights[name] ?: 0.0) * value
            z += c
            if (value > 0.0 && c > 0.15) {
                contribs += name to c
            }
        }
        val prob = 1.0 / (1.0 + exp(-z.coerceIn(-20.0, 20.0)))
        val risk = when {
            prob >= highThreshold -> Risk.HIGH
            prob >= mediumThreshold -> Risk.MEDIUM
            else -> Risk.LOW
        }
        val evidence = buildList {
            if (!ev.bankAppName.isNullOrBlank()) add("Приложение: ${ev.bankAppName}")
            contribs.sortedByDescending { it.second }.forEach { (k, _) ->
                featureLabelsRu[k]?.let { add(it) }
            }
        }
        return Verdict(
            risk = risk,
            score = prob,
            scamType = if (remote > 0) "remote_access" else "fake_bank_security",
            tactics = listOf("coerced_transfer"),
            evidence = evidence.take(5),
            explanationEn = "Stop! Never transfer money or read SMS codes aloud during a call with a stranger. Hang up and call a family member you trust.",
            explanationKk = "ТОҚТАҢЫЗ! Бейтаныс адаммен сөйлесіп тұрғанда ақша аудармаңыз және SMS кодты айтпаңыз. Тұтқаны қойып, туысыңызға қоңырау шалыңыз!",
            explanationRu = "СТОП! Не переводите деньги и не диктуйте SMS-коды во время звонка с незнакомцем. Положите трубку и позвоните родным!",
            action = "hang_up_and_call_family",
            tierUsed = 1,
            signals = mapOf("on_device_context_fusion_ml" to (prob * 100).toInt() / 100.0),
        )
    }

    /** Launches the full-screen red STOP warning (also used by the Demo Simulator button!). */
    fun launchIntervention(context: Context, verdict: Verdict) {
        val intent = Intent(context.applicationContext, InterventionActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            putExtra("score", verdict.score)
            putExtra("explanation_kk", verdict.explanationKk)
            putExtra("explanation_ru", verdict.explanationRu)
            putStringArrayListExtra("evidence", ArrayList(verdict.evidence))
        }
        context.applicationContext.startActivity(intent)
    }
}
