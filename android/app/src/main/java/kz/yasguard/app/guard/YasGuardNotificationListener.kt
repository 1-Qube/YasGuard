package kz.yasguard.app.guard

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationCompat
import kz.yasguard.app.data.Prefs
import kz.yasguard.app.data.Risk
import kz.yasguard.app.data.Verdict
import kz.yasguard.app.ml.ContextFusionEngine
import kz.yasguard.app.ml.OfflineRules
import kz.yasguard.app.ui.MainActivity

/**
 * Monitors incoming notifications from SMS, WhatsApp, Telegram, and Instagram with ONE permission.
 *
 * Does three things completely privately on-device:
 *   1. Detects incoming WhatsApp/Telegram voice calls -> notifies ContextFusionEngine.
 *   2. Detects incoming SMS/bank OTP codes during a call -> notifies ContextFusionEngine.
 *   3. Runs on-device OfflineRules on incoming messages -> warns the elderly user if risky!
 */
class YasGuardNotificationListener : NotificationListenerService() {

    private val recentHashes = LinkedHashSet<Int>()

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        sbn ?: return
        val pkg = sbn.packageName ?: return
        if (pkg == packageName) return // never inspect our own alerts

        val extras = sbn.notification?.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
        val text = (bigText ?: extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()).orEmpty()
        val combined = "$title $text".trim()
        if (combined.length < 4) return

        // 1. Detect WhatsApp / Telegram incoming voice calls (scammers' #1 vector in KZ!)
        if (pkg in BankAppCatalog.VOIP_CALL_PACKAGES) {
            val isCall = sbn.notification.category == Notification.CATEGORY_CALL ||
                Regex("входящий|звонок|қоңырау|incoming.*call|voice call", RegexOption.IGNORE_CASE)
                    .containsMatchIn(combined)
            if (isCall) {
                // Unknown check: unsaved callers in WhatsApp/Telegram show a phone number as title
                val looksUnsavedNumber = Regex("^\\+?\\d[\\d\\s()-]{6,}$").matches(title.trim())
                ContextFusionEngine.onCallStarted(
                    isUnknown = looksUnsavedNumber,
                    isForeignOrVoip = true,
                )
                return
            }
        }

        // 2. Detect OTP SMS / bank push code arriving during a call (feeds Context Fusion!)
        if (OfflineRules.looksLikeOtpNotification(combined)) {
            ContextFusionEngine.onOtpArrived(applicationContext)
        }

        // 3. Screen incoming messages from SMS / WhatsApp / Telegram / Instagram
        if (pkg !in BankAppCatalog.MESSENGER_PACKAGES) return

        val hash = combined.hashCode()
        if (!recentHashes.add(hash)) return
        if (recentHashes.size > 100) recentHashes.remove(recentHashes.first())

        val verdict = OfflineRules.analyze(combined)
        if (verdict.risk == Risk.HIGH || verdict.risk == Risk.MEDIUM) {
            showScamAlertNotification(verdict, combined, title.ifBlank { pkg })
        }
    }

    private fun showScamAlertNotification(verdict: Verdict, originalText: String, sender: String) {
        val channelId = "yasguard_scam_alerts"
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val ch = NotificationChannel(
            channelId,
            "Предупреждения о мошенниках",
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = "Предупреждения о подозрительных сообщениях в SMS, WhatsApp и Telegram"
        }
        nm.createNotificationChannel(ch)

        val lang = Prefs(this).language
        val title = if (verdict.risk == Risk.HIGH) {
            when (lang) {
                "kk" -> "Pause. — Алаяқтық болуы мүмкін ($sender)"
                "ru" -> "Pause. — Похоже на обман ($sender)"
                else -> "Pause. — Possible scam ($sender)"
            }
        } else {
            when (lang) {
                "kk" -> "Pause. — Абай болыңыз ($sender)"
                "ru" -> "Pause. — Будьте осторожны ($sender)"
                else -> "Pause. — Be careful ($sender)"
            }
        }

        val openIntent = Intent(this, MainActivity::class.java).apply {
            action = Intent.ACTION_SEND
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, originalText)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        val pi = PendingIntent.getActivity(
            this,
            originalText.hashCode(),
            openIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        val notif = NotificationCompat.Builder(this, channelId)
            .setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setContentTitle(title)
            .setContentText(verdict.explanation(lang))
            .setStyle(NotificationCompat.BigTextStyle().bigText(verdict.explanation(lang)))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()

        nm.notify(originalText.hashCode(), notif)
    }
}
