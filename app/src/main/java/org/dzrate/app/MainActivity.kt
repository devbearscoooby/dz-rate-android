package org.dzrate.app

import android.Manifest
import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.StrictMode
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.FrameLayout
import android.widget.LinearLayout
import org.dzrate.app.core.Const
import org.dzrate.app.core.Dashboard
import org.dzrate.app.core.FeatureCalc
import org.dzrate.app.core.Logic
import org.dzrate.app.core.Presenter
import org.dzrate.app.core.SeriesPoint
import org.dzrate.app.core.Strings
import org.dzrate.app.core.SyncSummary
import org.dzrate.app.data.DbStats
import org.dzrate.app.data.Store
import org.dzrate.app.ui.AlertsScreen
import org.dzrate.app.ui.BottomNav
import org.dzrate.app.ui.ChoiceSheet
import org.dzrate.app.ui.ConverterScreen
import org.dzrate.app.ui.HistoryScreen
import org.dzrate.app.ui.MarketScreen
import org.dzrate.app.ui.NavEntry
import org.dzrate.app.ui.SettingsScreen
import org.dzrate.app.ui.Theme
import org.dzrate.app.ui.ToastView
import org.dzrate.app.ui.Ui
import org.dzrate.app.core.todayAlgiers
import org.dzrate.app.core.nowAlgiersIso
import java.io.File
import java.util.Locale

class MainActivity : Activity() {

    lateinit var dbPath: String
        private set
    lateinit var alertsPath: String
        private set
    lateinit var backupDir: String
        private set
    lateinit var settingsPath: String
        private set

    var settings: MutableMap<String, Any?> = LinkedHashMap()
    var alertsCfg: Map<String, Any?> = emptyMap()
    var data: Dashboard = Dashboard(
        true, todayAlgiers(), nowAlgiersIso(), emptyList(), emptyList(),
        emptyMap(), DbStats(0, null, null, emptyMap(), emptyMap(), null), emptyList()
    )
    var statusText: String = ""
    var syncing: Boolean = false
    var syncError: String = ""
    @Volatile
    var dataReady: Boolean = false
        private set
    val hapticsEnabled: Boolean
        get() = settings["haptics"] as? Boolean ?: true

    private val dbGate = Any()
    private val dataLoadSeq = java.util.concurrent.atomic.AtomicInteger(0)
    private val syncSeq = java.util.concurrent.atomic.AtomicInteger(0)
    private val exportSeq = java.util.concurrent.atomic.AtomicInteger(0)
    @Volatile
    private var destroyed = false
    private var backCallbackRegistered = false
    private var backCallback: Any? = null
    private var insetLeft = 0
    private var insetTop = 0
    private var insetRight = 0
    private var insetBottom = 0
    private var barsDark = false
    private data class InitialLoad(
        val alerts: Map<String, Any?>,
        val dashboard: Dashboard,
        val seeded: Boolean,
        val stale: Boolean
    )

    private lateinit var rootHolder: FrameLayout
    private lateinit var base: LinearLayout
    private lateinit var contentContainer: FrameLayout
    private lateinit var overlay: FrameLayout
    private var bottomNav: BottomNav? = null

    private val screenViews = LinkedHashMap<String, View>()
    private val dirtyScreens = HashSet<String>()
    private var marketScreen: MarketScreen? = null
    private var historyScreen: HistoryScreen? = null
    private var converterScreen: ConverterScreen? = null
    private var alertsScreen: AlertsScreen? = null

    private var currentTab: String = "market"
    private var systemDark: Boolean = false

    private var settingsScreen: SettingsScreen? = null
    private var sheetView: ChoiceSheet? = null

    private var toastView: ToastView? = null
    private var toastRunnable: Runnable? = null
    private val handler = Handler(Looper.getMainLooper())
    private val saveRunnable = Runnable { saveSettingsNow() }
    private val saveExecutor = java.util.concurrent.Executors.newSingleThreadExecutor { r ->
        Thread(r, "dzrate-save").apply { isDaemon = true }
    }

    private var autoSyncRunnable: Runnable? = null

    private var pendingPermissionAction: String? = null

    companion object {
        private val TABS = listOf("market", "history", "converter", "alerts")
        private val NAV_ITEMS = listOf(
            NavEntry("market", "Market", "currency_exchange"),
            NavEntry("history", "History", "show_chart"),
            NavEntry("converter", "Converter", "calculate"),
            NavEntry("alerts", "Alerts", "notifications")
        )
        private const val REQ_NOTIFY = 1001
        private const val CHANNEL_ID = "dz_rate_alerts"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        if (BuildConfig.DEBUG) enableStrictMode()
        super.onCreate(savedInstanceState)
        configureEdgeToEdge()

        val dir = filesDir.absolutePath
        dbPath = "$dir/rates.db"
        alertsPath = "$dir/alerts.json"
        backupDir = "$dir/backups"
        settingsPath = "$dir/settings.json"
        settings = Theme.loadSettings(settingsPath).toMutableMap()

        // Language must be applied before any view is created so RTL and translations take effect.
        Strings.setLanguage(settings["language"] as? String)
        Ui.init(this)

        applyTheme()
        statusText = Strings.t("Loading saved data…")

        val tab = settings["tab"] as? String
        currentTab = if (tab in TABS) tab!! else "market"
        settings["tab"] = currentTab

        rootHolder = FrameLayout(this)
        rootHolder.setBackgroundColor(Ui.c("bg"))
        setContentView(rootHolder)
        RateNotifications.ensureChannel(this)
        buildChrome()
        AutoSync.apply(this, backgroundSyncEnabled(), backgroundSyncHours())

        // Seed copy, schema upgrade and dashboard queries must never block first frame.
        startInitialLoad()
    }

    /** StrictMode leak/disk/network checks are enabled in debug builds only. */
    private fun enableStrictMode() {
        StrictMode.setThreadPolicy(
            StrictMode.ThreadPolicy.Builder()
                .detectDiskReads()
                .detectDiskWrites()
                .detectNetwork()
                .penaltyLog()
                .build()
        )
        StrictMode.setVmPolicy(
            StrictMode.VmPolicy.Builder()
                .detectLeakedClosableObjects()
                .detectLeakedSqlLiteObjects()
                .detectLeakedRegistrationObjects()
                .penaltyLog()
                .build()
        )
    }

    // ------------------------------------------------------------- paths/state
    private fun startInitialLoad() {
        val seq = dataLoadSeq.incrementAndGet()
        Thread {
            val result = try {
                synchronized(dbGate) {
                    var seeded = false
                    try {
                        seeded = assets.open("rates-seed.db").use { input ->
                            Logic.bootstrapDb(input, dbPath)
                        }
                    } catch (_: Exception) {
                    }
                    Store.ensureSchema(dbPath)
                    val alerts = Logic.loadAlerts(alertsPath)
                    val dash = Logic.loadDashboard(dbPath, alertsCfg = alerts)
                    val stale = try {
                        Logic.isStale(dbPath)
                    } catch (_: Exception) {
                        false
                    }
                    InitialLoad(alerts, dash, seeded, stale)
                }
            } catch (_: Exception) {
                InitialLoad(emptyMap(), data, false, false)
            }
            runOnUiThread {
                if (isFinishing || isDestroyed || seq != dataLoadSeq.get()) return@runOnUiThread
                alertsCfg = result.alerts
                data = result.dashboard
                dataReady = true
                if (!syncing) setIdleStatus(result.seeded)
                refreshAfterDataChange()
                if (result.stale && !syncing) {
                    autoSyncRunnable?.let { handler.removeCallbacks(it) }
                    val task = Runnable {
                        autoSyncRunnable = null
                        if (!isFinishing && !isDestroyed && !syncing) syncNow(auto = true)
                    }
                    autoSyncRunnable = task
                    handler.postDelayed(task, 450)
                }
                updateBackCallback()
            }
        }.apply {
            isDaemon = true
            name = "dzrate-init"
            start()
        }
    }

    private fun setIdleStatus(seeded: Boolean) {
        if (syncing) return
        if (data.empty) {
            statusText = Strings.t("Ready to sync — tap Sync to download rates and gold history")
            return
        }
        val last = data.stats.lastDay ?: "?"
        val total = String.format(Locale.US, "%,d", data.stats.total)
        val key = if (seeded) {
            "Seeded data from %s · %s observations · informational only"
        } else {
            "Data from %s · %s observations · informational only"
        }
        statusText = Strings.t(key, last, total)
    }

    // --------------------------------------------------------------- lifecycle
    private var resumedOnce = false

    override fun onStart() {
        super.onStart()
        updateBackCallback()
    }

    override fun onResume() {
        super.onResume()
        // Pick up changes written by background sync while the app was paused.
        if (resumedOnce && dataReady && !syncing) {
            reloadAllAsync(statusAfter = null)
        }
        resumedOnce = true
        val mode = Theme.normalizeMode(settings["theme"] as? String)
        if (mode == Theme.MODE_SYSTEM) {
            val dark = isSystemDark()
            if (dark != systemDark) {
                applyTheme()
                rebuildUi(settingsScreen != null)
            }
        }
        // Re-apply bar appearance once the decor is attached (controller can be
        // null during the early onCreate call).
        if (Build.VERSION.SDK_INT >= 30) applyModernBars(barsDark)
    }

    override fun onPause() {
        saveSettings()
        super.onPause()
    }

    override fun onStop() {
        saveSettings()
        super.onStop()
    }

    override fun onDestroy() {
        destroyed = true
        cancelToast()
        handler.removeCallbacksAndMessages(null)
        autoSyncRunnable = null
        unregisterBackCallback()
        try {
            for (i in 0 until overlay.childCount) overlay.getChildAt(i).animate().cancel()
        } catch (_: Exception) {
        }
        try {
            rootHolder.animate().cancel()
        } catch (_: Exception) {
        }
        try {
            saveExecutor.shutdown()
        } catch (_: Exception) {
        }
        super.onDestroy()
    }

    /** Edge-to-edge on API 24-35+: draw behind system bars and pad the content root. */
    @Suppress("DEPRECATION")
    private fun configureEdgeToEdge() {
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false)
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = window.decorView.systemUiVisibility or
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        }
        if (Build.VERSION.SDK_INT >= 29) {
            window.isNavigationBarContrastEnforced = false
        }
    }

    private fun attachInsets(root: FrameLayout) {
        root.setOnApplyWindowInsetsListener { _, insets ->
            if (Build.VERSION.SDK_INT >= 30) {
                val bars = insets.getInsets(
                    WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()
                )
                insetLeft = bars.left
                insetTop = bars.top
                insetRight = bars.right
                insetBottom = bars.bottom
            } else {
                @Suppress("DEPRECATION")
                insetLeft = insets.systemWindowInsetLeft
                @Suppress("DEPRECATION")
                insetTop = insets.systemWindowInsetTop
                @Suppress("DEPRECATION")
                insetRight = insets.systemWindowInsetRight
                @Suppress("DEPRECATION")
                insetBottom = insets.systemWindowInsetBottom
            }
            if (::base.isInitialized) {
                base.setPadding(insetLeft, insetTop, insetRight, insetBottom)
            }
            insets
        }
        root.requestApplyInsets()
    }

    private fun hasInternalBack(): Boolean =
        sheetView != null || settingsScreen != null || currentTab != "market"

    private fun handleInternalBack(): Boolean {
        if (sheetView != null) {
            closeSheet()
            return true
        }
        if (settingsScreen != null) {
            closeSettings()
            return true
        }
        if (currentTab != "market") {
            go("market")
            return true
        }
        return false
    }

    // Called only under SDK_INT >= 33 guards; zero-dependency build has no AndroidX @RequiresApi.
    @android.annotation.SuppressLint("UseRequiresApi")
    @android.annotation.TargetApi(33)
    private fun registerBackCallback33() {
        if (backCallbackRegistered) return
        val cb = android.window.OnBackInvokedCallback {
            if (!handleInternalBack() && !isFinishing && !isDestroyed) finish()
        }
        onBackInvokedDispatcher.registerOnBackInvokedCallback(
            android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, cb
        )
        backCallback = cb
        backCallbackRegistered = true
    }

    @android.annotation.SuppressLint("UseRequiresApi")
    @android.annotation.TargetApi(33)
    private fun unregisterBackCallback33() {
        val cb = backCallback as? android.window.OnBackInvokedCallback ?: return
        try {
            onBackInvokedDispatcher.unregisterOnBackInvokedCallback(cb)
        } catch (_: Exception) {
        }
        backCallback = null
        backCallbackRegistered = false
    }

    /** Predictive-back registration only while a sheet/settings/other tab can be dismissed. */
    private fun updateBackCallback() {
        if (Build.VERSION.SDK_INT < 33) return
        if (hasInternalBack()) registerBackCallback33() else unregisterBackCallback33()
    }

    private fun unregisterBackCallback() {
        if (Build.VERSION.SDK_INT >= 33) unregisterBackCallback33()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val mode = Theme.normalizeMode(settings["theme"] as? String)
        if (mode == Theme.MODE_SYSTEM) {
            val dark = isSystemDark()
            if (dark != systemDark) {
                applyTheme()
                rebuildUi(settingsScreen != null)
            }
        }
    }

    // API 33+ uses the registered OnBackInvokedCallback; this is the legacy
    // fallback path for API 24-32 (and a safety net on newer releases).
    @android.annotation.SuppressLint("GestureBackNavigation")
    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
    override fun onBackPressed() {
        if (Build.VERSION.SDK_INT >= 33 && hasInternalBack()) {
            // API 33+ uses OnBackInvokedCallback; keep this path as a safe fallback.
            if (!handleInternalBack()) super.onBackPressed()
            return
        }
        if (handleInternalBack()) return
        super.onBackPressed()
    }

    // ------------------------------------------------------------------ theme
    private fun isSystemDark(): Boolean {
        val night = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        return night == Configuration.UI_MODE_NIGHT_YES
    }

    private fun applyTheme() {
        systemDark = isSystemDark()
        val mode = Theme.normalizeMode(settings["theme"] as? String)
        val resolved = Theme.resolveTheme(mode, systemDark)
        val dark = resolved == "dark"
        barsDark = dark
        Ui.tokens = Theme.tokens(dark)
        Ui.hapticsEnabled = hapticsEnabled

        window.setBackgroundDrawable(ColorDrawable(Ui.c("bg")))
        if (Build.VERSION.SDK_INT >= 30) {
            applyModernBars(dark)
        } else {
            applyLegacyBars(dark)
        }
    }

    // statusBarColor/navigationBarColor are no-ops on API 35 edge-to-edge but
    // still provide transparent bars on 30-34 until system enforcement kicks in.
    @Suppress("DEPRECATION")
    @android.annotation.SuppressLint("UseRequiresApi")
    @android.annotation.TargetApi(30)
    private fun applyModernBars(dark: Boolean) {
        // PhoneWindow.getInsetsController() dereferences mDecor, so make sure
        // the decor view is installed before touching the controller. onCreate
        // calls applyTheme() before setContentView(), hence the explicit access.
        val decor = window.decorView
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        val controller = window.insetsController ?: decor.windowInsetsController
        val mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
            WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
        controller?.setSystemBarsAppearance(if (dark) 0 else mask, mask)
    }

    @Suppress("DEPRECATION")
    private fun applyLegacyBars(dark: Boolean) {
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        var flags = window.decorView.systemUiVisibility or
            View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
            View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
            View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        flags = if (!dark) {
            flags or View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
        } else {
            flags and View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR.inv()
        }
        if (Build.VERSION.SDK_INT >= 26) {
            flags = if (!dark) {
                flags or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
            } else {
                flags and View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR.inv()
            }
        }
        window.decorView.systemUiVisibility = flags
    }

    fun setThemeMode(mode: String) {
        val normalized = Theme.normalizeMode(mode)
        if (normalized == (settings["theme"] as? String ?: Theme.MODE_SYSTEM)) return
        val reopen = settingsScreen != null
        settings["theme"] = normalized
        saveSettings()
        applyTheme()
        rebuildUi(reopen)
    }

    fun setHapticsEnabled(enabled: Boolean) {
        settings["haptics"] = enabled
        Ui.hapticsEnabled = enabled
        saveSettings()
        if (enabled) {
            Ui.haptic(rootHolder, "confirm")
            showToast(Strings.t("Haptic feedback on"), "touch_app")
        } else {
            showToast(Strings.t("Haptic feedback off"), "touch_app")
        }
    }

    fun setLanguage(code: String) {
        val normalized = Strings.normalize(code)
        if (normalized == Strings.lang) return
        val reopen = settingsScreen != null
        settings["language"] = normalized
        saveSettings()
        Strings.setLanguage(normalized)
        rebuildUi(reopen)
        showToast(Strings.languageName(normalized), "language")
    }

    fun backgroundSyncEnabled(): Boolean = AutoSync.enabledFrom(settings)

    fun backgroundSyncHours(): Int = AutoSync.hoursFrom(settings)

    fun setBackgroundSyncEnabled(enabled: Boolean) {
        settings["auto_sync"] = enabled
        if (settings["auto_sync_hours"] == null) settings["auto_sync_hours"] = backgroundSyncHours()
        saveSettings()
        AutoSync.apply(this, enabled, backgroundSyncHours())
        showToast(
            Strings.t(if (enabled) "Auto sync on" else "Auto sync off"),
            "cloud_sync"
        )
    }

    fun setBackgroundSyncHours(hours: Int) {
        val safe = if (hours in AutoSync.ALLOWED_HOURS) hours else AutoSync.DEFAULT_HOURS
        settings["auto_sync_hours"] = safe
        settings["auto_sync"] = backgroundSyncEnabled()
        saveSettings()
        AutoSync.apply(this, backgroundSyncEnabled(), safe)
        showToast(Strings.t("%d hours", safe), "schedule")
    }

    // ------------------------------------------------------------- root / tabs
    private fun buildChrome() {
        val direction = if (Strings.isRtl) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
        rootHolder.layoutDirection = direction
        window.decorView.layoutDirection = direction
        base = LinearLayout(this)
        base.orientation = LinearLayout.VERTICAL
        base.setBackgroundColor(Ui.c("bg"))
        base.setPadding(insetLeft, insetTop, insetRight, insetBottom)

        contentContainer = FrameLayout(this)
        base.addView(contentContainer, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
        ))

        val nav = BottomNav(this, NAV_ITEMS) { key -> go(key) }
        bottomNav = nav
        base.addView(nav, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(66)
        ))
        rootHolder.addView(base, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        ))

        overlay = FrameLayout(this)
        rootHolder.addView(overlay, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        ))

        ensureScreen(currentTab)
        showVisible(currentTab)
        nav.setActive(currentTab, animate = false)
        attachInsets(rootHolder)
        updateBackCallback()
    }

    private fun ensureScreen(key: String): View {
        screenViews[key]?.let { return it }
        val view: View = when (key) {
            "history" -> HistoryScreen(this).also { historyScreen = it }.view
            "converter" -> ConverterScreen(this).also { converterScreen = it }.view
            "alerts" -> AlertsScreen(this).also { alertsScreen = it }.view
            else -> MarketScreen(this).also { marketScreen = it }.view
        }
        screenViews[key] = view
        contentContainer.addView(view, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        ))
        return view
    }

    private fun showVisible(key: String) {
        for ((k, view) in screenViews) {
            view.visibility = if (k == key) View.VISIBLE else View.GONE
        }
    }

    fun go(key: String, haptic: Boolean = true) {
        if (key !in TABS) return
        if (settingsScreen != null) closeSettings(animated = false)
        if (sheetView != null) closeSheetImmediate()
        ensureScreen(key)
        showVisible(key)
        currentTab = key
        settings["tab"] = key
        bottomNav?.setActive(key, animate = true)
        updateBackCallback()
        if (dirtyScreens.remove(key)) refreshScreen(key)
        if (haptic) Ui.haptic(rootHolder, "tap")
    }

    /** Open the converter on a specific fiat currency (also used by world rows). */
    fun openConverterFor(currencyCode: String) {
        if (currencyCode !in org.dzrate.app.core.Const.ALL_TRACKED) return
        ensureScreen("converter")
        converterScreen?.selectCurrency(currencyCode)
        go("converter")
    }

    private fun refreshScreen(key: String) {
        when (key) {
            "market" -> marketScreen?.refresh()
            "history" -> historyScreen?.refresh()
            "converter" -> converterScreen?.updateFromData()
            "alerts" -> alertsScreen?.refresh()
        }
    }

    private fun rebuildUi(reopenSettings: Boolean) {
        saveSettings()
        cancelToast()
        sheetView?.let { overlay?.removeView(it) }
        sheetView = null
        settingsScreen = null
        screenViews.clear()
        dirtyScreens.clear()
        marketScreen = null
        historyScreen = null
        converterScreen = null
        alertsScreen = null
        bottomNav = null
        rootHolder.removeAllViews()
        buildChrome()
        if (reopenSettings) openSettings(animated = false)
        updateBackCallback()
    }

    // -------------------------------------------------------------- settings UI
    fun openSettings(animated: Boolean = true) {
        if (settingsScreen != null) return
        val screen = SettingsScreen(this)
        settingsScreen = screen
        overlay.addView(screen.view, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        ))
        updateBackCallback()
        if (animated) {
            screen.view.translationX = Ui.dp(26).toFloat()
            screen.view.alpha = 0f
            screen.view.animate().translationX(0f).alpha(1f).setDuration(180).start()
        } else {
            screen.view.translationX = 0f
            screen.view.alpha = 1f
        }
    }

    fun closeSettings(animated: Boolean = true) {
        val screen = settingsScreen ?: return
        settingsScreen = null
        updateBackCallback()
        if (animated && !isFinishing && !isDestroyed) {
            screen.view.animate()
                .translationX(Ui.dp(20).toFloat())
                .alpha(0f)
                .setDuration(120)
                .withEndAction {
                    if (!isFinishing && !isDestroyed) overlay.removeView(screen.view)
                }
                .start()
        } else {
            overlay.removeView(screen.view)
        }
    }

    // ---------------------------------------------------------- sheets / toast
    fun openSheet(
        title: String,
        options: List<Pair<String, String>>,
        selected: String?,
        columns: Int = 4,
        caption: String? = null,
        onSelect: (String) -> Unit
    ) {
        closeSheetImmediate()
        val sheet = ChoiceSheet(
            this, title, options, selected, columns, caption,
            onSelect = { key -> onSelect(key) },
            onClose = {
                val current = sheetView
                if (current != null) {
                    overlay?.removeView(current)
                    sheetView = null
                }
                updateBackCallback()
            }
        )
        sheetView = sheet
        overlay.addView(sheet, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        ))
        updateBackCallback()
    }

    private fun closeSheetImmediate() {
        val sheet = sheetView ?: return
        sheetView = null
        overlay?.removeView(sheet)
        updateBackCallback()
    }

    fun closeSheet() {
        sheetView?.close()
    }

    fun showToast(text: String, iconName: String? = null) {
        cancelToast()
        if (!::overlay.isInitialized) return
        val toast = ToastView(this, text, iconName)
        val lp = toast.layoutParams as FrameLayout.LayoutParams
        lp.bottomMargin = Ui.dp(if (settingsScreen != null) 22 else 80)
        toast.alpha = 0f
        toast.translationY = Ui.dp(8).toFloat()
        overlay.addView(toast)
        toastView = toast
        toast.animate().alpha(1f).translationY(0f).setDuration(180).start()
        val runnable = Runnable { hideToast(toast) }
        toastRunnable = runnable
        handler.postDelayed(runnable, 2400)
    }

    private fun hideToast(toast: ToastView) {
        if (toastView !== toast) return
        toastView = null
        toastRunnable = null
        toast.animate().alpha(0f).setDuration(220).withEndAction {
            if (!isFinishing && !isDestroyed && ::overlay.isInitialized) overlay.removeView(toast)
        }.start()
    }

    private fun cancelToast() {
        toastRunnable?.let { handler.removeCallbacks(it) }
        toastRunnable = null
        val toast = toastView
        toastView = null
        if (toast != null) {
            try {
                toast.animate().cancel()
            } catch (_: Exception) {
            }
            if (::overlay.isInitialized) overlay.removeView(toast)
        }
    }

    // ------------------------------------------------------- copy / share / notif
    fun copyText(text: String): Boolean {
        return try {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("DZ Rate", text))
            Ui.haptic(rootHolder, "confirm")
            showToast(Strings.t("Copied to clipboard"), "content_copy")
            true
        } catch (_: Exception) {
            showToast(Strings.t("Could not copy"), "error")
            false
        }
    }

    fun shareText(subject: String, text: String): String {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, subject)
            putExtra(Intent.EXTRA_TEXT, text)
        }
        return try {
            startActivity(Intent.createChooser(send, subject))
            "shared"
        } catch (_: Exception) {
            copyText(text)
            "copied"
        }
    }

    private fun notificationsAllowed(): Boolean = RateNotifications.allowed(this)

    /** True when API 33+ POST_NOTIFICATIONS has not been granted yet. */
    fun notificationPermissionMissing(): Boolean =
        Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED

    /**
     * True when the system will no longer show the runtime prompt: either the
     * permission was denied twice / "don't ask again" (API 33+), or the app's
     * notification channel/master switch was turned off in system settings.
     */
    fun notificationPermissionPermanentlyDenied(): Boolean {
        if (notificationsAllowed()) return false
        if (Build.VERSION.SDK_INT >= 33 && notificationPermissionMissing()) {
            return settings["notify_perm_asked"] == true &&
                !shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)
        }
        // Permission is granted (or pre-33) but app notifications are blocked in system settings.
        return true
    }

    /** Opens the per-app system notification settings so blocked users have a clear fallback. */
    fun openNotificationSettings() {
        try {
            val intent = if (Build.VERSION.SDK_INT >= 26) {
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                    putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
                }
            } else {
                Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:$packageName")
                )
            }
            startActivity(intent)
        } catch (_: Exception) {
            showToast(Strings.t("Notification permission denied"), "notifications_off")
        }
    }

    private fun showBlockedNotificationsFallback() {
        settings["notify"] = false
        saveSettings()
        settingsScreen?.setNotifySwitch(false)
        showToast(
            Strings.t("Notifications are blocked — enable them in system settings"),
            "notifications_off"
        )
        openNotificationSettings()
    }

    private fun enableAlertsSetting() {
        settings["notify"] = true
        settings["notify_sig"] = data.alerts.joinToString("|")
        saveSettings()
        settingsScreen?.setNotifySwitch(true)
        showToast(Strings.t("Rate alerts on"), "notifications")
    }

    fun setNotificationsEnabled(enabled: Boolean) {
        if (!enabled) {
            pendingPermissionAction = null
            settings["notify"] = false
            saveSettings()
            showToast(Strings.t("Rate alerts off"), "notifications_off")
            return
        }
        if (notificationsAllowed()) {
            enableAlertsSetting()
            return
        }
        if (notificationPermissionMissing()) {
            if (notificationPermissionPermanentlyDenied()) {
                showBlockedNotificationsFallback()
                return
            }
            pendingPermissionAction = "enable"
            settings["notify_perm_asked"] = true
            saveSettings()
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQ_NOTIFY)
            return
        }
        showBlockedNotificationsFallback()
    }

    fun testNotification() {
        if (notificationsAllowed()) {
            performTestNotification()
            return
        }
        if (notificationPermissionMissing() && !notificationPermissionPermanentlyDenied()) {
            pendingPermissionAction = "test"
            settings["notify_perm_asked"] = true
            saveSettings()
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQ_NOTIFY)
            return
        }
        showToast(
            Strings.t("Notifications are blocked — enable them in system settings"),
            "notifications_off"
        )
        openNotificationSettings()
    }

    private fun performTestNotification() {
        if (!(settings["notify"] as? Boolean ?: false)) {
            settings["notify"] = true
            saveSettings()
            settingsScreen?.setNotifySwitch(true)
        }
        val ok = RateNotifications.send(
            this,
            Strings.t("DZ Rate"),
            Strings.t("Test notification — alerts will appear after sync."),
            RateNotifications.ID_TEST
        )
        if (ok) {
            showToast(Strings.t("Test notification sent"), "notifications_active")
        } else {
            showToast(Strings.t("Could not send notification"), "error")
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != REQ_NOTIFY) return
        val granted = grantResults.isNotEmpty() &&
            grantResults[0] == PackageManager.PERMISSION_GRANTED
        val action = pendingPermissionAction
        pendingPermissionAction = null
        if (granted) {
            RateNotifications.ensureChannel(this)
            when (action) {
                "test" -> performTestNotification()
                else -> enableAlertsSetting()
            }
        } else {
            settings["notify"] = false
            settings["notify_perm_asked"] = true
            saveSettings()
            settingsScreen?.setNotifySwitch(false)
            val blocked = notificationPermissionPermanentlyDenied()
            showToast(
                Strings.t(
                    if (blocked) "Notifications are blocked — enable them in system settings"
                    else "Notification permission denied"
                ),
                "notifications_off"
            )
        }
    }

    private fun notifyAlertsAfterSync() {
        if (!(settings["notify"] as? Boolean ?: false)) return
        val alerts = data.alerts
        if (alerts.isEmpty()) return
        val sig = alerts.joinToString("|")
        if (sig == (settings["notify_sig"] as? String ?: "")) return
        settings["notify_sig"] = sig
        saveSettings()
        var body = alerts[0]
        if (alerts.size > 1) body += "  (+${alerts.size - 1} more)"
        RateNotifications.send(this, Strings.t("DZ Rate"), body, RateNotifications.ID_ALERT)
    }

    // ------------------------------------------------------------------ sync
    fun syncNow(auto: Boolean = false) {
        if (syncing || destroyed || isFinishing || isDestroyed) return
        if (!auto) {
            autoSyncRunnable?.let { handler.removeCallbacks(it) }
            autoSyncRunnable = null
        }
        syncing = true
        syncError = ""
        val seq = syncSeq.incrementAndGet()
        statusText = Strings.t(if (auto) "Updating rates & history…" else "Syncing — fetching EXDZ + coursdevise…")
        marketScreen?.updateSyncing(true)
        Thread {
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)
            val summary = try {
                synchronized(dbGate) {
                    Logic.sync(dbPath, backupDir = backupDir)
                }
            } catch (e: Exception) {
                SyncSummary(error = "${e.javaClass.simpleName}: ${e.message}")
            }
            runOnUiThread {
                if (isFinishing || isDestroyed || seq != syncSeq.get()) return@runOnUiThread
                syncDone(summary)
            }
        }.apply {
            isDaemon = true
            name = "dzrate-sync"
            start()
        }
    }

    private fun syncDone(summary: SyncSummary) {
        syncing = false
        if (summary.ok) {
            val inserted = summary.inserted
            var text = Strings.t(
                if (inserted == 1) "Synced · %d new observation" else "Synced · %d new observations",
                inserted
            )
            if (summary.errors.isNotEmpty()) text += " · ${summary.errors[0].take(80)}"
            syncError = ""
            statusText = text
            marketScreen?.updateSyncing(false)
            showToast(Strings.t("Rates up to date"), "cloud_done")
            reloadAllAsync(statusAfter = text) {
                notifyAlertsAfterSync()
                marketScreen?.updateStatus()
            }
        } else if (summary.busy) {
            statusText = Strings.t("Another sync is already running")
            marketScreen?.updateSyncing(false)
            marketScreen?.updateStatus()
            showToast(Strings.t("A sync is already running"), "sync")
        } else {
            val err = summary.error ?: Strings.t("unknown error")
            syncError = err
            val text = Strings.t("Sync failed — keeping saved data · %s", err.take(100))
            statusText = text
            marketScreen?.updateSyncing(false)
            marketScreen?.updateStatus()
            showToast(Strings.t("Sync failed · kept saved data"), "cloud_off")
            reloadAllAsync(statusAfter = text)
        }
    }

    // --------------------------------------------------------- data reloading
    fun reloadAll() {
        reloadAllAsync(statusAfter = null, onDone = null)
    }

    private fun reloadAllAsync(statusAfter: String?, onDone: (() -> Unit)? = null) {
        val seq = dataLoadSeq.incrementAndGet()
        Thread {
            val alerts: Map<String, Any?>
            val dash: Dashboard
            try {
                synchronized(dbGate) {
                    alerts = Logic.loadAlerts(alertsPath)
                    dash = Logic.loadDashboard(dbPath, alertsCfg = alerts)
                }
            } catch (_: Exception) {
                return@Thread
            }
            runOnUiThread {
                if (isFinishing || isDestroyed || destroyed || seq != dataLoadSeq.get()) return@runOnUiThread
                alertsCfg = alerts
                data = dash
                dataReady = true
                if (statusAfter != null) statusText = statusAfter else if (!syncing) setIdleStatus(false)
                refreshAfterDataChange()
                onDone?.invoke()
            }
        }.apply {
            isDaemon = true
            name = "dzrate-reload"
            start()
        }
    }

    private fun refreshAfterDataChange() {
        dirtyScreens.clear()
        for (key in screenViews.keys) {
            if (key != currentTab) dirtyScreens.add(key)
        }
        refreshScreen(currentTab)
        marketScreen?.updateStatus()
        updateWidget()
    }

    /** Refresh all home-screen widgets off the UI thread. */
    fun updateWidget() {
        val context = applicationContext
        val snapshot = data
        Thread {
            try {
                RateWidgetProvider.updateAll(context, snapshot)
            } catch (_: Exception) {
            }
        }.apply {
            isDaemon = true
            name = "dzrate-widget-update"
            start()
        }
    }

    // -------------------------------------------------------------- CSV export
    fun exportCsv(copyPath: Boolean = false, share: Boolean = false) {
        if (destroyed || isFinishing || isDestroyed) return
        val seq = exportSeq.incrementAndGet()
        Thread {
            val file: File? = try {
                val csv = Logic.buildCsv(dbPath)
                if (csv.isEmpty()) {
                    null
                } else {
                    val base = getExternalFilesDir(null) ?: filesDir
                    val dir = File(base, "exports").apply { mkdirs() }
                    val out = File(dir, "dz-rate-observations-${todayAlgiers()}.csv")
                    out.writeText(csv, Charsets.UTF_8)
                    out
                }
            } catch (_: Exception) {
                null
            }
            runOnUiThread {
                if (isFinishing || isDestroyed || destroyed || seq != exportSeq.get()) return@runOnUiThread
                if (file == null) {
                    showToast(Strings.t("No data to export"), "error")
                    return@runOnUiThread
                }
                val path = file.absolutePath
                when {
                    copyPath -> {
                        try {
                            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(ClipData.newPlainText("DZ Rate CSV", path))
                            Ui.haptic(rootHolder, "confirm")
                            showToast(Strings.t("Copied CSV path"), "content_copy")
                        } catch (_: Exception) {
                            showToast(Strings.t("Could not copy"), "error")
                        }
                    }
                    share -> shareText(Strings.t("Share CSV"), path)
                    else -> showToast(
                        Strings.t("Export complete") + " · " + file.name, "get_app"
                    )
                }
            }
        }.apply {
            isDaemon = true
            name = "dzrate-export"
            start()
        }
    }

    // -------------------------------------------------------------- summaries
    fun marketSummary(): String {
        if (data.empty) return Strings.t("DZ Rate · no data synced yet")
        val lines = ArrayList<String>()
        lines.add("DZ Rate · ${data.today}")
        for (item in data.gold) {
            lines.add(
                Strings.t(
                    "Gold %dK: %s DZD/g (%s)",
                    item.karat, Presenter.fmtRate(item.price, 0),
                    Presenter.fmtPct(item.changePct)
                )
            )
        }
        val summaryCodes = Const.TRACKED + FeatureCalc.favouriteCodes(settings)
        for (item in data.fx.filter { it.code in summaryCodes }) {
            if (item.officialSource == "world_cross") {
                lines.add(
                    Strings.t(
                        "%s: derived %s DZD (not BoA-published)",
                        item.code, Presenter.fmtRate(item.official)
                    )
                )
                continue
            }
            val gap = item.gapPct
            val gapTxt = if (gap == null) "—" else String.format(Locale.US, "%.1f%%", gap)
            lines.add(
                Strings.t(
                    "%s: buy %s / sell %s · official %s · gap %s",
                    item.code, Presenter.fmtRate(item.buy), Presenter.fmtRate(item.sell),
                    Presenter.fmtRate(item.official), gapTxt
                )
            )
        }
        val worldCount = data.fx.count { it.officialSource == "world_cross" }
        if (worldCount > 0) {
            lines.add(
                Strings.t(
                    "Plus %d world currencies as derived official-equivalent cross-rates (not BoA-published)",
                    worldCount
                )
            )
        }
        lines.add(Strings.t("Square Port-Saïd parallel · Bank of Algeria official"))
        lines.add(Strings.t("Informational only · not financial advice"))
        return lines.joinToString("\n")
    }

    fun historySummary(
        series: List<SeriesPoint>, isGold: Boolean, asset: String, rangeLabel: String
    ): String {
        val stats = Presenter.seriesStats(series, isGold)
        val lines = ArrayList<String>()
        lines.add(Strings.t("DZ Rate · %s · %s", asset, Strings.t(rangeLabel)))
        if (stats.count == 0) {
            lines.add(Strings.t("No observations in this range."))
        } else {
            val unit = if (isGold) " DZD/g" else " DZD"
            val digits = if (isGold) 0 else 2
            lines.add(
                Strings.t(
                    "Last %s%s (%s)",
                    Presenter.fmtRate(stats.last, digits), unit, Presenter.fmtPct(stats.changePct)
                )
            )
            lines.add(
                Strings.t(
                    "High %s · Low %s · %d days",
                    Presenter.fmtRate(stats.high, digits),
                    Presenter.fmtRate(stats.low, digits), stats.count
                )
            )
            lines.add(
                Strings.t(
                    "From %s to %s",
                    Presenter.friendlyDay(stats.firstDay), Presenter.friendlyDay(stats.lastDay)
                )
            )
            lines.add(Strings.t("Recent:"))
            for (item in series.takeLast(5)) {
                if (isGold) {
                    lines.add(
                        Strings.t("- %s: %s DZD/g", item.day, Presenter.fmtRate(item.price, 0))
                    )
                } else {
                    lines.add(
                        Strings.t(
                            "- %s: buy %s / sell %s / official %s",
                            item.day, Presenter.fmtRate(item.buy),
                            Presenter.fmtRate(item.sell), Presenter.fmtRate(item.official)
                        )
                    )
                }
            }
        }
        lines.add(Strings.t("Informational only · not financial advice"))
        return lines.joinToString("\n")
    }

    // ------------------------------------------------------------------ save
    fun scheduleSave() {
        handler.removeCallbacks(saveRunnable)
        handler.postDelayed(saveRunnable, 350)
    }

    fun saveSettings() {
        handler.removeCallbacks(saveRunnable)
        saveSettingsNow()
    }

    private fun saveSettingsNow() {
        if (!::settingsPath.isInitialized) return
        if (destroyed) {
            // Best-effort synchronous flush after teardown so queued settings are not lost.
            try {
                Theme.saveSettings(settingsPath, LinkedHashMap(settings))
            } catch (_: Exception) {
            }
            return
        }
        settings["tab"] = currentTab
        val snapshot = LinkedHashMap(settings)
        val path = settingsPath
        try {
            saveExecutor.execute { Theme.saveSettings(path, snapshot) }
        } catch (_: Exception) {
            try {
                Theme.saveSettings(path, snapshot)
            } catch (_: Exception) {
            }
        }
    }
}
