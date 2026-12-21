package com.quantum.pnlwidget

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

class QuantumWidgetService : RemoteViewsService() {
    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory {
        return QuantumWidgetFactory(applicationContext)
    }
}

private sealed class WidgetRow {
    data class AccountHeader(
        val index: Int,
        val title: String,
        val equityStr: String,
        val subLine: String,
        val currStr: String,
        val currVal: Double,
        val closedStr: String,
        val closedVal: Double,
        val netStr: String,
        val netVal: Double,
        val expanded: Boolean
    ) : WidgetRow()

    data class SectionHeader(
        val text: String,
        val colorInt: Int
    ) : WidgetRow()

    data class TradeItem(
        val symbol: String,
        val sideText: String,
        val isBuy: Boolean,
        val stratText: String,
        val pnlStr: String,
        val pnlVal: Double,
        val priceLine: String,
        val metaLine: String
    ) : WidgetRow()
}

private class QuantumWidgetFactory(private val context: Context) : RemoteViewsService.RemoteViewsFactory {

    private val rows = ArrayList<WidgetRow>()

    private val colorGreen = Color.parseColor("#34D399")
    private val colorRed = Color.parseColor("#FB7185")
    private val colorNeutral = Color.parseColor("#CBD5E1")
    private val colorCyan = Color.parseColor("#22D3EE")
    private val colorAmber = Color.parseColor("#FBBF24")
    private val colorMuted = Color.parseColor("#64748B")

    private fun pnlColor(v: Double): Int = when {
        v > 0.0 -> colorGreen
        v < 0.0 -> colorRed
        else -> colorNeutral
    }

    private fun fmtPrice(v: Double): String {
        if (v <= 0.0) return "-"
        return when {
            v >= 1000.0 -> String.format(Locale.US, "%.2f", v)
            v >= 10.0 -> String.format(Locale.US, "%.3f", v)
            else -> String.format(Locale.US, "%.5f", v)
        }
    }

    private fun fmtLots(v: Double): String {
        return String.format(Locale.US, "%.2fL", v)
    }

    private fun fmtSignedUsd(v: Double): String {
        val sign = if (v > 0.0) "+" else if (v < 0.0) "-" else ""
        return String.format(Locale.US, "%s$%.2f", sign, kotlin.math.abs(v))
    }

    override fun onCreate() {}

    override fun onDataSetChanged() {
        rows.clear()
        val raw = Prefs.getLastJson(context) ?: return
        try {
            val root = JSONObject(raw)
            val accounts = root.optJSONArray("accounts") ?: JSONArray()
            for (i in 0 until accounts.length()) {
                val acc = accounts.optJSONObject(i) ?: continue
                val enabled = acc.optBoolean("enabled", true)
                val lotPct = acc.optDouble("lot_pct", 100.0).toInt()
                val statusBadge = if (enabled) " [$lotPct%]" else " ⏸"
                val name = acc.optString("name", "Account ${i + 1}") + statusBadge
                val eqStr = acc.optString("equity_str", "$0.00")
                val openCnt = acc.optInt("open_count", 0)
                val dealsCnt = acc.optInt("today_closed_deals", 0)
                val expanded = Prefs.isAccountExpanded(context, i)

                val currVal = acc.optDouble("current_pnl", 0.0)
                val closedVal = acc.optDouble("daily_closed_pnl", 0.0)
                val netVal = if (acc.has("net_today_pnl")) {
                    acc.optDouble("net_today_pnl", currVal + closedVal)
                } else {
                    currVal + closedVal
                }
                val netStr = acc.optString("net_today_pnl_str", "").ifBlank {
                    fmtSignedUsd(netVal)
                }

                rows.add(
                    WidgetRow.AccountHeader(
                        index = i,
                        title = name,
                        equityStr = eqStr,
                        subLine = " • $openCnt open • $dealsCnt closed",
                        currStr = acc.optString("current_pnl_str", "$0.00"),
                        currVal = currVal,
                        closedStr = acc.optString("daily_closed_pnl_str", "$0.00"),
                        closedVal = closedVal,
                        netStr = netStr,
                        netVal = netVal,
                        expanded = expanded
                    )
                )

                if (expanded) {
                    val positions = acc.optJSONArray("positions") ?: JSONArray()
                    val closedTrades = acc.optJSONArray("today_closed_trades") ?: JSONArray()

                    if (positions.length() == 0 && closedTrades.length() == 0) {
                        rows.add(WidgetRow.SectionHeader("No active or today closed trades", colorMuted))
                    } else {
                        if (positions.length() > 0) {
                            rows.add(
                                WidgetRow.SectionHeader(
                                    "● ACTIVE TRADES (${positions.length()})",
                                    colorGreen
                                )
                            )
                            for (pIdx in 0 until positions.length()) {
                                val p = positions.optJSONObject(pIdx) ?: continue
                                val typeStr = p.optString("type", "BUY").uppercase(Locale.US)
                                val vol = p.optDouble("volume", 0.0)
                                val strat = p.optString("strategy", "DEF").replace("SESSION_", "")
                                val magic = p.optLong("magic", 0L)
                                val openP = fmtPrice(p.optDouble("price_open", 0.0))
                                val currP = fmtPrice(p.optDouble("price_current", 0.0))
                                val sl = p.optDouble("real_sl", 0.0)
                                val slStr = if (sl > 0.0) "SL:${fmtPrice(sl)}" else "SL:TV"
                                val mStr = if (magic > 0L) " | M:$magic" else ""
                                rows.add(
                                    WidgetRow.TradeItem(
                                        symbol = p.optString("symbol", "XAUUSD"),
                                        sideText = "$typeStr ${fmtLots(vol)}",
                                        isBuy = typeStr == "BUY",
                                        stratText = strat,
                                        pnlStr = p.optString("profit_str", "$0.00"),
                                        pnlVal = p.optDouble("profit", 0.0),
                                        priceLine = "$openP → $currP",
                                        metaLine = "$slStr$mStr"
                                    )
                                )
                            }
                        }

                        if (closedTrades.length() > 0) {
                            rows.add(
                                WidgetRow.SectionHeader(
                                    "✓ TODAY'S CLOSED (${closedTrades.length()})",
                                    colorCyan
                                )
                            )
                            for (cIdx in 0 until closedTrades.length()) {
                                val c = closedTrades.optJSONObject(cIdx) ?: continue
                                val typeStr = c.optString("type", "BUY").uppercase(Locale.US)
                                val vol = c.optDouble("volume", 0.0)
                                val strat = c.optString("strategy", "DEF").replace("SESSION_", "")
                                val magic = c.optLong("magic", 0L)
                                val openP = fmtPrice(c.optDouble("price_open", 0.0))
                                val closeP = fmtPrice(c.optDouble("price_close", 0.0))
                                val exitT = c.optString("exit_time", "").trim()
                                val timePart = if (exitT.contains(" ")) exitT.substringAfter(" ") else exitT
                                val mStr = if (magic > 0L) " • M:$magic" else ""
                                val meta = if (timePart.isNotEmpty()) "$timePart$mStr" else mStr.trimStart(' ', '•')
                                rows.add(
                                    WidgetRow.TradeItem(
                                        symbol = c.optString("symbol", "XAUUSD"),
                                        sideText = "$typeStr ${fmtLots(vol)}",
                                        isBuy = typeStr == "BUY",
                                        stratText = strat,
                                        pnlStr = c.optString("profit_str", "$0.00"),
                                        pnlVal = c.optDouble("profit", 0.0),
                                        priceLine = "$openP → $closeP",
                                        metaLine = meta
                                    )
                                )
                            }
                        }
                    }
                }
            }
        } catch (_: Exception) {
        }
    }

    override fun onDestroy() {
        rows.clear()
    }

    override fun getCount(): Int = rows.size

    override fun getViewAt(position: Int): RemoteViews {
        if (position < 0 || position >= rows.size) {
            return RemoteViews(context.packageName, R.layout.item_section_header)
        }
        return when (val item = rows[position]) {
            is WidgetRow.AccountHeader -> {
                val rv = RemoteViews(context.packageName, R.layout.item_account_header)
                rv.setTextViewText(R.id.tv_chevron, if (item.expanded) "▾" else "▸")
                rv.setTextColor(R.id.tv_chevron, if (item.expanded) colorAmber else colorCyan)
                rv.setTextViewText(R.id.tv_acc_name, item.title)
                rv.setTextViewText(R.id.tv_acc_equity, item.equityStr)
                rv.setTextViewText(R.id.tv_acc_sub, item.subLine)
                rv.setTextViewText(R.id.tv_acc_curr, item.currStr)
                rv.setTextColor(R.id.tv_acc_curr, pnlColor(item.currVal))
                rv.setTextViewText(R.id.tv_acc_closed, item.closedStr)
                rv.setTextColor(R.id.tv_acc_closed, pnlColor(item.closedVal))
                rv.setTextViewText(R.id.tv_acc_net, item.netStr)
                rv.setTextColor(R.id.tv_acc_net, pnlColor(item.netVal))

                val fillIn = Intent().apply {
                    putExtra(PnLWidgetProvider.EXTRA_ACCOUNT_INDEX, item.index)
                }
                rv.setOnClickFillInIntent(R.id.row_account_header, fillIn)
                rv
            }

            is WidgetRow.SectionHeader -> {
                val rv = RemoteViews(context.packageName, R.layout.item_section_header)
                rv.setTextViewText(R.id.tv_section_title, item.text)
                rv.setTextColor(R.id.tv_section_title, item.colorInt)
                rv
            }

            is WidgetRow.TradeItem -> {
                val rv = RemoteViews(context.packageName, R.layout.item_trade_row)
                rv.setTextViewText(R.id.tv_trade_symbol, item.symbol)
                rv.setTextViewText(R.id.tv_trade_side, item.sideText)
                rv.setTextColor(R.id.tv_trade_side, if (item.isBuy) colorGreen else colorRed)
                rv.setTextViewText(R.id.tv_trade_strat, item.stratText)
                rv.setTextViewText(R.id.tv_trade_pnl, item.pnlStr)
                rv.setTextColor(R.id.tv_trade_pnl, pnlColor(item.pnlVal))
                rv.setTextViewText(R.id.tv_trade_prices, item.priceLine)
                rv.setTextViewText(R.id.tv_trade_meta, item.metaLine)
                rv
            }
        }
    }

    override fun getLoadingView(): RemoteViews? = null

    override fun getViewTypeCount(): Int = 3

    override fun getItemId(position: Int): Long = position.toLong()

    override fun hasStableIds(): Boolean = false
}
