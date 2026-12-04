package com.quantum.pnlwidget

import android.annotation.SuppressLint
import android.app.AlarmManager
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.View
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {

    private lateinit var mainRoot: LinearLayout
    private lateinit var topAppBar: LinearLayout
    private lateinit var btnTabDashboard: TextView
    private lateinit var btnTabSettings: TextView
    private lateinit var settingsPanel: ScrollView
    private lateinit var webView: WebView
    private lateinit var etBaseUrl: EditText
    private lateinit var rgInterval: RadioGroup
    private lateinit var cbScreenOnOnly: CheckBox
    private lateinit var tvPermStatus: TextView
    private lateinit var tvTestOutput: TextView

    private val testExecutor = Executors.newSingleThreadExecutor()

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        // Ensure white status bar icons on dark header
        WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightStatusBars = false

        mainRoot = findViewById(R.id.main_root)
        topAppBar = findViewById(R.id.top_app_bar)
        btnTabDashboard = findViewById(R.id.btn_tab_dashboard)
        btnTabSettings = findViewById(R.id.btn_tab_settings)
        settingsPanel = findViewById(R.id.settings_panel)
        webView = findViewById(R.id.webview_dashboard)
        etBaseUrl = findViewById(R.id.et_base_url)
        rgInterval = findViewById(R.id.rg_interval)
        cbScreenOnOnly = findViewById(R.id.cb_screen_on_only)
        tvPermStatus = findViewById(R.id.tv_perm_status)
        tvTestOutput = findViewById(R.id.tv_test_output)

        // Apply safe-area insets for Android 15/16 (One UI 7/8/8.5) so top bar never overlaps status bar
        val baseTopPad = topAppBar.paddingTop
        val baseLeftPad = topAppBar.paddingLeft
        val baseRightPad = topAppBar.paddingRight
        val baseBottomPad = topAppBar.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(mainRoot) { view, insets ->
            val sysBars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            topAppBar.setPadding(
                baseLeftPad + sysBars.left,
                baseTopPad + sysBars.top,
                baseRightPad + sysBars.right,
                baseBottomPad
            )
            view.setPadding(0, 0, 0, sysBars.bottom)
            insets
        }

        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            cacheMode = WebSettings.LOAD_NO_CACHE
            useWideViewPort = true
            loadWithOverviewMode = true
        }
        webView.webViewClient = WebViewClient()
        webView.webChromeClient = WebChromeClient()

        // Load saved preferences
        etBaseUrl.setText(Prefs.getBaseUrl(this))
        cbScreenOnOnly.isChecked = Prefs.isScreenOnOnly(this)
        when (Prefs.getIntervalMinutes(this)) {
            1 -> rgInterval.check(R.id.rb_1m)
            2 -> rgInterval.check(R.id.rb_2m)
            5 -> rgInterval.check(R.id.rb_5m)
            else -> rgInterval.check(R.id.rb_manual)
        }

        btnTabDashboard.setOnClickListener {
            showDashboard()
        }

        btnTabSettings.setOnClickListener {
            showSettings()
        }

        findViewById<Button>(R.id.btn_save_refresh).setOnClickListener {
            saveAndRefresh()
        }

        findViewById<Button>(R.id.btn_pin_widget).setOnClickListener {
            requestPinWidget()
        }

        findViewById<Button>(R.id.btn_exact_alarm).setOnClickListener {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val intent = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
                    data = Uri.parse("package:$packageName")
                }
                startActivity(intent)
            } else {
                Toast.makeText(this, "Not needed on this Android version", Toast.LENGTH_SHORT).show()
            }
        }

        findViewById<Button>(R.id.btn_battery_unrestricted).setOnClickListener {
            try {
                val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                    data = Uri.parse("package:$packageName")
                }
                startActivity(intent)
            } catch (_: Exception) {
                val fallback = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    data = Uri.parse("package:$packageName")
                }
                startActivity(fallback)
            }
        }

        val openDash = intent?.getBooleanExtra("open_dashboard", false) == true
        if (openDash && Prefs.getBaseUrl(this).isNotBlank()) {
            showDashboard()
        } else {
            showSettings()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra("open_dashboard", false) && Prefs.getBaseUrl(this).isNotBlank()) {
            showDashboard()
        }
    }

    override fun onResume() {
        super.onResume()
        updatePermissionStatus()
        RefreshScheduler.scheduleNext(this)
    }

    private fun updatePermissionStatus() {
        val alarmMgr = getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val exactOk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            alarmMgr.canScheduleExactAlarms()
        } else true

        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        val batteryOk = pm.isIgnoringBatteryOptimizations(packageName)

        tvPermStatus.text = "Exact 1-min Alarm: ${if (exactOk) "✅ GRANTED" else "⚠️ TAP STEP 1"}\n" +
            "Battery Unrestricted: ${if (batteryOk) "✅ GRANTED" else "⚠️ TAP STEP 2"}"
    }

    private fun saveAndRefresh() {
        val url = etBaseUrl.text.toString().trim().trimEnd('/')
        if (url.isBlank() || (!url.startsWith("http://") && !url.startsWith("https://"))) {
            Toast.makeText(this, "Enter a valid http:// or https:// URL", Toast.LENGTH_SHORT).show()
            return
        }

        val mins = when (rgInterval.checkedRadioButtonId) {
            R.id.rb_1m -> 1
            R.id.rb_2m -> 2
            R.id.rb_5m -> 5
            else -> 0
        }

        Prefs.setBaseUrl(this, url)
        Prefs.setIntervalMinutes(this, mins)
        Prefs.setScreenOnOnly(this, cbScreenOnOnly.isChecked)

        tvTestOutput.text = "Testing $url/api/pnl_widget ..."
        testExecutor.execute {
            val mgr = AppWidgetManager.getInstance(applicationContext)
            val ids = mgr.getAppWidgetIds(ComponentName(applicationContext, PnLWidgetProvider::class.java))
            val result = PnLWidgetProvider.fetchAndRender(applicationContext, mgr, ids)
            RefreshScheduler.scheduleNext(applicationContext)
            val raw = Prefs.getLastJson(applicationContext)
            runOnUiThread {
                if (result == "OK") {
                    tvTestOutput.text = "✅ Connected & Saved! Auto-refresh: ${if (mins > 0) "${mins}m" else "Manual"}\n\nLast Payload:\n${raw ?: ""}"
                    Toast.makeText(this, "Saved & Widget Updated", Toast.LENGTH_SHORT).show()
                } else {
                    tvTestOutput.text = "❌ Connection failed: $result\nCheck server URL and that app.py is running."
                }
            }
        }
    }

    private fun requestPinWidget() {
        val mgr = AppWidgetManager.getInstance(this)
        val provider = ComponentName(this, PnLWidgetProvider::class.java)
        if (mgr.isRequestPinAppWidgetSupported) {
            mgr.requestPinAppWidget(provider, null, null)
        } else {
            Toast.makeText(
                this,
                "Long-press your S26 Home Screen → Widgets → Quantum P/L",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private fun showDashboard() {
        val url = Prefs.getBaseUrl(this)
        if (url.isBlank()) {
            Toast.makeText(this, "Save your Server URL first", Toast.LENGTH_SHORT).show()
            showSettings()
            return
        }
        btnTabDashboard.setBackgroundResource(R.drawable.tab_active_bg)
        btnTabSettings.setBackgroundResource(R.drawable.tab_inactive_bg)
        settingsPanel.visibility = View.GONE
        webView.visibility = View.VISIBLE
        webView.loadUrl("$url/dashboard")
    }

    private fun showSettings() {
        btnTabSettings.setBackgroundResource(R.drawable.tab_active_bg)
        btnTabDashboard.setBackgroundResource(R.drawable.tab_inactive_bg)
        webView.visibility = View.GONE
        settingsPanel.visibility = View.VISIBLE
    }
}
