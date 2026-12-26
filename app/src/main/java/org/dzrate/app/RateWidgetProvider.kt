package org.dzrate.app

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.widget.RemoteViews
import org.dzrate.app.core.Dashboard
import org.dzrate.app.core.FeatureCalc
import org.dzrate.app.core.Logic
import org.dzrate.app.core.Strings
import org.dzrate.app.ui.Theme

/** Home-screen widget with gold and main FX reference prices. */
class RateWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        val pending = goAsync()
        val appContext = context.applicationContext
        val ids = appWidgetIds.copyOf()
        val finish = {
            try {
                pending.finish()
            } catch (_: Exception) {
            }
        }
        try {
            Thread {
                val dash = try {
                    val dir = appContext.filesDir.absolutePath
                    val settings = Theme.loadSettings("$dir/settings.json")
                    Strings.setLanguage(settings["language"] as? String)
                    Logic.loadDashboard("$dir/rates.db")
                } catch (_: Throwable) {
                    null
                }
                try {
                    Handler(Looper.getMainLooper()).post {
                        try {
                            if (dash != null) updateAll(appContext, dash, ids)
                        } catch (_: Throwable) {
                        } finally {
                            finish()
                        }
                    }
                } catch (_: Throwable) {
                    finish()
                }
            }.apply {
                isDaemon = true
                name = "dzrate-widget-load"
                start()
            }
        } catch (_: Throwable) {
            finish()
        }
    }

    companion object {
        fun updateAll(context: Context, dashboard: Dashboard, ids: IntArray? = null) {
            if (Looper.myLooper() != Looper.getMainLooper()) {
                Handler(Looper.getMainLooper()).post {
                    try {
                        updateAll(context, dashboard, ids)
                    } catch (_: Exception) {
                    }
                }
                return
            }
            val manager = AppWidgetManager.getInstance(context)
            val target = ids ?: try {
                manager.getAppWidgetIds(ComponentName(context, RateWidgetProvider::class.java))
            } catch (_: Exception) {
                IntArray(0)
            }
            if (target.isEmpty()) return
            val views = buildViews(context, dashboard)
            for (id in target) manager.updateAppWidget(id, views)
        }

        fun buildViews(context: Context, dashboard: Dashboard): RemoteViews {
            val data = FeatureCalc.widgetData(dashboard)
            val rv = RemoteViews(context.packageName, R.layout.widget_rates)
            rv.setTextViewText(
                R.id.widget_updated,
                if (data.empty) Strings.t("No data") else Strings.t("Updated") + " · " + data.updated
            )
            rv.setTextViewText(R.id.widget_gold24, data.gold24)
            rv.setTextViewText(R.id.widget_gold21, data.gold21)
            rv.setTextViewText(R.id.widget_gold18, data.gold18)
            rv.setTextViewText(R.id.widget_eur, "EUR  " + data.eur)
            rv.setTextViewText(R.id.widget_usd, "USD  " + data.usd)
            val intent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            val pending = PendingIntent.getActivity(context, 0, intent, flags)
            rv.setOnClickPendingIntent(R.id.widget_root, pending)
            return rv
        }
    }
}
