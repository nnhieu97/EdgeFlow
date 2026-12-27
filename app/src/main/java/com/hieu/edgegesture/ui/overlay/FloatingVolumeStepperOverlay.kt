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
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.animation.PathInterpolator
import androidx.core.content.ContextCompat
import com.hieu.edgegesture.data.GesturePrefs
import com.hieu.edgegesture.model.EdgeSide
import com.hieu.edgegesture.model.IndicatorTheme
import kotlin.math.abs

/**
 * Standalone ColorOS 16-styled glass volume capsule aligned horizontally with the system
 * volume slider (~10dp from screen edge) and placed lower for one-handed thumb scrubbing.
 */
class FloatingVolumeStepperOverlay(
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

    private val systemVolumeOverlay = FloatingSystemVolumeOverlay(context, windowManager, prefs)
    private var barView: ColorOsVolumePillView? = null
    private var volumeReceiverRegistered = false
    private var lastInteractionMs = 0L

    private val autoDismissRunnable: Runnable = Runnable {
        val current = barView ?: return@Runnable
        if (current.isActivelyInteracting()) return@Runnable
        val elapsed = SystemClock.elapsedRealtime() - lastInteractionMs
        val timeout = prefs.volumeBarTimeoutMs
        if (elapsed < timeout - 40L) {
            handler.postDelayed(autoDismissRunnable, timeout - elapsed)
            return@Runnable
        }
        dismiss()
    }

    private val delayedSyncRunnable = Runnable { barView?.syncFromSystem(animated = true) }

    private val volumeReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            if (intent?.action == VOLUME_CHANGED_ACTION) {
                val view = barView ?: return
                view.syncFromSystem(animated = true)
                if (!view.isActivelyInteracting()) {
                    resetDismissTimer()
                }
            }
        }
    }

    fun dismiss() {
        handler.removeCallbacks(autoDismissRunnable)
        handler.removeCallbacks(delayedSyncRunnable)
        unregisterVolumeReceiver()
        val view = barView ?: return
        barView = null
        runCatching { windowManager.removeView(view) }
    }

    fun dismissAll() {
        dismiss()
        systemVolumeOverlay.dismiss(immediate = true)
    }

    fun show(side: EdgeSide, @Suppress("UNUSED_PARAMETER") anchorY: Float) {
        systemVolumeOverlay.dismiss(immediate = true)

        val density = context.resources.displayMetrics.density
        val screenH = context.resources.displayMetrics.heightPixels

        val pillW = (48f * density).toInt()
        val pillH = (158f * density).toInt()
        val gapPx = (8f * density).toInt()
        val moreH = (32f * density).toInt()
        val edgePad = (10f * density).toInt()
        val vPad = (6f * density).toInt()
        val winW = pillW + edgePad * 2
        val winH = pillH + gapPx + moreH + vPad * 2

        val marginY = (32f * density).toInt()
        val targetCenterY = (screenH * prefs.volumeBarYPercent).toInt()
        val topY = (targetCenterY - winH / 2)
            .coerceIn(marginY, (screenH - winH - marginY).coerceAtLeast(marginY))

        val insetX = 0
        val gravity = (if (side == EdgeSide.LEFT) Gravity.START else Gravity.END) or Gravity.TOP

        val existing = barView
        if (existing != null) {
            val lp = existing.layoutParams as? WindowManager.LayoutParams
            if (lp != null) {
                lp.gravity = gravity
                lp.x = insetX
                lp.y = topY
                runCatching { windowManager.updateViewLayout(existing, lp) }
            }
            existing.syncFromSystem(animated = true)
            resetDismissTimer()
            return
        }

        val view = ColorOsVolumePillView(
            context = context,
            isDark = resolveIsDarkTheme(),
            hPadPx = edgePad.toFloat(),
            vPadPx = vPad.toFloat(),
            pillHeightPx = pillH.toFloat(),
            gapPx = gapPx.toFloat(),
            moreHeightPx = moreH.toFloat(),
            onOutsideTouch = { dismiss() },
            onMoreClick = {
                dismiss()
                systemVolumeOverlay.show()
            },
        )

        view.alpha = 0f
        view.scaleX = 0.88f
        view.scaleY = 0.88f
        view.animate()
            .alpha(1f)
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(165L)
            .start()

        val wmParams = WindowManager.LayoutParams(
            winW,
            winH,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            this.gravity = gravity
            this.x = insetX
            this.y = topY
        }

        runCatching {
            windowManager.addView(view, wmParams)
            barView = view
            registerVolumeReceiver()
            view.syncFromSystem(animated = false)
            resetDismissTimer()
        }
    }

    private fun stepSingleCalibrated(
        raising: Boolean,
        maxVol: Int,
        estimatedStepUnits: Float,
        currentAnchorRatio: Float,
    ): Pair<Float, Float> {
        val dir = if (raising) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER
        val before = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
        runCatching { audioManager.adjustStreamVolume(AudioManager.STREAM_MUSIC, dir, 0) }
        val after = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)

        val stepFraction = (estimatedStepUnits / maxVol.toFloat()).coerceIn(1f / maxVol.toFloat(), 0.12f)
        if (after != before) {
            triggerTickHaptic()
            val measuredUnits = abs(after - before).toFloat().coerceAtLeast(1f)
            return Pair((after.toFloat() / maxVol.toFloat()).coerceIn(0f, 1f), measuredUnits)
        }
        if ((raising && before < maxVol) || (!raising && before > 0)) {
            triggerTickHaptic()
        }
        val nextAnchor = (currentAnchorRatio + if (raising) stepFraction else -stepFraction).coerceIn(0f, 1f)
        return Pair(nextAnchor, estimatedStepUnits)
    }

    private fun triggerTickHaptic() {
        if (!prefs.vibrationEnabled) return
        vibrator?.takeIf { it.hasVibrator() }?.let { vib ->
            runCatching { vib.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK)) }
        }
    }

    private fun markInteracted() {
        lastInteractionMs = SystemClock.elapsedRealtime()
        handler.removeCallbacks(autoDismissRunnable)
    }

    private fun resetDismissTimer() {
        lastInteractionMs = SystemClock.elapsedRealtime()
        handler.removeCallbacks(autoDismissRunnable)
        handler.postDelayed(autoDismissRunnable, prefs.volumeBarTimeoutMs)
    }

    private fun registerVolumeReceiver() {
        if (volumeReceiverRegistered) return
        runCatching {
            ContextCompat.registerReceiver(
                context,
                volumeReceiver,
                IntentFilter(VOLUME_CHANGED_ACTION),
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

    @SuppressLint("ViewConstructor")
    private inner class ColorOsVolumePillView(
        context: Context,
        private val isDark: Boolean,
        private val hPadPx: Float,
        private val vPadPx: Float,
        private val pillHeightPx: Float,
        private val gapPx: Float,
        private val moreHeightPx: Float,
        private val onOutsideTouch: () -> Unit,
        private val onMoreClick: () -> Unit,
    ) : View(context) {

        private val density = resources.displayMetrics.density
        private val pillRect = RectF()
        private val moreRect = RectF()
        private val clipPath = Path()
        private val speakerBody = RectF()
        private val speakerCone = Path()

        private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.TRANSPARENT
            setShadowLayer(8f * density, 0f, 2.5f * density, 0x33000000)
        }
        private val glassBasePaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val glassInnerGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val topGlassRimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 0.8f * density
        }
        private val pressHighlightPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val liquidPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val wavePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2.15f * density
            strokeCap = Paint.Cap.ROUND
        }

        private var displayRatio = 0.5f
        private var dragStartY = 0f
        private var dragStartRatio = 0.5f
        private var dragAnchorRatio = 0.5f
        private var estimatedStepUnits = 1f
        private var stepCalibrated = false
        private var isDragging = false
        private var isPressingMore = false
        private var isMoreHitActive = false

        private var pillScaleX = 1f
        private var pillScaleY = 1f
        private var moreScale = 1f
        private var pillScaleAnimator: ValueAnimator? = null
        private var moreScaleAnimator: ValueAnimator? = null
        private var levelAnimator: ValueAnimator? = null
        private val easeOut = PathInterpolator(0.22f, 1f, 0.36f, 1f)

        init {
            setLayerType(LAYER_TYPE_HARDWARE, null)
            val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
            estimatedStepUnits = if (maxVol >= 80) maxVol / 15f else 1f
            syncFromSystem(animated = false)
        }

        override fun onAttachedToWindow() {
            super.onAttachedToWindow()
            post { applyEdgeExclusion() }
        }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            applyEdgeExclusion()
        }

        override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
            super.onLayout(changed, left, top, right, bottom)
            applyEdgeExclusion()
        }

        private fun applyEdgeExclusion() {
            if (width <= 0 || height <= 0) return
            val maxExclusionPx = (198f * density).toInt()
            val exBottom = height.coerceAtMost(maxExclusionPx)
            systemGestureExclusionRects = listOf(Rect(0, 0, width, exBottom))
        }

        fun isActivelyInteracting(): Boolean = isDragging || isPressingMore

        fun syncFromSystem(animated: Boolean) {
            if (isDragging) return
            val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
            val curVol = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC).coerceIn(0, maxVol)
            dragAnchorRatio = curVol.toFloat() / maxVol.toFloat()
            val next = dragAnchorRatio
            levelAnimator?.cancel()
            if (!animated) {
                displayRatio = next
                invalidate()
                return
            }
            val start = displayRatio
            levelAnimator = ValueAnimator.ofFloat(start, next).apply {
                duration = 130L
                interpolator = easeOut
                addUpdateListener {
                    displayRatio = it.animatedValue as Float
                    invalidate()
                }
                start()
            }
        }

        private fun animatePillScale(targetX: Float, targetY: Float, durationMs: Long) {
            pillScaleAnimator?.cancel()
            val startX = pillScaleX
            val startY = pillScaleY
            pillScaleAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = durationMs
                interpolator = easeOut
                addUpdateListener {
                    val t = it.animatedValue as Float
                    pillScaleX = startX + (targetX - startX) * t
                    pillScaleY = startY + (targetY - startY) * t
                    invalidate()
                }
                start()
            }
        }

        private fun animateMoreScale(target: Float, durationMs: Long) {
            moreScaleAnimator?.cancel()
            val start = moreScale
            moreScaleAnimator = ValueAnimator.ofFloat(start, target).apply {
                duration = durationMs
                interpolator = easeOut
                addUpdateListener {
                    moreScale = it.animatedValue as Float
                    invalidate()
                }
                start()
            }
        }

        private fun isInsideMoreHitArea(x: Float, y: Float): Boolean {
            val slop = 10f * density
            val moreTop = vPadPx + pillHeightPx + gapPx
            val moreBottom = moreTop + moreHeightPx
            return x in (hPadPx - slop)..(width - hPadPx + slop) &&
                y in (moreTop - gapPx * 0.55f)..(moreBottom + slop)
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_OUTSIDE -> {
                    if (!isDragging && !isPressingMore) {
                        onOutsideTouch()
                    }
                    return true
                }
                MotionEvent.ACTION_DOWN -> {
                    markInteracted()
                    val splitY = vPadPx + pillHeightPx + gapPx * 0.45f
                    if (event.y >= splitY) {
                        isPressingMore = true
                        isMoreHitActive = true
                        animateMoreScale(0.90f, 80L)
                        invalidate()
                        return true
                    }

                    levelAnimator?.cancel()
                    handler.removeCallbacks(delayedSyncRunnable)
                    isDragging = true
                    dragStartY = event.y
                    val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                    val curVol = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC).coerceIn(0, maxVol)
                    dragStartRatio = curVol.toFloat() / maxVol.toFloat()
                    displayRatio = dragStartRatio
                    dragAnchorRatio = dragStartRatio
                    animatePillScale(1.06f, 1.02f, 95L)
                    invalidate()
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (isPressingMore) {
                        markInteracted()
                        val inside = isInsideMoreHitArea(event.x, event.y)
                        if (inside != isMoreHitActive) {
                            isMoreHitActive = inside
                            animateMoreScale(if (inside) 0.90f else 1f, 85L)
                            invalidate()
                        }
                        return true
                    }
                    if (!isDragging) return false
                    markInteracted()
                    val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                    val usableTrackPx = (pillHeightPx - 14f * density).coerceAtLeast(56f * density)
                    val deltaFraction = (dragStartY - event.y) / usableTrackPx
                    val nextFraction = (dragStartRatio + deltaFraction).coerceIn(0f, 1f)
                    displayRatio = nextFraction
                    applyPendingSteps(nextFraction, maxVol)
                    invalidate()
                    return true
                }
                MotionEvent.ACTION_UP -> {
                    if (isPressingMore) {
                        val trigger = isMoreHitActive && isInsideMoreHitArea(event.x, event.y)
                        isPressingMore = false
                        isMoreHitActive = false
                        animateMoreScale(1f, 110L)
                        invalidate()
                        if (trigger) {
                            triggerTickHaptic()
                            onMoreClick()
                        } else {
                            resetDismissTimer()
                        }
                        return true
                    }
                    if (!isDragging) return false
                    isDragging = false
                    val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                    applyPendingSteps(displayRatio, maxVol)
                    animatePillScale(1f, 1f, 140L)
                    handler.removeCallbacks(delayedSyncRunnable)
                    handler.postDelayed(delayedSyncRunnable, 90L)
                    resetDismissTimer()
                    return true
                }
                MotionEvent.ACTION_CANCEL -> {
                    if (isPressingMore) {
                        isPressingMore = false
                        isMoreHitActive = false
                        animateMoreScale(1f, 110L)
                        invalidate()
                        resetDismissTimer()
                        return true
                    }
                    if (!isDragging) return false
                    isDragging = false
                    animatePillScale(1f, 1f, 140L)
                    handler.removeCallbacks(delayedSyncRunnable)
                    handler.postDelayed(delayedSyncRunnable, 90L)
                    resetDismissTimer()
                    return true
                }
            }
            return super.onTouchEvent(event)
        }

        private fun applyPendingSteps(targetFraction: Float, maxVol: Int) {
            var stepFraction = (estimatedStepUnits / maxVol.toFloat()).coerceIn(1f / maxVol.toFloat(), 0.15f)
            val diff = targetFraction - dragAnchorRatio
            val hitTop = targetFraction >= 0.985f && dragAnchorRatio < 0.985f
            val hitBottom = targetFraction <= 0.015f && dragAnchorRatio > 0.015f
            var count = when {
                hitTop -> ((1f - dragAnchorRatio) / stepFraction).toInt().coerceAtLeast(1)
                hitBottom -> -((dragAnchorRatio) / stepFraction).toInt().coerceAtLeast(1)
                abs(diff) >= stepFraction * 0.75f -> (diff / stepFraction).toInt().let {
                    if (it == 0) (if (diff > 0f) 1 else -1) else it
                }
                else -> 0
            }
            if (!stepCalibrated && count != 0) {
                count = if (count > 0) 1 else -1
            }
            val bounded = count.coerceIn(-8, 8)
            if (bounded == 0) return

            val raising = bounded > 0
            repeat(abs(bounded)) {
                val (newAnchor, measuredUnits) = stepSingleCalibrated(
                    raising = raising,
                    maxVol = maxVol,
                    estimatedStepUnits = estimatedStepUnits,
                    currentAnchorRatio = dragAnchorRatio,
                )
                if (measuredUnits != estimatedStepUnits || newAnchor != dragAnchorRatio) {
                    stepCalibrated = true
                }
                dragAnchorRatio = newAnchor
                estimatedStepUnits = measuredUnits
                stepFraction = (estimatedStepUnits / maxVol.toFloat()).coerceIn(1f / maxVol.toFloat(), 0.15f)
            }
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            if (width <= 0 || height <= 0) return

            pillRect.set(
                hPadPx,
                vPadPx,
                width - hPadPx,
                vPadPx + pillHeightPx,
            )
            moreRect.set(
                hPadPx,
                pillRect.bottom + gapPx,
                width - hPadPx,
                pillRect.bottom + gapPx + moreHeightPx,
            )

            // 1. Volume slider capsule
            canvas.save()
            if (pillScaleX != 1f || pillScaleY != 1f) {
                canvas.scale(pillScaleX, pillScaleY, pillRect.centerX(), pillRect.centerY())
            }
            val pillRadius = pillRect.width() * 0.5f
            drawGlassCapsule(canvas, pillRect, pillRadius, pressedHighlight = false) {
                if (displayRatio > 0.004f) {
                    val fillTop = pillRect.bottom - pillRect.height() * displayRatio.coerceIn(0f, 1f)
                    liquidPaint.color = 0xF2EFEFF1.toInt()
                    canvas.drawRect(pillRect.left, fillTop, pillRect.right, pillRect.bottom, liquidPaint)
                }
            }
            drawColorOsSpeakerIcon(canvas, pillRect.centerX(), pillRect.bottom - 22f * density)
            canvas.restore()

            // 2. ColorOS (...) button below the volume capsule
            canvas.save()
            if (moreScale != 1f) {
                canvas.scale(moreScale, moreScale, moreRect.centerX(), moreRect.centerY())
            }
            val moreRadius = moreRect.height() * 0.5f
            drawGlassCapsule(canvas, moreRect, moreRadius, pressedHighlight = isPressingMore && isMoreHitActive)
            drawThreeDotsIcon(canvas, moreRect.centerX(), moreRect.centerY())
            canvas.restore()
        }

        private inline fun drawGlassCapsule(
            canvas: Canvas,
            targetRect: RectF,
            radius: Float,
            pressedHighlight: Boolean,
            drawClippedContent: () -> Unit = {},
        ) {
            canvas.drawRoundRect(targetRect, radius, radius, shadowPaint)

            // Neutral translucent frosted white-charcoal tint matching ColorOS 16
            glassBasePaint.shader = LinearGradient(
                targetRect.left,
                targetRect.top,
                targetRect.right,
                targetRect.bottom,
                intArrayOf(
                    if (isDark) 0x3EFFFFFF else 0x7CF4F4F6.toInt(),
                    if (isDark) 0x30FFFFFF else 0x68F8F8FA,
                ),
                null,
                Shader.TileMode.CLAMP,
            )
            canvas.drawRoundRect(targetRect, radius, radius, glassBasePaint)

            clipPath.reset()
            clipPath.addRoundRect(targetRect, radius, radius, Path.Direction.CW)
            canvas.save()
            canvas.clipPath(clipPath)

            // Gentle neutral top-to-mid luminosity gradient
            glassInnerGlowPaint.shader = LinearGradient(
                targetRect.left,
                targetRect.top,
                targetRect.left,
                targetRect.top + targetRect.height() * 0.5f,
                0x1FFFFFFF,
                0x00FFFFFF,
                Shader.TileMode.CLAMP,
            )
            canvas.drawRect(targetRect, glassInnerGlowPaint)

            if (pressedHighlight) {
                pressHighlightPaint.color = if (isDark) 0x26FFFFFF else 0x1A000000
                canvas.drawRect(targetRect, pressHighlightPaint)
            }

            // Delicate translucent glass rim without hard wire edges
            topGlassRimPaint.shader = LinearGradient(
                targetRect.left,
                targetRect.top,
                targetRect.right,
                targetRect.bottom,
                intArrayOf(
                    0x3DFFFFFF,
                    0x14FFFFFF,
                    0x00FFFFFF,
                ),
                floatArrayOf(0f, 0.45f, 1f),
                Shader.TileMode.CLAMP,
            )
            canvas.drawRoundRect(
                targetRect.left + 0.4f * density,
                targetRect.top + 0.4f * density,
                targetRect.right - 0.4f * density,
                targetRect.bottom - 0.4f * density,
                radius,
                radius,
                topGlassRimPaint,
            )

            drawClippedContent()
            canvas.restore()
        }

        private fun drawThreeDotsIcon(canvas: Canvas, cx: Float, cy: Float) {
            iconPaint.color = if (isDark) 0xEBFFFFFF.toInt() else 0xCC3C3C40.toInt()
            val dotR = 2.05f * density
            val spacing = 7.2f * density
            canvas.drawCircle(cx - spacing, cy, dotR, iconPaint)
            canvas.drawCircle(cx, cy, dotR, iconPaint)
            canvas.drawCircle(cx + spacing, cy, dotR, iconPaint)
        }

        private fun drawColorOsSpeakerIcon(canvas: Canvas, cx: Float, cy: Float) {
            val overWhite = displayRatio > 0.16f
            val fg = when {
                overWhite -> 0xFF4B4B4F.toInt()
                isDark -> 0xEBFFFFFF.toInt()
                else -> 0xCC3C3C40.toInt()
            }
            iconPaint.color = fg
            wavePaint.color = fg

            val s = 6.8f * density
            // Rounded speaker rear block + smooth flared cone matching ColorOS 16 icon weight
            speakerBody.set(cx - s * 1.18f, cy - s * 0.46f, cx - s * 0.42f, cy + s * 0.46f)
            canvas.drawRoundRect(speakerBody, 1.8f * density, 1.8f * density, iconPaint)

            speakerCone.reset()
            speakerCone.moveTo(cx - s * 0.65f, cy - s * 0.44f)
            speakerCone.lineTo(cx + s * 0.24f, cy - s * 1.04f)
            speakerCone.quadTo(cx + s * 0.36f, cy - s * 1.08f, cx + s * 0.36f, cy - s * 0.90f)
            speakerCone.lineTo(cx + s * 0.36f, cy + s * 0.90f)
            speakerCone.quadTo(cx + s * 0.36f, cy + s * 1.08f, cx + s * 0.24f, cy + s * 1.04f)
            speakerCone.lineTo(cx - s * 0.65f, cy + s * 0.44f)
            speakerCone.close()
            canvas.drawPath(speakerCone, iconPaint)

            if (displayRatio > 0.02f) {
                val innerArc = RectF(cx - s * 0.02f, cy - s * 0.56f, cx + s * 0.88f, cy + s * 0.56f)
                canvas.drawArc(innerArc, -46f, 92f, false, wavePaint)
                if (displayRatio > 0.42f) {
                    val outerArc = RectF(cx + s * 0.08f, cy - s * 0.96f, cx + s * 1.34f, cy + s * 0.96f)
                    canvas.drawArc(outerArc, -48f, 96f, false, wavePaint)
                }
            } else {
                canvas.drawLine(cx + s * 0.62f, cy - s * 0.42f, cx + s * 1.24f, cy + s * 0.42f, wavePaint)
                canvas.drawLine(cx + s * 1.24f, cy - s * 0.42f, cx + s * 0.62f, cy + s * 0.42f, wavePaint)
            }
        }
    }

    companion object {
        private const val VOLUME_CHANGED_ACTION = "android.media.VOLUME_CHANGED_ACTION"
    }
}
