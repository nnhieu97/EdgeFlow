package com.hieu.edgegesture.ui.overlay

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.hieu.edgegesture.data.GesturePrefs
import com.hieu.edgegesture.model.IndicatorTheme
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Full-screen ColorOS-styled "Âm lượng hệ thống" panel opened from the (...) button below the
 * compact EdgeFlow volume bar. Provides 4 vertical glass sliders (Media, Ring, Notification,
 * Alarm) and a bottom "Cài đặt" button that opens Android Sound & Vibration settings.
 */
class FloatingSystemVolumeOverlay(
    private val context: Context,
    private val windowManager: WindowManager,
    private val prefs: GesturePrefs,
) {
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val handler = Handler(Looper.getMainLooper())
    private val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    }

    private var rootView: View? = null
    private var contentContainer: LinearLayout? = null
    private val sliderViews = mutableListOf<SystemStreamPillView>()
    private var volumeReceiverRegistered = false
    private var isDismissing = false
    private var lastInteractionMs = 0L
    private var dndToastShownThisSession = false

    private val autoDismissRunnable: Runnable = Runnable {
        if (sliderViews.any { it.isActivelyDragging() }) return@Runnable
        val elapsed = SystemClock.elapsedRealtime() - lastInteractionMs
        val timeout = inactivityTimeoutMs()
        if (elapsed < timeout - 40L) {
            handler.postDelayed(autoDismissRunnable, timeout - elapsed)
            return@Runnable
        }
        dismiss()
    }

    private val delayedSyncRunnable = Runnable {
        sliderViews.forEach { it.syncFromSystem(animated = true) }
    }

    private val volumeReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            val action = intent?.action ?: return
            if (action == VOLUME_CHANGED_ACTION || action == AudioManager.RINGER_MODE_CHANGED_ACTION) {
                sliderViews.forEach { it.syncFromSystem(animated = true) }
                if (sliderViews.none { it.isActivelyDragging() }) {
                    resetDismissTimer()
                }
            }
        }
    }

    fun isShowing(): Boolean = rootView != null

    fun dismiss(immediate: Boolean = false) {
        handler.removeCallbacks(autoDismissRunnable)
        handler.removeCallbacks(delayedSyncRunnable)
        unregisterVolumeReceiver()

        val root = rootView ?: return
        if (immediate) {
            rootView = null
            contentContainer = null
            sliderViews.clear()
            isDismissing = false
            runCatching { windowManager.removeView(root) }
            return
        }
        if (isDismissing) return
        isDismissing = true

        val content = contentContainer
        content?.animate()
            ?.alpha(0f)
            ?.scaleX(0.95f)
            ?.scaleY(0.95f)
            ?.setDuration(150L)
            ?.start()
        root.animate()
            .alpha(0f)
            .setDuration(165L)
            .withEndAction {
                rootView = null
                contentContainer = null
                sliderViews.clear()
                isDismissing = false
                runCatching { windowManager.removeView(root) }
            }
            .start()
    }

    fun show() {
        dismiss(immediate = true)
        dndToastShownThisSession = false

        val density = context.resources.displayMetrics.density
        val screenW = context.resources.displayMetrics.widthPixels
        val isDark = resolveIsDarkTheme()
        val blurEnabled = runCatching { windowManager.isCrossWindowBlurEnabled }.getOrDefault(false)

        val backdropColor = when {
            isDark && blurEnabled -> 0xA8101420.toInt()
            isDark -> 0xD6101420.toInt()
            blurEnabled -> 0xB8F1F3F8.toInt()
            else -> 0xE6EEF1F7.toInt()
        }
        val fgTextColor = if (isDark) 0xF5FFFFFF.toInt() else 0xEB16191E.toInt()
        val subTextColor = if (isDark) 0xDEFFFFFF.toInt() else 0xCC2C3038.toInt()

        val root = object : FrameLayout(context) {
            override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                if (event.keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP) {
                    dismiss()
                    return true
                }
                return super.dispatchKeyEvent(event)
            }
        }.apply {
            setBackgroundColor(backdropColor)
            isFocusableInTouchMode = true
            setOnClickListener { dismiss() }
        }

        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            clipChildren = false
            clipToPadding = false
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER,
            )
        }

        // Top speaker icon + "Âm lượng hệ thống"
        val headerIcon = HeaderSpeakerIconView(context, fgTextColor).apply {
            val size = (38f * density).roundToInt()
            layoutParams = LinearLayout.LayoutParams(size, size).apply {
                bottomMargin = (10f * density).roundToInt()
            }
        }
        val headerTitle = TextView(context).apply {
            text = "Âm lượng hệ thống"
            setTextColor(fgTextColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16.5f)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                bottomMargin = (44f * density).roundToInt()
            }
        }
        content.addView(headerIcon)
        content.addView(headerTitle)

        // 4 vertical glass sliders row (Media, Ring, Notification, Alarm)
        val horizontalMargin = (22f * density).roundToInt()
        val rowTargetW = min(screenW - horizontalMargin * 2, (364f * density).roundToInt())
            .coerceAtLeast((260f * density).roundToInt())
        val colWidth = rowTargetW / 4
        val pillW = min((52f * density).roundToInt(), (colWidth - (16f * density).roundToInt()).coerceAtLeast((42f * density).roundToInt()))
        val pillH = (204f * density).roundToInt()
        val touchPadH = ((colWidth - pillW) / 2).coerceAtLeast((6f * density).roundToInt())
        val touchPadV = (8f * density).roundToInt()

        val slidersRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_HORIZONTAL or Gravity.TOP
            clipChildren = false
            clipToPadding = false
            layoutParams = LinearLayout.LayoutParams(
                rowTargetW,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                bottomMargin = (46f * density).roundToInt()
            }
        }

        val streams = listOf(
            StreamSpec(AudioManager.STREAM_MUSIC, "Nội dung\nnghe nhìn", StreamIcon.MEDIA),
            StreamSpec(AudioManager.STREAM_RING, "Chuông", StreamIcon.RING),
            StreamSpec(AudioManager.STREAM_NOTIFICATION, "Thông báo", StreamIcon.NOTIFICATION),
            StreamSpec(AudioManager.STREAM_ALARM, "Chuông báo", StreamIcon.ALARM),
        )

        sliderViews.clear()
        streams.forEach { spec ->
            val col = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                clipChildren = false
                clipToPadding = false
                layoutParams = LinearLayout.LayoutParams(colWidth, LinearLayout.LayoutParams.WRAP_CONTENT)
            }

            val pill = SystemStreamPillView(
                context = context,
                spec = spec,
                isDark = isDark,
                hPadPx = touchPadH.toFloat(),
                vPadPx = touchPadV.toFloat(),
            ).apply {
                layoutParams = LinearLayout.LayoutParams(
                    pillW + touchPadH * 2,
                    pillH + touchPadV * 2,
                )
            }
            sliderViews.add(pill)

            val label = TextView(context).apply {
                text = spec.label
                setTextColor(subTextColor)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.2f)
                gravity = Gravity.CENTER_HORIZONTAL
                maxLines = 2
                setLineSpacing(2f * density, 1.05f)
                val sidePad = (2f * density).roundToInt()
                setPadding(sidePad, (6f * density).roundToInt(), sidePad, 0)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                )
            }

            col.addView(pill)
            col.addView(label)
            slidersRow.addView(col)
        }
        content.addView(slidersRow)

        // Bottom circular "Cài đặt" button + label
        val settingsGroup = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            val p = (6f * density).roundToInt()
            setPadding(p, p, p, p)
        }
        val settingsCircle = SettingsGlassCircleView(context, isDark).apply {
            val size = (58f * density).roundToInt()
            layoutParams = LinearLayout.LayoutParams(size, size).apply {
                bottomMargin = (8f * density).roundToInt()
            }
        }
        val settingsLabel = TextView(context).apply {
            text = "Cài đặt"
            setTextColor(fgTextColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            gravity = Gravity.CENTER
        }
        settingsGroup.addView(settingsCircle)
        settingsGroup.addView(settingsLabel)
        settingsGroup.setOnClickListener {
            triggerTickHaptic()
            settingsCircle.animate()
                .scaleX(0.90f)
                .scaleY(0.90f)
                .setDuration(75L)
                .withEndAction {
                    dismiss()
                    openSystemSoundSettings()
                }
                .start()
        }
        content.addView(settingsGroup)

        root.addView(content)

        // Entrance animation
        root.alpha = 0f
        content.alpha = 0f
        content.scaleX = 0.94f
        content.scaleY = 0.94f
        root.animate().alpha(1f).setDuration(190L).start()
        content.animate()
            .alpha(1f)
            .scaleX(1f)
            .scaleY(1f)
            .setInterpolator(PathInterpolator(0.22f, 1f, 0.36f, 1f))
            .setDuration(210L)
            .start()

        val wmParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_BLUR_BEHIND,
            PixelFormat.TRANSLUCENT,
        ).apply {
            blurBehindRadius = (44f * density).roundToInt()
        }

        runCatching {
            windowManager.addView(root, wmParams)
            rootView = root
            contentContainer = content
            root.requestFocus()
            registerVolumeReceiver()
            resetDismissTimer()
        }
    }

    private fun openSystemSoundSettings() {
        val soundIntent = Intent(Settings.ACTION_SOUND_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching {
            context.startActivity(soundIntent)
        }.onFailure {
            val fallbackIntent = Intent(Settings.ACTION_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching { context.startActivity(fallbackIntent) }
                .onFailure {
                    Toast.makeText(context, "Không thể mở cài đặt âm thanh", Toast.LENGTH_SHORT).show()
                }
        }
    }

    private fun inactivityTimeoutMs(): Long = maxOf(prefs.volumeBarTimeoutMs + 2500L, 5500L)

    private fun markInteracted() {
        lastInteractionMs = SystemClock.elapsedRealtime()
        handler.removeCallbacks(autoDismissRunnable)
    }

    private fun resetDismissTimer() {
        lastInteractionMs = SystemClock.elapsedRealtime()
        handler.removeCallbacks(autoDismissRunnable)
        handler.postDelayed(autoDismissRunnable, inactivityTimeoutMs())
    }

    private fun triggerTickHaptic() {
        if (!prefs.vibrationEnabled) return
        vibrator?.takeIf { it.hasVibrator() }?.let { vib ->
            runCatching { vib.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK)) }
        }
    }

    private fun registerVolumeReceiver() {
        if (volumeReceiverRegistered) return
        runCatching {
            ContextCompat.registerReceiver(
                context,
                volumeReceiver,
                IntentFilter().apply {
                    addAction(VOLUME_CHANGED_ACTION)
                    addAction(AudioManager.RINGER_MODE_CHANGED_ACTION)
                },
                ContextCompat.RECEIVER_EXPORTED,
            )
            volumeReceiverRegistered = true
        }
    }

    private fun unregisterVolumeReceiver() {
        if (!volumeReceiverRegistered) return
        runCatching { context.unregisterReceiver(volumeReceiver) }
        volumeReceiverRegistered = false
    }

    private fun resolveIsDarkTheme(): Boolean = when (prefs.indicatorTheme) {
        IndicatorTheme.COLOROS_DARK -> true
        IndicatorTheme.COLOROS_LIGHT -> false
        IndicatorTheme.ACCENT_PILL -> true
        IndicatorTheme.COLOROS_SYNC -> {
            val mask = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
            mask == Configuration.UI_MODE_NIGHT_YES
        }
    }

    private enum class StreamIcon {
        MEDIA,
        RING,
        NOTIFICATION,
        ALARM,
    }

    private data class StreamSpec(
        val streamType: Int,
        val label: String,
        val icon: StreamIcon,
    )

    @SuppressLint("ViewConstructor")
    private inner class SystemStreamPillView(
        context: Context,
        private val spec: StreamSpec,
        private val isDark: Boolean,
        private val hPadPx: Float,
        private val vPadPx: Float,
    ) : View(context) {

        private val density = resources.displayMetrics.density
        private val rect = RectF()
        private val clipPath = Path()
        private val speakerBody = RectF()
        private val speakerCone = Path()
        private val iconPath = Path()

        private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.TRANSPARENT
            setShadowLayer(8f * density, 0f, 2.5f * density, 0x2E000000)
        }
        private val glassBasePaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val glassInnerGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val topGlassRimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 0.85f * density
        }
        private val liquidPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val iconFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
        }
        private val iconStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2.0f * density
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }

        private val minVol: Int = runCatching {
            audioManager.getStreamMinVolume(spec.streamType)
        }.getOrDefault(0).coerceAtLeast(0)
        private val maxVol: Int = audioManager.getStreamMaxVolume(spec.streamType)
            .coerceAtLeast(minVol + 1)

        private var displayRatio = 0.5f
        private var dragStartY = 0f
        private var dragStartRatio = 0.5f
        private var lastAppliedVol = -1
        private var lastHapticVol = -1
        private var isDragging = false
        private var levelAnimator: ValueAnimator? = null
        private val easeOut = PathInterpolator(0.22f, 1f, 0.36f, 1f)

        init {
            setLayerType(LAYER_TYPE_HARDWARE, null)
            syncFromSystem(animated = false)
        }

        fun isActivelyDragging(): Boolean = isDragging

        private fun readSystemRatio(): Float {
            val cur = audioManager.getStreamVolume(spec.streamType).coerceIn(minVol, maxVol)
            val span = (maxVol - minVol).coerceAtLeast(1)
            return ((cur - minVol).toFloat() / span.toFloat()).coerceIn(0f, 1f)
        }

        fun syncFromSystem(animated: Boolean) {
            if (isDragging) return
            val next = readSystemRatio()
            levelAnimator?.cancel()
            if (!animated) {
                displayRatio = next
                invalidate()
                return
            }
            val start = displayRatio
            if (abs(start - next) < 0.002f) {
                displayRatio = next
                invalidate()
                return
            }
            levelAnimator = ValueAnimator.ofFloat(start, next).apply {
                duration = 140L
                interpolator = easeOut
                addUpdateListener {
                    displayRatio = it.animatedValue as Float
                    invalidate()
                }
                start()
            }
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    parent?.requestDisallowInterceptTouchEvent(true)
                    levelAnimator?.cancel()
                    handler.removeCallbacks(delayedSyncRunnable)
                    markInteracted()
                    isDragging = true
                    dragStartY = event.y
                    val cur = audioManager.getStreamVolume(spec.streamType).coerceIn(minVol, maxVol)
                    lastAppliedVol = cur
                    lastHapticVol = cur
                    dragStartRatio = readSystemRatio()
                    displayRatio = dragStartRatio
                    animate().scaleX(1.05f).scaleY(1.02f).setDuration(95L).start()
                    invalidate()
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (!isDragging) return false
                    markInteracted()
                    val usableTrackPx = (height - vPadPx * 2f - 12f * density).coerceAtLeast(64f * density)
                    val deltaFraction = (dragStartY - event.y) / usableTrackPx
                    val nextFraction = (dragStartRatio + deltaFraction).coerceIn(0f, 1f)
                    displayRatio = nextFraction
                    applyVolumeFraction(nextFraction)
                    invalidate()
                    return true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (!isDragging) return false
                    isDragging = false
                    applyVolumeFraction(displayRatio)
                    animate().scaleX(1f).scaleY(1f).setDuration(140L).start()
                    handler.removeCallbacks(delayedSyncRunnable)
                    handler.postDelayed(delayedSyncRunnable, 90L)
                    resetDismissTimer()
                    return true
                }
            }
            return super.onTouchEvent(event)
        }

        private fun applyVolumeFraction(fraction: Float) {
            val span = (maxVol - minVol).coerceAtLeast(1)
            val targetVol = (minVol + (fraction * span).roundToInt()).coerceIn(minVol, maxVol)
            if (targetVol == lastAppliedVol) return

            val hapticStep = max(1, span / 16)
            val shouldVibrate = lastHapticVol < 0 ||
                abs(targetVol - lastHapticVol) >= hapticStep ||
                targetVol == minVol ||
                targetVol == maxVol

            val applied = runCatching {
                audioManager.setStreamVolume(spec.streamType, targetVol, 0)
                true
            }.getOrElse { err ->
                if (err is SecurityException && targetVol == 0 && maxVol >= 1) {
                    // Android blocks muting Ring/Notification to 0 via setStreamVolume without DND policy access
                    val fallbackApplied = runCatching {
                        audioManager.setStreamVolume(spec.streamType, 1, 0)
                        true
                    }.getOrDefault(false)
                    if (!dndToastShownThisSession) {
                        dndToastShownThisSession = true
                        Toast.makeText(
                            context,
                            "Hệ thống giới hạn tắt hẳn âm ${spec.label.replace('\n', ' ')} khi chưa cấp quyền Không làm phiền",
                            Toast.LENGTH_SHORT,
                        ).show()
                    }
                    fallbackApplied
                } else {
                    false
                }
            }

            if (applied) {
                lastAppliedVol = audioManager.getStreamVolume(spec.streamType).coerceIn(minVol, maxVol)
                if (shouldVibrate) {
                    lastHapticVol = targetVol
                    triggerTickHaptic()
                }
            }
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            if (width <= 0 || height <= 0) return

            rect.set(
                hPadPx,
                vPadPx,
                width - hPadPx,
                height - vPadPx,
            )
            val radius = rect.width() * 0.5f

            canvas.drawRoundRect(rect, radius, radius, shadowPaint)

            glassBasePaint.shader = LinearGradient(
                rect.left,
                rect.top,
                rect.right,
                rect.bottom,
                intArrayOf(
                    if (isDark) 0x3EFFFFFF else 0x7CF4F4F6.toInt(),
                    if (isDark) 0x2EFFFFFF else 0x66F8F8FA,
                ),
                null,
                Shader.TileMode.CLAMP,
            )
            canvas.drawRoundRect(rect, radius, radius, glassBasePaint)

            clipPath.reset()
            clipPath.addRoundRect(rect, radius, radius, Path.Direction.CW)
            canvas.save()
            canvas.clipPath(clipPath)

            glassInnerGlowPaint.shader = LinearGradient(
                rect.left,
                rect.top,
                rect.left,
                rect.top + rect.height() * 0.5f,
                0x1FFFFFFF,
                0x00FFFFFF,
                Shader.TileMode.CLAMP,
            )
            canvas.drawRect(rect, glassInnerGlowPaint)

            topGlassRimPaint.shader = LinearGradient(
                rect.left,
                rect.top,
                rect.right,
                rect.bottom,
                intArrayOf(
                    0x3DFFFFFF,
                    0x14FFFFFF,
                    0x00FFFFFF,
                ),
                floatArrayOf(0f, 0.45f, 1f),
                Shader.TileMode.CLAMP,
            )
            canvas.drawRoundRect(
                rect.left + 0.4f * density,
                rect.top + 0.4f * density,
                rect.right - 0.4f * density,
                rect.bottom - 0.4f * density,
                radius,
                radius,
                topGlassRimPaint,
            )

            if (displayRatio > 0.004f) {
                val fillTop = rect.bottom - rect.height() * displayRatio.coerceIn(0f, 1f)
                liquidPaint.color = 0xF2EFEFF1.toInt()
                canvas.drawRect(rect.left, fillTop, rect.right, rect.bottom, liquidPaint)
            }
            canvas.restore()

            val iconY = rect.bottom - 24f * density
            val overWhite = displayRatio > 0.14f
            val fg = when {
                overWhite -> 0xFF424246.toInt()
                displayRatio <= 0.02f && isDark -> 0x99FFFFFF.toInt()
                isDark -> 0xEBFFFFFF.toInt()
                else -> 0xCC3C3C40.toInt()
            }
            when (spec.icon) {
                StreamIcon.MEDIA -> drawMediaSpeakerIcon(canvas, rect.centerX(), iconY, fg)
                StreamIcon.RING -> drawRingNoteIcon(canvas, rect.centerX(), iconY, fg)
                StreamIcon.NOTIFICATION -> drawNotificationBellIcon(canvas, rect.centerX(), iconY, fg)
                StreamIcon.ALARM -> drawAlarmClockIcon(canvas, rect.centerX(), iconY, fg)
            }
        }

        private fun drawMediaSpeakerIcon(canvas: Canvas, cx: Float, cy: Float, fg: Int) {
            iconFillPaint.color = fg
            iconStrokePaint.color = fg
            iconStrokePaint.strokeWidth = 2.0f * density

            val s = 6.6f * density
            speakerBody.set(cx - s * 1.18f, cy - s * 0.46f, cx - s * 0.42f, cy + s * 0.46f)
            canvas.drawRoundRect(speakerBody, 1.8f * density, 1.8f * density, iconFillPaint)

            speakerCone.reset()
            speakerCone.moveTo(cx - s * 0.65f, cy - s * 0.44f)
            speakerCone.lineTo(cx + s * 0.24f, cy - s * 1.04f)
            speakerCone.quadTo(cx + s * 0.36f, cy - s * 1.08f, cx + s * 0.36f, cy - s * 0.90f)
            speakerCone.lineTo(cx + s * 0.36f, cy + s * 0.90f)
            speakerCone.quadTo(cx + s * 0.36f, cy + s * 1.08f, cx + s * 0.24f, cy + s * 1.04f)
            speakerCone.lineTo(cx - s * 0.65f, cy + s * 0.44f)
            speakerCone.close()
            canvas.drawPath(speakerCone, iconFillPaint)

            if (displayRatio > 0.02f) {
                val innerArc = RectF(cx - s * 0.02f, cy - s * 0.56f, cx + s * 0.88f, cy + s * 0.56f)
                canvas.drawArc(innerArc, -46f, 92f, false, iconStrokePaint)
                if (displayRatio > 0.42f) {
                    val outerArc = RectF(cx + s * 0.08f, cy - s * 0.96f, cx + s * 1.34f, cy + s * 0.96f)
                    canvas.drawArc(outerArc, -48f, 96f, false, iconStrokePaint)
                }
            } else {
                canvas.drawLine(cx + s * 0.62f, cy - s * 0.40f, cx + s * 1.22f, cy + s * 0.40f, iconStrokePaint)
                canvas.drawLine(cx + s * 1.22f, cy - s * 0.40f, cx + s * 0.62f, cy + s * 0.40f, iconStrokePaint)
            }
        }

        private fun drawRingNoteIcon(canvas: Canvas, cx: Float, cy: Float, fg: Int) {
            iconFillPaint.color = fg
            iconStrokePaint.color = fg
            iconStrokePaint.strokeWidth = 2.0f * density

            val s = 7.2f * density
            // Eighth-note with flag/beam matching ColorOS ringtone icon
            val headR = s * 0.36f
            val headCx = cx - s * 0.22f
            val headCy = cy + s * 0.56f
            canvas.drawCircle(headCx, headCy, headR, iconFillPaint)

            val stemX = headCx + headR - 0.9f * density
            val stemTop = cy - s * 0.92f
            canvas.drawLine(stemX, headCy, stemX, stemTop, iconStrokePaint)

            iconPath.reset()
            iconPath.moveTo(stemX, stemTop)
            iconPath.quadTo(stemX + s * 0.72f, stemTop + s * 0.16f, stemX + s * 0.68f, stemTop + s * 0.72f)
            canvas.drawPath(iconPath, iconStrokePaint)

            if (displayRatio <= 0.02f) {
                drawMuteSlash(canvas, cx, cy, s * 1.05f, fg)
            }
        }

        private fun drawNotificationBellIcon(canvas: Canvas, cx: Float, cy: Float, fg: Int) {
            iconFillPaint.color = fg
            iconStrokePaint.color = fg
            iconStrokePaint.strokeWidth = 1.9f * density

            val s = 7.4f * density
            // Top finial dot
            canvas.drawCircle(cx, cy - s * 0.95f, 1.4f * density, iconFillPaint)

            // Bell dome
            iconPath.reset()
            iconPath.moveTo(cx - s * 0.85f, cy + s * 0.46f)
            iconPath.lineTo(cx - s * 0.68f, cy + s * 0.20f)
            iconPath.cubicTo(
                cx - s * 0.62f,
                cy - s * 0.52f,
                cx - s * 0.36f,
                cy - s * 0.82f,
                cx,
                cy - s * 0.82f,
            )
            iconPath.cubicTo(
                cx + s * 0.36f,
                cy - s * 0.82f,
                cx + s * 0.62f,
                cy - s * 0.52f,
                cx + s * 0.68f,
                cy + s * 0.20f,
            )
            iconPath.lineTo(cx + s * 0.85f, cy + s * 0.46f)
            iconPath.close()
            canvas.drawPath(iconPath, iconFillPaint)

            // Bottom clapper
            val clapperRect = RectF(cx - s * 0.24f, cy + s * 0.54f, cx + s * 0.24f, cy + s * 0.92f)
            canvas.drawArc(clapperRect, 0f, 180f, true, iconFillPaint)

            if (displayRatio <= 0.02f) {
                drawMuteSlash(canvas, cx, cy, s * 1.05f, fg)
            }
        }

        private fun drawAlarmClockIcon(canvas: Canvas, cx: Float, cy: Float, fg: Int) {
            iconFillPaint.color = fg
            iconStrokePaint.color = fg
            iconStrokePaint.strokeWidth = 1.9f * density

            val s = 7.4f * density
            val clockR = s * 0.82f
            val clockCy = cy + s * 0.12f

            // Two top alarm ears
            val earLeft = RectF(cx - s * 1.02f, cy - s * 1.05f, cx - s * 0.36f, cy - s * 0.42f)
            val earRight = RectF(cx + s * 0.36f, cy - s * 1.05f, cx + s * 1.02f, cy - s * 0.42f)
            canvas.drawArc(earLeft, 150f, 145f, false, iconStrokePaint)
            canvas.drawArc(earRight, -115f, 145f, false, iconStrokePaint)

            // Solid clock body
            canvas.drawCircle(cx, clockCy, clockR, iconFillPaint)

            // Cut-out clock hands using contrast color
            val handColor = when {
                displayRatio > 0.14f -> 0xF2EFEFF1.toInt()
                isDark -> 0xFF20242E.toInt()
                else -> 0xF2F4F4F6.toInt()
            }
            iconStrokePaint.color = handColor
            iconStrokePaint.strokeWidth = 1.75f * density
            canvas.drawLine(cx, clockCy, cx, clockCy - clockR * 0.52f, iconStrokePaint)
            canvas.drawLine(cx, clockCy, cx + clockR * 0.40f, clockCy + clockR * 0.24f, iconStrokePaint)

            if (displayRatio <= 0.02f) {
                drawMuteSlash(canvas, cx, cy, s * 1.05f, fg)
            }
        }

        private fun drawMuteSlash(canvas: Canvas, cx: Float, cy: Float, halfLen: Float, fg: Int) {
            iconStrokePaint.color = fg
            iconStrokePaint.strokeWidth = 2.0f * density
            canvas.drawLine(cx - halfLen, cy - halfLen, cx + halfLen, cy + halfLen, iconStrokePaint)
        }
    }

    private class HeaderSpeakerIconView(
        context: Context,
        private val fgColor: Int,
    ) : View(context) {
        private val density = resources.displayMetrics.density
        private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = fgColor
            style = Paint.Style.FILL
        }
        private val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = fgColor
            style = Paint.Style.STROKE
            strokeWidth = 2.8f * density
            strokeCap = Paint.Cap.ROUND
        }
        private val body = RectF()
        private val cone = Path()

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val cx = width * 0.5f - 2.5f * density
            val cy = height * 0.5f
            val s = min(width, height) * 0.27f

            body.set(cx - s * 1.15f, cy - s * 0.48f, cx - s * 0.40f, cy + s * 0.48f)
            canvas.drawRoundRect(body, 2.4f * density, 2.4f * density, fillPaint)

            cone.reset()
            cone.moveTo(cx - s * 0.62f, cy - s * 0.45f)
            cone.lineTo(cx + s * 0.28f, cy - s * 1.08f)
            cone.quadTo(cx + s * 0.42f, cy - s * 1.12f, cx + s * 0.42f, cy - s * 0.92f)
            cone.lineTo(cx + s * 0.42f, cy + s * 0.92f)
            cone.quadTo(cx + s * 0.42f, cy + s * 1.12f, cx + s * 0.28f, cy + s * 1.08f)
            cone.lineTo(cx - s * 0.62f, cy + s * 0.45f)
            cone.close()
            canvas.drawPath(cone, fillPaint)

            val innerArc = RectF(cx + s * 0.02f, cy - s * 0.60f, cx + s * 0.94f, cy + s * 0.60f)
            canvas.drawArc(innerArc, -46f, 92f, false, arcPaint)
            val outerArc = RectF(cx + s * 0.14f, cy - s * 1.02f, cx + s * 1.44f, cy + s * 1.02f)
            canvas.drawArc(outerArc, -48f, 96f, false, arcPaint)
        }
    }

    @SuppressLint("ViewConstructor")
    private class SettingsGlassCircleView(
        context: Context,
        private val isDark: Boolean,
    ) : View(context) {
        private val density = resources.displayMetrics.density
        private val rect = RectF()
        private val clipPath = Path()
        private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.TRANSPARENT
            setShadowLayer(8f * density, 0f, 2.5f * density, 0x2E000000)
        }
        private val glassBasePaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val glassInnerGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 0.9f * density
        }
        private val gearStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2.0f * density
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            color = if (isDark) 0xF2FFFFFF.toInt() else 0xD62A2E36.toInt()
        }
        private val gearPath = Path()

        init {
            setLayerType(LAYER_TYPE_HARDWARE, null)
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val pad = 4f * density
            rect.set(pad, pad, width - pad, height - pad)
            val radius = rect.width() * 0.5f

            canvas.drawRoundRect(rect, radius, radius, shadowPaint)

            glassBasePaint.shader = LinearGradient(
                rect.left,
                rect.top,
                rect.right,
                rect.bottom,
                intArrayOf(
                    if (isDark) 0x3EFFFFFF else 0x7CF4F4F6.toInt(),
                    if (isDark) 0x2CFFFFFF else 0x66F8F8FA,
                ),
                null,
                Shader.TileMode.CLAMP,
            )
            canvas.drawRoundRect(rect, radius, radius, glassBasePaint)

            clipPath.reset()
            clipPath.addRoundRect(rect, radius, radius, Path.Direction.CW)
            canvas.save()
            canvas.clipPath(clipPath)

            glassInnerGlowPaint.shader = LinearGradient(
                rect.left,
                rect.top,
                rect.left,
                rect.top + rect.height() * 0.5f,
                0x22FFFFFF,
                0x00FFFFFF,
                Shader.TileMode.CLAMP,
            )
            canvas.drawRect(rect, glassInnerGlowPaint)

            rimPaint.shader = LinearGradient(
                rect.left,
                rect.top,
                rect.right,
                rect.bottom,
                intArrayOf(0x45FFFFFF, 0x16FFFFFF, 0x00FFFFFF),
                floatArrayOf(0f, 0.45f, 1f),
                Shader.TileMode.CLAMP,
            )
            canvas.drawRoundRect(
                rect.left + 0.45f * density,
                rect.top + 0.45f * density,
                rect.right - 0.45f * density,
                rect.bottom - 0.45f * density,
                radius,
                radius,
                rimPaint,
            )
            canvas.restore()

            drawGearIcon(canvas, rect.centerX(), rect.centerY(), rect.width() * 0.24f)
        }

        private fun drawGearIcon(canvas: Canvas, cx: Float, cy: Float, r: Float) {
            val teeth = 6
            val outerR = r * 1.02f
            val innerR = r * 0.72f
            val toothHalfAngle = (PI / (teeth * 3.0)).toFloat()

            gearPath.reset()
            for (i in 0 until teeth) {
                val baseAngle = (i * 2.0 * PI / teeth - PI / 2.0).toFloat()
                val a1 = baseAngle - toothHalfAngle * 1.5f
                val a2 = baseAngle - toothHalfAngle * 0.85f
                val a3 = baseAngle + toothHalfAngle * 0.85f
                val a4 = baseAngle + toothHalfAngle * 1.5f

                val x1 = cx + innerR * cos(a1)
                val y1 = cy + innerR * sin(a1)
                val x2 = cx + outerR * cos(a2)
                val y2 = cy + outerR * sin(a2)
                val x3 = cx + outerR * cos(a3)
                val y3 = cy + outerR * sin(a3)
                val x4 = cx + innerR * cos(a4)
                val y4 = cy + innerR * sin(a4)

                if (i == 0) gearPath.moveTo(x1, y1) else gearPath.lineTo(x1, y1)
                gearPath.lineTo(x2, y2)
                gearPath.lineTo(x3, y3)
                gearPath.lineTo(x4, y4)
            }
            gearPath.close()
            canvas.drawPath(gearPath, gearStrokePaint)
            canvas.drawCircle(cx, cy, r * 0.34f, gearStrokePaint)
        }
    }

    companion object {
        private const val VOLUME_CHANGED_ACTION = "android.media.VOLUME_CHANGED_ACTION"
    }
}
