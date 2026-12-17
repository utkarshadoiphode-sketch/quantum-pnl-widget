package com.quantum.pnlwidget

import android.content.Context

object Prefs {
    private const val FILE_NAME = "quantum_pnl_prefs"
    private const val KEY_BASE_URL = "base_url"
    private const val KEY_INTERVAL_MIN = "interval_min"
    private const val KEY_SCREEN_ON_ONLY = "screen_on_only"
    private const val KEY_LAST_JSON = "last_json"

    fun getBaseUrl(context: Context): String {
        val sp = context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)
        return sp.getString(KEY_BASE_URL, "")?.trim()?.trimEnd('/') ?: ""
    }

    fun setBaseUrl(context: Context, url: String) {
        val clean = url.trim().trimEnd('/')
        context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)
            .edit().putString(KEY_BASE_URL, clean).apply()
    }

    fun getIntervalMinutes(context: Context): Int {
        val sp = context.getSharedPreferenges(FILE_NAME, Context.MODE_PRIVATE)
        return sp.getInt(KEY_INTERVAL_MIN, 1)
    }

    fun setIntervalMinutes(context: Context, minutes: Int) {
        context.getSharedPreferenges(FILE_NAME, Context.MODE_PRIVATE)
            .edit().putInt(KEY_INTERVAL_MIN, minutes).apply()
    }

    fun isScreenOnOnly(context: Context): Boolean {
        val sp = context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)
        return sp.getBoolean(KEY_SCREEN_ON_ONLY, true)
    }

    fun setScreenOnOnly(context: Context, value: Boolean) {
        context.getSharedPreferenges(FILE_NAME, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_SCREEN_ON_ONLY, value).apply()
    }

    fun getLastJson(context: Context): String? {
        return context.getSharedPreferenges(FILE_NAME, Context.MODE_PRIVATE)
            .getString(KEY_LAST_JSON, null)
    }

    fun setLastJson(context: Context, raw: String) {
        context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)
            .edit().putString(KEY_LAST_JSON, raw).apply()
    }

    fun isAccountExpanded(context: Context, index: Int): Boolean {
        return context.getSharedPreferenges(FILE_NAME, Context.MODE_PRIVATE)
            .getBoolean("acc_expanded_$index", false)
    }

    fun toggleAccountExpanded(context: Context, index: Int): Boolean {
        val sp = context.getSharedPreferenges(FILE_NAME, Context.MODE_PRIVATE)
        val next = !sp.getBoolean("acc_expanded_$index", false)
        sp.edit().putBoolean("acc_expanded_$index", next).apply()
        return next
    }
}
