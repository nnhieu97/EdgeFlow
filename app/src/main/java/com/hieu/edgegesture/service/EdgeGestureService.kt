package com.hieu.edgegesture.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import com.hieu.edgegesture.R
import com.hieu.edgegesture.action.ActionExecutor
import com.hieu.edgegesture.action.OverlayActionHost
import com.hieu.edgegesture.action.ShizukuHelper
import com.hieu.edgegesture.action.UsageStatsHelper
import com.hieu.edgegesture.data.GesturePrefs
import com.hieu.edgegesture.model.EdgeSide
import com.hieu.edgegesture.model.GestureDirection
import com.hieu.edgegesture.ui.MainActivity
import com.hieu.edgegesture.ui.overlay.EdgeFluidGestureView
import com.hieu.edgegesture.ui.overlay.EdgeHandleTouchView
import com.hieu.edgegesture.ui.overlay.FloatingQuickToolsOverlay
import com.hieu.edgegesture.ui.overlay.FloatingRecentSwitcherOverlay
import com.hieu.edgegesture.ui.overlay.FloatingVolumeStepperOverlay

/**
 * Foreground overlay service managing the left/right edge handles and fluid ColorOS-synced
 * gesture animation without registering any AccessibilityService.
 */
class EdgeGestureService : Service(), OverlayActionHost {

    private lateinit var prefs: GesturePrefs
    private lateinit var windowManager: WindowManager
    private lateinit var actionExecutor: ActionExecutor
    private lateinit var quickToolsOverlay: FloatingQuickToolsOverlay
    private lateinit var recentSwitcherOverlay: FloatingRecentSwitcherOverlay
    private lateinit var volumeStepperOverlay: FloatingVolumeStepperOverlay

    private var fluidView: EdgeFluidGestureView? = null
    private var leftHandle: EdgeHandleTouchView? = null
    private var rightHandle: EdgeHandleTouchView? = null

    private val handler = Handler(Looper.getMainLooper())
    private var isSnoozed = false
    private var isHiddenByExcludedApp = false
    private var isInAppPreview = false

    private val prefListener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
        handler.post {
            if (!prefs.serviceEnabled || !Settings.canDrawOverlays(this)) {
                stopSelf()
                return@post
            }
            if (prefs.shizukuModeEnabled) {
                ShizukuHelper.ensureBound(this)
            }
            refreshOverlays()
            scheduleExclusionMonitor()
        }
    }

    private val resumeFromSnoozeRunnable = Runnable {
        isSnoozed = false
        updateHandleVisibility()
    }

    private var lastKnownForegroundPkg: String? = null
    private var lastForegroundCheckMs = 0L

    private val exclusionCheckRunnable = object : Runnable {
        override fun run() {
            if (!prefs.autoHideExcludedApps || prefs.excludedPackages.isEmpty()) {
                lastKnownForegroundPkg = null
                lastForegroundCheckMs = 0L
                if (isHiddenByExcludedApp) {
                    isHiddenByExcludedApp = false
                    updateHandleVisibility()
                }
                return
            }
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            if (pm.isInteractive && UsageStatsHelper.hasUsageAccess(this@EdgeGestureService)) {
                val now = System.currentTimeMillis()
                val windowMs = if (lastKnownForegroundPkg == null || lastForegroundCheckMs == 0L) {
                    30 * 60_000L
                } else {
                    (now - lastForegroundCheckMs + 5_000L).coerceIn(10_000L, 60 * 60_000L)
                }
                lastForegroundCheckMs = now
                val detected = UsageStatsHelper.getCurrentForegroundPackage(this@EdgeGestureService, windowMs = windowMs)
                if (detected != null) {
                    lastKnownForegroundPkg = detected
                }
                val shouldHide = lastKnownForegroundPkg != null && lastKnownForegroundPkg in prefs.excludedPackages
                if (shouldHide != isHiddenByExcludedApp) {
                    isHiddenByExcludedApp = shouldHide
                    updateHandleVisibility()
                }
            }
            handler.postDelayed(this, 1200L)
        }
    }

    override fun onCreate() {
        super.onCreate()
        prefs = GesturePrefs(this)
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        actionExecutor = ActionExecutor(this, prefs, this)
        quickToolsOverlay = FloatingQuickToolsOverlay(this, windowManager, actionExecutor, ::snoozeHandles)
        recentSwitcherOverlay = FloatingRecentSwitcherOverlay(this, windowManager, actionExecutor)
        volumeStepperOverlay = FloatingVolumeStepperOverlay(this, windowManager, prefs)

        startForegroundNotification()
        prefs.registerListener(prefListener)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                prefs.serviceEnabled = false
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_SNOOZE -> {
                snoozeHandles(15_000L)
                return START_STICKY
            }
            ACTION_SET_PREVIEW -> {
                isInAppPreview = intent.getBooleanExtra(EXTRA_PREVIEW_VISIBLE, false)
                refreshOverlays()
                return START_STICKY
            }
        }
        if (intent?.hasExtra(EXTRA_PREVIEW_VISIBLE) == true) {
            isInAppPreview = intent.getBooleanExtra(EXTRA_PREVIEW_VISIBLE, false)
        }

        if (!prefs.serviceEnabled || !Settings.canDrawOverlays(this)) {
            stopSelf()
            return START_NOT_STICKY
        }

        if (prefs.shizukuModeEnabled) {
            ShizukuHelper.ensureBound(this)
        }
        refreshOverlays()
        scheduleExclusionMonitor()
        return START_STICKY
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        refreshOverlays()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        prefs.unregisterListener(prefListener)
        quickToolsOverlay.dismiss()
        recentSwitcherOverlay.dismiss()
        volumeStepperOverlay.dismissAll()
        removeAllOverlays()
        actionExecutor.release()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun showQuickTools(side: EdgeSide, anchorY: Float) {
        quickToolsOverlay.show(side, anchorY)
    }

    override fun showRecentSwitcher(side: EdgeSide, anchorY: Float) {
        recentSwitcherOverlay.show(side, anchorY)
    }

    override fun showVolumeStepper(side: EdgeSide, anchorY: Float) {
        volumeStepperOverlay.show(side, anchorY)
    }

    override fun snoozeHandles(durationMs: Long) {
        handler.removeCallbacks(resumeFromSnoozeRunnable)
        isSnoozed = true
        updateHandleVisibility()
        handler.postDelayed(resumeFromSnoozeRunnable, durationMs)
    }

    private fun handleCommit(side: EdgeSide, direction: GestureDirection, anchorY: Float) {
        val slot = prefs.getGestureSlot(side, direction)
        actionExecutor.execute(slot, side, anchorY)
    }

    private fun refreshOverlays() {
        if (!Settings.canDrawOverlays(this)) return

        val fView = ensureFluidOverlay()
        fView.applyAppearance(
            prefs.indicatorTheme,
            prefs.accentColor,
            prefs.indicatorScale,
            prefs.showActionLabelOnSwipe,
        )

        syncEdgeHandle(EdgeSide.LEFT, fView)
        syncEdgeHandle(EdgeSide.RIGHT, fView)
        updateHandleVisibility()
    }

    private fun ensureFluidOverlay(): EdgeFluidGestureView {
        fluidView?.let { return it }
        val view = EdgeFluidGestureView(this)
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        )
        runCatching {
            windowManager.addView(view, params)
            fluidView = view
        }
        return view
    }

    private fun syncEdgeHandle(side: EdgeSide, fView: EdgeFluidGestureView) {
        val cfg = prefs.getEdgeConfig(side)
        val existing = if (side == EdgeSide.LEFT) leftHandle else rightHandle
        if (!cfg.enabled) {
            if (existing != null) {
                runCatching { windowManager.removeView(existing) }
                if (side == EdgeSide.LEFT) leftHandle = null else rightHandle = null
            }
            return
        }

        val showPreview = !prefs.showHandlesOnlyInApp || isInAppPreview
        val params = buildHandleLayoutParams(side, cfg.yPercent, cfg.heightPercent, cfg.touchWidthDp)
        if (existing == null) {
            val view = EdgeHandleTouchView(this, side, prefs, fView, ::handleCommit)
            view.updateVisualStyle(prefs.handleColor, prefs.handleVisibleAlpha, showPreview)
            runCatching {
                windowManager.addView(view, params)
                if (side == EdgeSide.LEFT) leftHandle = view else rightHandle = view
            }
        } else {
            existing.updateVisualStyle(prefs.handleColor, prefs.handleVisibleAlpha, showPreview)
            runCatching { windowManager.updateViewLayout(existing, params) }
        }
    }

    private fun buildHandleLayoutParams(
        side: EdgeSide,
        yPercent: Float,
        heightPercent: Float,
        widthDp: Int,
    ): WindowManager.LayoutParams {
        val metrics = resources.displayMetrics
        val density = metrics.density
        val screenH = metrics.heightPixels
        val handleH = (screenH * heightPercent).toInt().coerceIn((72f * density).toInt(), (screenH * 0.8f).toInt())
        val centerY = (screenH * yPercent).toInt()
        val topY = (centerY - handleH / 2).coerceIn(0, (screenH - handleH).coerceAtLeast(0))

        return WindowManager.LayoutParams(
            (widthDp * density).toInt(),
            handleH,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = (if (side == EdgeSide.LEFT) Gravity.START else Gravity.END) or Gravity.TOP
            x = 0
            y = topY
        }
    }

    private fun updateHandleVisibility() {
        val vis = if (isSnoozed || isHiddenByExcludedApp) View.GONE else View.VISIBLE
        leftHandle?.visibility = vis
        rightHandle?.visibility = vis
    }

    private fun scheduleExclusionMonitor() {
        handler.removeCallbacks(exclusionCheckRunnable)
        if (prefs.autoHideExcludedApps && prefs.excludedPackages.isNotEmpty()) {
            handler.post(exclusionCheckRunnable)
        } else {
            lastKnownForegroundPkg = null
            lastForegroundCheckMs = 0L
            if (isHiddenByExcludedApp) {
                isHiddenByExcludedApp = false
                updateHandleVisibility()
            }
        }
    }

    private fun removeAllOverlays() {
        leftHandle?.let { runCatching { windowManager.removeView(it) } }
        rightHandle?.let { runCatching { windowManager.removeView(it) } }
        fluidView?.let { runCatching { windowManager.removeView(it) } }
        leftHandle = null
        rightHandle = null
        fluidView = null
    }

    private fun startForegroundNotification() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            "EdgeFlow Gesture Service",
            NotificationManager.IMPORTANCE_MIN,
        ).apply {
            description = "Giữ vùng vuốt cạnh hoạt động ổn định trên ColorOS"
            setShowBadge(false)
        }
        nm.createNotificationChannel(channel)

        val openAppIntent = PendingIntent.getActivity(
            this,
            1,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val snoozeIntent = PendingIntent.getService(
            this,
            2,
            Intent(this, EdgeGestureService::class.java).apply { action = ACTION_SNOOZE },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        val notification: Notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_gesture_tile)
            .setContentTitle("EdgeFlow đang hoạt động")
            .setContentText("Không dùng Trợ năng • Chạm để tùy chỉnh cử chỉ cạnh")
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setContentIntent(openAppIntent)
            .addAction(0, "Ẩn 15 giây", snoozeIntent)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIF_ID, notification)
        }
    }

    companion object {
        private const val CHANNEL_ID = "edge_flow_service"
        private const val NOTIF_ID = 1001
        const val ACTION_STOP = "com.hieu.edgegesture.ACTION_STOP"
        const val ACTION_SNOOZE = "com.hieu.edgegesture.ACTION_SNOOZE"
        const val ACTION_SET_PREVIEW = "com.hieu.edgegesture.ACTION_SET_PREVIEW"
        const val EXTRA_PREVIEW_VISIBLE = "preview_visible"

        fun syncRunningState(context: Context, inAppPreview: Boolean = false) {
            val prefs = GesturePrefs(context)
            val intent = Intent(context, EdgeGestureService::class.java).apply {
                putExtra(EXTRA_PREVIEW_VISIBLE, inAppPreview)
            }
            if (prefs.serviceEnabled && Settings.canDrawOverlays(context)) {
                context.startForegroundService(intent)
            } else {
                context.stopService(intent)
            }
        }

        fun setPreviewVisible(context: Context, visible: Boolean) {
            val prefs = GesturePrefs(context)
            if (!prefs.serviceEnabled || !Settings.canDrawOverlays(context)) return
            val intent = Intent(context, EdgeGestureService::class.java).apply {
                action = ACTION_SET_PREVIEW
                putExtra(EXTRA_PREVIEW_VISIBLE, visible)
            }
            runCatching { context.startService(intent) }
        }
    }
}
