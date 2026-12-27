package com.hieu.edgegesture.ui.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.MotionEvent
import android.view.View
import com.hieu.edgegesture.data.GesturePrefs
import com.hieu.edgegesture.model.EdgeSide
import com.hieu.edgegesture.model.GestureAction
import com.hieu.edgegesture.model.GestureDirection
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot

/**
 * Slim edge handle window that excludes system edge-back inside its dedicated zone
 * so diagonal and straight gestures never fight ColorOS navigation, while leaving the
 * rest of the screen edge untouched for native ColorOS Back.
 */
@SuppressLint("ViewConstructor")
class EdgeHandleTouchView(
    context: Context,
    private val side: EdgeSide,
    private val prefs: GesturePrefs,
    private val fluidView: EdgeFluidGestureView,
    private val onCommit: (EdgeSide, GestureDirection, Float) -> Unit,
) : View(context) {

    private val density = resources.displayMetrics.density
    private val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    }

    private var downRawX = 0f
    private var downRawY = 0f
    private var tracking = false
    private var didCrossShort = false
    private var didCrossLong = false
    private var activeDirection: GestureDirection? = null

    private var handleColor = 0xFF9AA3B2.toInt()
    private var handleAlpha = 0.28f
    private var previewVisible = false

    fun updateVisualStyle(color: Int, alpha: Float, showPreview: Boolean) {
        handleColor = color
        handleAlpha = alpha.coerceIn(0f, 0.75f)
        previewVisible = showPreview
        invalidate()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        post { applySystemGestureExclusion() }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        applySystemGestureExclusion()
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        applySystemGestureExclusion()
    }

    private fun applySystemGestureExclusion() {
        if (width <= 0 || height <= 0) return
        // Keep exclusion <= 195dp so Android's 200dp per-edge limit never clips the lower half.
        val maxExclusionPx = (195f * density).toInt()
        val rect = if (height <= maxExclusionPx) {
            Rect(0, 0, width, height)
        } else {
            val top = (height - maxExclusionPx) / 2
            Rect(0, top, width, top + maxExclusionPx)
        }
        systemGestureExclusionRects = listOf(rect)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (!previewVisible || handleAlpha <= 0.01f || width <= 0 || height <= 0) return

        // Soft touch-zone guide during in-app alignment
        val zoneAlpha = (handleAlpha * 95f).toInt().coerceIn(12, 70)
        pillPaint.color = (handleColor and 0x00FFFFFF) or (zoneAlpha shl 24)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), pillPaint)

        // Crisp inner handle bar aligned to the bezel
        val stripW = 4f * density
        val verticalMargin = 8f * density
        val top = verticalMargin
        val bottom = (height - verticalMargin).coerceAtLeast(top + 8f * density)
        val leftX = if (side == EdgeSide.LEFT) 2f * density else width - stripW - 2f * density
        val rightX = leftX + stripW

        val alphaByte = (handleAlpha * 255f).toInt().coerceIn(0, 255)
        pillPaint.color = (handleColor and 0x00FFFFFF) or (alphaByte shl 24)
        canvas.drawRoundRect(leftX, top, rightX, bottom, stripW * 0.5f, stripW * 0.5f, pillPaint)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downRawX = event.rawX
                downRawY = event.rawY
                tracking = true
                didCrossShort = false
                didCrossLong = false
                activeDirection = null
                fluidView.startGesture(side, downRawY)
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                if (!tracking) return false
                val inwardDx = if (side == EdgeSide.LEFT) {
                    event.rawX - downRawX
                } else {
                    downRawX - event.rawX
                }
                val dy = event.rawY - downRawY
                val pull = inwardDx.coerceAtLeast(0f)
                val totalDistance = hypot(pull.toDouble(), dy.toDouble()).toFloat()

                val shortThresholdPx = prefs.shortSwipeDistanceDp * density
                val longThresholdPx = prefs.longSwipeDistanceDp * density
                val diagBoundaryDeg = prefs.diagonalAngleDeg

                val angleDeg = if (totalDistance > 4f * density) {
                    Math.toDegrees(atan2(dy.toDouble(), maxOf(pull, 1f).toDouble())).toFloat()
                } else {
                    0f
                }

                val isLong = totalDistance >= longThresholdPx && pull >= shortThresholdPx * 0.48f
                val activated = totalDistance >= shortThresholdPx && pull >= shortThresholdPx * 0.42f

                val dir = resolveDirection(angleDeg, diagBoundaryDeg, isLong)
                val slotAction = prefs.getGestureSlot(side, dir).action
                activeDirection = if (activated) dir else null

                if (activated && !didCrossShort) {
                    didCrossShort = true
                    if (slotAction != GestureAction.NONE) {
                        vibrateHaptic(strong = false)
                    }
                }
                if (isLong && !didCrossLong) {
                    didCrossLong = true
                    if (activated && slotAction != GestureAction.NONE) {
                        vibrateHaptic(strong = true)
                    }
                } else if (!isLong && didCrossLong) {
                    didCrossLong = false
                }

                fluidView.updateGesture(
                    pullPx = totalDistance,
                    deltaY = dy,
                    angleDeg = angleDeg,
                    activated = activated,
                    isLong = isLong,
                    direction = dir,
                    action = slotAction,
                )
                return true
            }

            MotionEvent.ACTION_UP -> {
                if (!tracking) return false
                tracking = false
                val committed = activeDirection
                activeDirection = null
                fluidView.finishGesture()
                if (committed != null) {
                    onCommit(side, committed, downRawY)
                }
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                tracking = false
                activeDirection = null
                fluidView.finishGesture()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun resolveDirection(
        angleDeg: Float,
        diagBoundaryDeg: Float,
        isLong: Boolean,
    ): GestureDirection {
        val isUp = angleDeg <= -diagBoundaryDeg && abs(angleDeg) < 82f
        val isDown = angleDeg >= diagBoundaryDeg && abs(angleDeg) < 82f
        return when {
            isUp && isLong -> GestureDirection.LONG_UP
            isUp -> GestureDirection.SHORT_UP
            isDown && isLong -> GestureDirection.LONG_DOWN
            isDown -> GestureDirection.SHORT_DOWN
            isLong -> GestureDirection.LONG_STRAIGHT
            else -> GestureDirection.SHORT_STRAIGHT
        }
    }

    private fun vibrateHaptic(strong: Boolean) {
        if (!prefs.vibrationEnabled) return
        val vib = vibrator ?: return
        if (!vib.hasVibrator()) return
        val effect = if (strong) {
            VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK)
        } else {
            VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK)
        }
        runCatching { vib.vibrate(effect) }
    }
}
