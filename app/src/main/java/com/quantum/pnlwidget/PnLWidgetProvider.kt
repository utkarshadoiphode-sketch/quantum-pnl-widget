package com.quantum.pnlwidget

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.PowerManager
import android.view.View
import android.widget.RemoteViews
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

class PnLWidgetProvider : AppWidgetProvider() {

    companion object {
        const val ACTION_MANUAL_REFRESH = "com.quantum.pnlwidget.ACTION_MANUAL_REFRESH"
        const val ACTION_AUTO_REFRESH = "com.quantum.pnlwidget.ACTION_AUTO_REFRESH"
        private val executor = Executors.newSingleThreadExecutor()

        private val COLOR_GREEN = Color.parseColor("#34D399")
        private val COLOR_RED = Color.parseColor("#FB7185")
        private val COLOR_NEUTRAL = Color.parseColor("#CBD5E1")
        private val COLOR_LIVE_TEXT = Color.parseColor("#6EE7B7")
        private val COLOR_DEMO_TEXT = Color.parseColor("#67E8F9")

        private fun pnlColor(v: Double): Int = when {
            v > 0.0 -> COLOR_GREEN
            v < 0.0 -> COLOR_RED
            else -> COLOR_NEUTRAL
        }

        fun triggerImmediateRefresh(context: Context, manual: Boolean) {
            val appCtx = context.applicationContext
            val mgr = AppWidgetManager.getInstance(appCtx)
            val ids = mgr.getAppWidgetIds(ComponentName(appCtx, PnLWidgetProvider::class.java))
            if (ids == null || ids.isEmpty()) return

            if (manual) {
                showSyncingState(appCtx, mgr, ids)
            }

            executor.execute {
                fetchAndRender(appCtx, mgr, ids)
                RefreshScheduler.scheduleNext(appCtx)
            }
        }

        private fun buildBaseViews(context: Context): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_pnl)

            // Tap refresh pill -> immediate live refresh
            val refreshIntent = Intent(context, PnLWidgetProvider::class.java).apply {
                action = ACTION_MANUAL_REFRESH
            }
            val refreshPi = PendingIntent.getBroadcast(
                context,
                8001,
                refreshIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.btn_refresh, refreshPi)

            // Tap widget body -> open built-in full Dashboard
            val openDashIntent = Intent(context, MainActivity::class.java).apply {
                putExtra("open_dashboard", true)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val openDashPi = PendingIntent.getActivity(
                context,
                8002,
                openDashIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_root, openDashPi)
            return views
        }

        private fun showSyncingState(
            context: Context,
            mgr: AppWidgetManager,
            ids: IntArray
        ) {
            val views = buildBaseViews(context)
            views.setTextViewText(R.id.tv_updated, "Syncing...")
            for (id in ids) {
                mgr.partiallyUpdateAppWidget(id, views)
            }
        }

        fun fetchAndRender(
            context: Context,
            mgr: AppWidgetManager,
            ids: IntArray
        ): String {
            val baseUrl = Prefs.getBaseUrl(context)
            if (baseUrl.isBlank()) {
                val views = buildBaseViews(context)
                views.setTextViewText(R.id.tv_updated, "Set URL")
                views.setTextViewText(R.id.tv_acc1_name, "Tap to configure")
                views.setTextViewText(R.id.tv_acc1_sub, "Open Quantum P/L app")
                views.setTextViewText(R.id.tv_acc1_curr, "-")
                views.setTextViewText(R.id.tv_acc1_closed, "-")
                views.setViewVisibility(R.id.row_acc2, View.GONE)
                for (id in ids) mgr.updateAppWidget(id, views)
                return "Server URL not configured"
            }

            return try {
                val endpoint = "$baseUrl/api/pnl_widget?ts=${System.currentTimeMillis()}"
                val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 6000
                    readTimeout = 6000
                    useCaches = false
                    setRequestProperty("Cache-Control", "no-cache")
                }
                val code = conn.responseCode
                if (code != 200) {
                    throw RuntimeException("HTTP $code")
                }
                val body = BufferedReader(InputStreamReader(conn.inputStream)).use { it.readText() }
                conn.disconnect()

                Prefs.setLastJson(context, body)
                renderFromJson(context, mgr, ids, body, null)
                "OK"
            } catch (e: Exception) {
                val cached = Prefs.getLastJson(context)
                val errNote = "Offline"
                if (cached != null) {
                    renderFromJson(context, mgr, ids, cached, errNote)
                } else {
                    val views = buildBaseViews(context)
                    views.setTextViewText(R.id.tv_updated, errNote)
                    for (id in ids) mgr.updateAppWidget(id, views)
                }
                "Error: ${e.message}"
            }
        }

        private fun renderFromJson(
            context: Context,
            mgr: AppWidgetManager,
            ids: IntArray,
            rawJson: String,
            overrideStatus: String?
        ) {
            val json = JSONObject(rawJson)
            val views = buildBaseViews(context)

            val mode = json.optString("trade_mode", "LIVE").uppercase()
            val updatedIst = json.optString("updated_ist", "").replace(" IST", "")
            views.setTextViewText(R.id.tv_title, "QUANTUM")

            if (mode == "DEMO") {
                views.setTextViewText(R.id.tv_mode_pill, "● DEMO")
                views.setTextColor(R.id.tv_mode_pill, COLOR_DEMO_TEXT)
                views.setInt(R.id.tv_mode_pill, "setBackgroundResource", R.drawable.widget_pill_demo)
            } else {
                views.setTextViewText(R.id.tv_mode_pill, "● LIVE")
                views.setTextColor(R.id.tv_mode_pill, COLOR_LIVE_TEXT)
                views.setInt(R.id.tv_mode_pill, "setBackgroundResource", R.drawable.widget_pill_live)
            }

            views.setTextViewText(R.id.tv_updated, overrideStatus ?: updatedIst)

            val accounts = json.optJSONArray("accounts")
            if (accounts != null && accounts.length() >= 1) {
                val a1 = accounts.getJSONObject(0)
                val paused1 = if (!a1.optBoolean("enabled", true)) " ⏸" else ""
                val open1 = a1.optInt("open_count", 0)
                val deals1 = a1.optInt("today_closed_deals", 0)
                views.setTextViewText(R.id.tv_acc1_name, a1.optString("name", "Account 1") + paused1)
                views.setTextViewText(R.id.tv_acc1_sub, "$open1 open • $deals1 closed")
                views.setTextViewText(R.id.tv_acc1_curr, a1.optString("current_pnl_str", "$0.00"))
                views.setTextColor(R.id.tv_acc1_curr, pnlColor(a1.optDouble("current_pnl", 0.0)))
                views.setTextViewText(R.id.tv_acc1_closed, a1.optString("daily_closed_pnl_str", "$0.00"))
                views.setTextColor(R.id.tv_acc1_closed, pnlColor(a1.optDouble("daily_closed_pnl", 0.0)))
                views.setViewVisibility(R.id.row_acc1, View.VISIBLE)
            } else {
                views.setViewVisibility(R.id.row_acc1, View.GONE)
            }

            if (accounts != null && accounts.length() >= 2) {
                val a2 = accounts.getJSONObject(1)
                val paused2 = if (!a2.optBoolean("enabled", true)) " ⏸" else ""
                val open2 = a2.optInt("open_count", 0)
                val deals2 = a2.optInt("today_closed_deals", 0)
                views.setTextViewText(R.id.tv_acc2_name, a2.optString("name", "Account 2") + paused2)
                views.setTextViewText(R.id.tv_acc2_sub, "$open2 open • $deals2 closed")
                views.setTextViewText(R.id.tv_acc2_curr, a2.optString("current_pnl_str", "$0.00"))
                views.setTextColor(R.id.tv_acc2_curr, pnlColor(a2.optDouble("current_pnl", 0.0)))
                views.setTextViewText(R.id.tv_acc2_closed, a2.optString("daily_closed_pnl_str", "$0.00"))
                views.setTextColor(R.id.tv_acc2_closed, pnlColor(a2.optDouble("daily_closed_pnl", 0.0)))
                views.setViewVisibility(R.id.row_acc2, View.VISIBLE)
            } else {
                views.setViewVisibility(R.id.row_acc2, View.GONE)
            }

            views.setTextViewText(R.id.tv_tot_curr, json.optString("total_current_pnl_str", "$0.00"))
            views.setTextColor(R.id.tv_tot_curr, pnlColor(json.optDouble("total_current_pnl", 0.0)))
            views.setTextViewText(R.id.tv_tot_closed, json.optString("total_daily_closed_pnl_str", "$0.00"))
            views.setTextColor(R.id.tv_tot_closed, pnlColor(json.optDouble("total_daily_closed_pnl", 0.0)))

            for (id in ids) {
                mgr.updateAppWidget(id, views)
            }
        }
    }

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        val pendingResult = goAsync()
        executor.execute {
            try {
                fetchAndRender(context.applicationContext, appWidgetManager, appWidgetIds)
                RefreshScheduler.scheduleNext(context.applicationContext)
            } finally {
                pendingResult.finish()
            }
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        val action = intent.action ?: return
        val appCtx = context.applicationContext

        when (action) {
            ACTION_MANUAL_REFRESH -> {
                val pendingResult = goAsync()
                val mgr = AppWidgetManager.getInstance(appCtx)
                val ids = mgr.getAppWidgetIds(ComponentName(appCtx, PnLWidgetProvider::class.java))
                if (ids != null && ids.isNotEmpty()) {
                    showSyncingState(appCtx, mgr, ids)
                    executor.execute {
                        try {
                            fetchAndRender(appCtx, mgr, ids)
                            RefreshScheduler.scheduleNext(appCtx)
                        } finally {
                            pendingResult.finish()
                        }
                    }
                } else {
                    pendingResult.finish()
                }
            }

            ACTION_AUTO_REFRESH -> {
                val pm = appCtx.getSystemService(Context.POWER_SERVICE) as PowerManager
                val screenOn = pm.isInteractive
                if (!screenOn && Prefs.isScreenOnOnly(appCtx)) {
                    RefreshScheduler.scheduleNext(appCtx)
                    return
                }
                val pendingResult = goAsync()
                val mgr = AppWidgetManager.getInstance(appCtx)
                val ids = mgr.getAppWidgetIds(ComponentName(appCtx, PnLWidgetProvider::class.java))
                executor.execute {
                    try {
                        if (ids != null && ids.isNotEmpty()) {
                            fetchAndRender(appCtx, mgr, ids)
                        }
                        RefreshScheduler.scheduleNext(appCtx)
                    } finally {
                        pendingResult.finish()
                    }
                }
            }

            AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED -> {
                RefreshScheduler.scheduleNext(appCtx)
            }
        }
    }

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        RefreshScheduler.scheduleNext(context.applicationContext)
    }

    override fun onDisabled(context: Context) {
        super.onDisabled(context)
        RefreshScheduler.cancel(context.applicationContext)
    }
}
