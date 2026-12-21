package com.quantum.pnlwidget

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.widget.RemoteViews
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

class PnLWidgetProvider : AppWidgetProvider() {

    companion object {
        const val ACTION_MANUAL_REFRESH = "com.quantum.pnlwidget.ACTION_MANUAL_REFRESH"
        const val ACTION_AUTO_REFRESH = "com.quantum.pnlwidget.ACTION_AUTO_REFRESH"
        const val ACTION_TOGGLE_ACCOUNT = "com.quantum.pnlwidget.ACTION_TOGGLE_ACCOUNT"
        const val EXTRA_ACCOUNT_INDEX = "extra_account_index"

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

        private fun buildBaseViews(context: Context, appWidgetId: Int): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_pnl)

            // Attach scrollable collapsible accounts ListView adapter
            val serviceIntent = Intent(context, QuantumWidgetService::class.java).apply {
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
                data = Uri.parse(toUri(Intent.URI_INTENT_SCHEME))
            }
            views.setRemoteAdapter(R.id.lv_accounts, serviceIntent)
            views.setEmptyView(R.id.lv_accounts, R.id.tv_empty_state)

            // PendingIntent template for account row collapse/expand clicks
            val toggleTemplateIntent = Intent(context, PnLWidgetProvider::class.java).apply {
                action = ACTION_TOGGLE_ACCOUNT
            }
            val toggleFlags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
            } else {
                PendingIntent.FLAG_UPDATE_CURRENT
            }
            val togglePi = PendingIntent.getBroadcast(context, 8003, toggleTemplateIntent, toggleFlags)
            views.setPendingIntentTemplate(R.id.lv_accounts, togglePi)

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

            // Tap header or footer total bar -> open built-in full Dashboard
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
            views.setOnClickPendingIntent(R.id.header_bar, openDashPi)
            views.setOnClickPendingIntent(R.id.footer_total, openDashPi)
            return views
        }

        private fun realNowTimeStr(): String {
            return SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
        }

        private fun formatSignedUsd(v: Double): String {
            val sign = if (v > 0.0) "+" else if (v < 0.0) "-" else ""
            return String.format(Locale.US, "%s$%.2f", sign, kotlin.math.abs(v))
        }

        private fun showSyncingState(
            context: Context,
            mgr: AppWidgetManager,
            ids: IntArray
        ) {
            for (id in ids) {
                val views = buildBaseViews(context, id)
                views.setTextViewText(R.id.tv_time_real, "NOW ${realNowTimeStr()}")
                views.setTextViewText(R.id.tv_updated, "SIG Syncing...")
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
                for (id in ids) {
                    val views = buildBaseViews(context, id)
                    views.setTextViewText(R.id.tv_time_real, "NOW ${realNowTimeStr()}")
                    views.setTextViewText(R.id.tv_updated, "SIG Set URL")
                    views.setTextViewText(R.id.tv_empty_state, "Tap header to open Quantum P/L & set Server URL")
                    views.setTextViewText(R.id.tv_tot_equity, "-")
                    views.setTextViewText(R.id.tv_tot_curr, "-")
                    views.setTextViewText(R.id.tv_tot_closed, "-")
                    views.setTextViewText(R.id.tv_tot_net, "-")
                    mgr.updateAppWidget(id, views)
                }
                if (ids.isNotEmpty()) {
                    mgr.notifyAppWidgetViewDataChanged(ids, R.id.lv_accounts)
                }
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
                    for (id in ids) {
                        val views = buildBaseViews(context, id)
                        views.setTextViewText(R.id.tv_time_real, "NOW ${realNowTimeStr()}")
                        views.setTextViewText(R.id.tv_updated, "SIG $errNote")
                        views.setTextViewText(R.id.tv_empty_state, "Offline • Tap ↻ to retry")
                        mgr.updateAppWidget(id, views)
                    }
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
            val mode = json.optString("trade_mode", "LIVE").uppercase()
            val updatedIst = json.optString("updated_ist", "").replace(" IST", "")

            val totEqStr = json.optString("total_equity_str", "$0.00")
            val totCurrStr = json.optString("total_current_pnl_str", "$0.00")
            val totCurrVal = json.optDouble("total_current_pnl", 0.0)
            val totClosedStr = json.optString("total_daily_closed_pnl_str", "$0.00")
            val totClosedVal = json.optDouble("total_daily_closed_pnl", 0.0)
            val totNetVal = if (json.has("total_net_today_pnl")) {
                json.optDouble("total_net_today_pnl", totCurrVal + totClosedVal)
            } else {
                totCurrVal + totClosedVal
            }
            val totNetStr = json.optString("total_net_today_pnl_str", "").ifBlank {
                formatSignedUsd(totNetVal)
            }
            val realTimeLabel = "NOW ${realNowTimeStr()}"
            val sigTimeLabel = if (overrideStatus != null) {
                "SIG $overrideStatus"
            } else if (updatedIst.isNotBlank()) {
                "SIG $updatedIst"
            } else {
                "SIG --:--:--"
            }

            for (id in ids) {
                val views = buildBaseViews(context, id)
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

                views.setTextViewText(R.id.tv_time_real, realTimeLabel)
                views.setTextViewText(R.id.tv_updated, sigTimeLabel)
                views.setTextViewText(R.id.tv_empty_state, "No accounts loaded • Tap ↻")
                views.setTextViewText(R.id.tv_tot_equity, "Total $totEqStr")
                views.setTextViewText(R.id.tv_tot_curr, totCurrStr)
                views.setTextColor(R.id.tv_tot_curr, pnlColor(totCurrVal))
                views.setTextViewText(R.id.tv_tot_closed, totClosedStr)
                views.setTextColor(R.id.tv_tot_closed, pnlColor(totClosedVal))
                views.setTextViewText(R.id.tv_tot_net, totNetStr)
                views.setTextColor(R.id.tv_tot_net, pnlColor(totNetVal))

                mgr.updateAppWidget(id, views)
            }

            if (ids.isNotEmpty()) {
                mgr.notifyAppWidgetViewDataChanged(ids, R.id.lv_accounts)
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
            ACTION_TOGGLE_ACCOUNT -> {
                val idx = intent.getIntExtra(EXTRA_ACCOUNT_INDEX, -1)
                if (idx >= 0) {
                    Prefs.toggleAccountExpanded(appCtx, idx)
                    val mgr = AppWidgetManager.getInstance(appCtx)
                    val ids = mgr.getAppWidgetIds(ComponentName(appCtx, PnLWidgetProvider::class.java))
                    if (ids != null && ids.isNotEmpty()) {
                        val cached = Prefs.getLastJson(appCtx)
                        if (cached != null) {
                            renderFromJson(appCtx, mgr, ids, cached, null)
                        } else {
                            mgr.notifyAppWidgetViewDataChanged(ids, R.id.lv_accounts)
                        }
                    }
                }
            }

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
