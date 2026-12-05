package kz.yasguard.app.guard

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kz.yasguard.app.ml.ContextFusionEngine
import kz.yasguard.app.ui.MainActivity

/**
 * Lightweight background guard for Context Fusion.
 *
 * Watches ONLY TWO privacy-safe OS signals (NO audio recording, NO keylogging):
 *   1. Whether a phone or WhatsApp/Telegram call is active (via AudioManager.mode).
 *   2. During or within 3 minutes after an unknown call, checks UsageStatsManager for
 *      Kazakh banking apps (Kaspi, Halyk, Freedom...) or remote-access apps (AnyDesk, RustDesk).
 *
 * When ContextFusionEngine's on-device ML score crosses 0.70 -> pops the red STOP screen!
 */
class GuardForegroundService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var lastDetectedApp: String? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startAsForeground()
        ContextFusionEngine.ensureLoaded(applicationContext)
        startMonitoringLoop()
        return START_STICKY
    }

    private fun startAsForeground() {
        val channelId = "yasguard_guard_running"
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(
            NotificationChannel(
                channelId,
                "YasGuard защита активна",
                NotificationManager.IMPORTANCE_LOW,
            )
        )
        val openApp = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notif: Notification = NotificationCompat.Builder(this, channelId)
            .setSmallIcon(android.R.drawable.ic_lock_lock)
            .setContentTitle("🛡️ YasGuard защищает вас")
            .setContentText("Защита от мошенников во время звонков и в сообщениях включена")
            .setOngoing(true)
            .setContentIntent(openApp)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(1001, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(1001, notif)
        }
    }

    private fun startMonitoringLoop() {
        scope.launch {
            val audio = getSystemService(Context.AUDIO_SERVICE) as AudioManager
            var wasInCall = false

            while (isActive) {
                val mode = audio.mode
                val inCallNow = mode == AudioManager.MODE_IN_CALL ||
                    mode == AudioManager.MODE_IN_COMMUNICATION

                if (inCallNow && !wasInCall && !ContextFusionEngine.callActive) {
                    // Fallback if CallScreeningService didn't fire (e.g. VoIP call without notification)
                    ContextFusionEngine.onCallStarted(
                        isUnknown = true,
                        isForeignOrVoip = mode == AudioManager.MODE_IN_COMMUNICATION,
                    )
                } else if (!inCallNow && wasInCall) {
                    ContextFusionEngine.onCallEnded()
                    lastDetectedApp = null
                }
                wasInCall = inCallNow

                // Battery-friendly: only inspect foreground app during/right after a call
                if (ContextFusionEngine.isWithinCallWindow()) {
                    val fgPkg = getForegroundPackage()
                    if (fgPkg != null && fgPkg != lastDetectedApp) {
                        val bankName = BankAppCatalog.BANK_APPS[fgPkg]
                        val remoteName = BankAppCatalog.REMOTE_ACCESS_APPS[fgPkg]
                        if (bankName != null) {
                            lastDetectedApp = fgPkg
                            ContextFusionEngine.onSensitiveAppOpened(
                                applicationContext,
                                appName = bankName,
                                isRemoteApp = false,
                            )
                        } else if (remoteName != null) {
                            lastDetectedApp = fgPkg
                            ContextFusionEngine.onSensitiveAppOpened(
                                applicationContext,
                                appName = remoteName,
                                isRemoteApp = true,
                            )
                        }
                    }
                }
                delay(1500L)
            }
        }
    }

    private fun getForegroundPackage(): String? {
        val usm = getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager ?: return null
        val end = System.currentTimeMillis()
        val begin = end - 10_000L
        return try {
            val events = usm.queryEvents(begin, end)
            val event = UsageEvents.Event()
            var latestPkg: String? = null
            while (events.hasNextEvent()) {
                events.getNextEvent(event)
                if (event.eventType == UsageEvents.Event.ACTIVITY_RESUMED) {
                    latestPkg = event.packageName
                }
            }
            latestPkg
        } catch (_: Exception) {
            null
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
