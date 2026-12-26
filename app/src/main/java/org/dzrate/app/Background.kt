package org.dzrate.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import org.dzrate.app.core.Logic
import org.dzrate.app.core.Strings
import org.dzrate.app.ui.Theme
import java.util.concurrent.atomic.AtomicInteger

/** Shared local-notification helpers used by both the UI and background sync. */
object RateNotifications {
    const val CHANNEL_ID = "dz_rate_alerts"
    const val ID_ALERT = 1001
    const val ID_TEST = 1002

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= 26) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID, Strings.t("Rate alerts"), NotificationManager.IMPORTANCE_DEFAULT
                ).apply {
                    description = Strings.t("Local alerts when daily move thresholds trigger")
                }
                nm.createNotificationChannel(channel)
            }
        }
    }

    fun allowed(context: Context): Boolean {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (!nm.areNotificationsEnabled()) return false
        if (Build.VERSION.SDK_INT >= 33) {
            return context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        }
        return true
    }

    fun send(context: Context, title: String, body: String, id: Int): Boolean {
        if (!allowed(context)) return false
        ensureChannel(context)
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val piFlags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val pending = PendingIntent.getActivity(context, id, intent, piFlags)
        val builder = if (Build.VERSION.SDK_INT >= 26) {
            Notification.Builder(context, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(context)
        }
        builder.setSmallIcon(R.drawable.ic_stat_notify)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(Notification.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setContentIntent(pending)
            .setWhen(System.currentTimeMillis())
        return try {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.notify(id, builder.build())
            true
        } catch (_: Exception) {
            false
        }
    }
}

/** Periodic background sync through JobScheduler (no third-party scheduler libs). */
object AutoSync {
    const val JOB_ID = 4107
    val ALLOWED_HOURS = listOf(6, 12, 24)
    const val DEFAULT_HOURS = 12

    fun hoursFrom(settings: Map<String, Any?>): Int {
        val raw = settings["auto_sync_hours"]
        val value = when (raw) {
            is Number -> raw.toInt()
            is String -> raw.toIntOrNull()
            else -> null
        }
        return if (value != null && value in ALLOWED_HOURS) value else DEFAULT_HOURS
    }

    fun enabledFrom(settings: Map<String, Any?>): Boolean =
        settings["auto_sync"] as? Boolean ?: true

    fun apply(context: Context, enabled: Boolean, hours: Int) {
        val js = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler ?: return
        if (!enabled) {
            js.cancel(JOB_ID)
            return
        }
        val safeHours = if (hours in ALLOWED_HOURS) hours else DEFAULT_HOURS
        val interval = safeHours * 60L * 60L * 1000L
        val existing = try {
            js.getPendingJob(JOB_ID)
        } catch (_: Exception) {
            null
        }
        if (existing != null && existing.intervalMillis == interval) return
        val component = ComponentName(context, BackgroundJobService::class.java)
        val info = JobInfo.Builder(JOB_ID, component)
            .setPeriodic(interval)
            .setPersisted(true)
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
            .build()
        try {
            js.schedule(info)
        } catch (_: Exception) {
        }
    }
}

class BackgroundJobService : JobService() {
    private val running = AtomicInteger(0)

    override fun onStartJob(params: JobParameters): Boolean {
        val context = applicationContext
        if (running.incrementAndGet() > 1) {
            running.decrementAndGet()
            jobFinished(params, false)
            return false
        }
        Thread {
            var ok = false
            try {
                val dir = context.filesDir.absolutePath
                val dbPath = "$dir/rates.db"
                val backupDir = "$dir/backups"
                val settingsPath = "$dir/settings.json"
                val alertsPath = "$dir/alerts.json"
                val settings = Theme.loadSettings(settingsPath)
                Strings.setLanguage(settings["language"] as? String)
                val summary = Logic.sync(dbPath, backupDir = backupDir)
                ok = summary.ok
                val alerts = Logic.loadAlerts(alertsPath)
                val dash = Logic.loadDashboard(dbPath, alertsCfg = alerts)
                RateWidgetProvider.updateAll(context, dash)
                // Never notify from a failed/degraded sync run; keep saved data untouched.
                if (summary.ok && (settings["notify"] as? Boolean ?: false)) {
                    val list = dash.alerts
                    if (list.isNotEmpty()) {
                        val sig = list.joinToString("|")
                        if (sig != (settings["notify_sig"] as? String ?: "")) {
                            settings["notify_sig"] = sig
                            Theme.saveSettings(settingsPath, settings)
                            var body = list[0]
                            if (list.size > 1) body += "  (+${list.size - 1} more)"
                            RateNotifications.send(
                                context, Strings.t("DZ Rate"), body, RateNotifications.ID_ALERT
                            )
                        }
                    }
                }
            } catch (_: Exception) {
                ok = false
            } finally {
                running.decrementAndGet()
            }
            Handler(Looper.getMainLooper()).post {
                try {
                    jobFinished(params, false)
                } catch (_: Exception) {
                }
            }
        }.apply {
            isDaemon = true
            name = "dzrate-job-sync"
            start()
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean = true
}

/** Re-applies the periodic job after reboot when background sync is enabled. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != Intent.ACTION_BOOT_COMPLETED) return
        try {
            val settingsPath = "${context.filesDir.absolutePath}/settings.json"
            val settings = Theme.loadSettings(settingsPath)
            AutoSync.apply(
                context,
                AutoSync.enabledFrom(settings),
                AutoSync.hoursFrom(settings)
            )
        } catch (_: Exception) {
        }
    }
}
