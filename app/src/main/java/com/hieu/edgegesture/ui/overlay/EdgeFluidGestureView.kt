package com.hieu.edgegesture.ui.overlay

import android.animation.ValueAnimator
import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.view.View
import android.view.animation.PathInterpolator
import com.hieu.edgegesture.model.EdgeSide
import com.hieu.edgegesture.model.GestureAction
import com.hieu.edgegesture.model.GestureDirection
import com.hieu.edgegesture.model.IndicatorTheme
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min

/**
 * Draws a One Hand Operation+ fluid Bezier edge droplet paired with a ColorOS-style
 * rounded directional chevron and subtle action capsule feedback.
 */
class EdgeFluidGestureView(context: Context) : View(context) {

    private val density = resources.displayMetrics.density
    private val fluidPath = Path()
    private val chevronPath = Path()

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.0f * density
    }
    private val chevronPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val badgeBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val badgeTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 11.5f * density
        isFakeBoldText = true
    }

    private var activeSide = EdgeSide.RIGHT
    private var anchorCenterY = 0f
    private var currentPullPx = 0f
    private var currentDeltaY = 0f
    private var currentAngleDeg = 0f
    private var isActivated = false
    private var isLongActive = false
    private var activeAction: GestureAction = GestureAction.NONE
    private var activeLabel: String = ""

    private var themeMode: IndicatorTheme = IndicatorTheme.COLOROS_SYNC
    private var customAccentColor: Int = 0xFF1A73E8.toInt()
    private var scaleFactor: Float = 1.0f
    private var showActionLabel: Boolean = true

    private var longPopScale = 1.0f
    private var collapseAnimator: ValueAnimator? = null
    private var popAnimator: ValueAnimator? = null

    private val releaseInterpolator = PathInterpolator(0.22f, 1.0f, 0.36f, 1.0f)

    init {
        setLayerType(LAYER_TYPE_HARDWARE, null)
        visibility = GONE
    }

    fun applyAppearance(
        theme: IndicatorTheme,
        accentColor: Int,
        scale: Float,
        showLabel: Boolean,
    ) {
        themeMode = theme
        customAccentColor = accentColor
        scaleFactor = scale.coerceIn(0.7f, 1.4f)
        showActionLabel = showLabel
        invalidate()
    }

    fun startGesture(side: EdgeSide, screenAnchorY: Float) {
        collapseAnimator?.cancel()
        popAnimator?.cancel()
        activeSide = side
        anchorCenterY = screenAnchorY
        currentPullPx = 0f
        currentDeltaY = 0f
        currentAngleDeg = 0f
        isActivated = false
        isLongActive = false
        longPopScale = 1.0f
        activeAction = GestureAction.NONE
        activeLabel = ""
        visibility = VISIBLE
        invalidate()
    }

    fun updateGesture(
        pullPx: Float,
        deltaY: Float,
        angleDeg: Float,
        activated: Boolean,
        isLong: Boolean,
        direction: GestureDirection,
        action: GestureAction,
    ) {
        if (isLong != isLongActive && activated) {
            triggerLongPop(isLong)
        }
        currentPullPx = max(0f, pullPx)
        currentDeltaY = deltaY
        currentAngleDeg = angleDeg
        isActivated = activated
        isLongActive = isLong
        activeAction = action
        activeLabel = if (activated && action != GestureAction.NONE) action.shortLabel else ""
        if (visibility != VISIBLE) visibility = VISIBLE
        invalidate()
    }

    fun finishGesture() {
        collapseAnimator?.cancel()
        val startPull = currentPullPx
        val startDy = currentDeltaY
        if (startPull <= 1f) {
            visibility = GONE
            return
        }
        collapseAnimator = ValueAnimator.ofFloat(1f, 0f).apply {
            duration = 190L
            interpolator = releaseInterpolator
            addUpdateListener { anim ->
                val f = anim.animatedValue as Float
                currentPullPx = startPull * f
                currentDeltaY = startDy * f
                longPopScale = 1f + (longPopScale - 1f) * f
                if (f <= 0.01f) {
                    visibility = GONE
                }
                invalidate()
            }
            start()
        }
    }

    private fun triggerLongPop(expanding: Boolean) {
        popAnimator?.cancel()
        val from = longPopScale
        val to = if (expanding) 1.12f else 1.0f
        popAnimator = ValueAnimator.ofFloat(from, to).apply {
            duration = 140L
            interpolator = releaseInterpolator
            addUpdateListener {
                longPopScale = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (currentPullPx <= 0.5f || width <= 0 || height <= 0) return

        val isDark = resolveIsDarkTheme()
        val maxBulgePx = 46f * density * scaleFactor * longPopScale
        val bulgeWidth = maxBulgePx * (1f - exp(-currentPullPx / (64f * density)))
        val progress = (currentPullPx / (32f * density)).coerceIn(0f, 1f)

        val baseHalfHeight = (62f * density * scaleFactor) + bulgeWidth * 0.48f
        val dampedOffsetY = (currentDeltaY * 0.30f).coerceIn(-68f * density, 68f * density)
        val centerY = (anchorCenterY + dampedOffsetY)
            .coerceIn(baseHalfHeight + 16f * density, height - baseHalfHeight - 16f * density)

        val topY = centerY - baseHalfHeight
        val bottomY = centerY + baseHalfHeight
        val sign = if (activeSide == EdgeSide.LEFT) 1f else -1f
        val edgeX = if (activeSide == EdgeSide.LEFT) 0f else width.toFloat()
        val apexX = edgeX + sign * bulgeWidth

        buildFluidPath(edgeX, apexX, topY, centerY, bottomY)
        applyColors(isDark, progress, edgeX, apexX, topY, bottomY)

        canvas.drawPath(fluidPath, fillPaint)
        canvas.drawPath(fluidPath, borderPaint)

        // Draw ColorOS-synced rounded chevron inside the fluid droplet
        if (progress > 0.14f) {
            val chevronCenterX = edgeX + sign * (bulgeWidth * 0.50f)
            drawColorOsChevron(canvas, chevronCenterX, centerY, bulgeWidth, progress, isDark)
        }

        // Draw sleek action capsule near peak when enabled and gesture crosses threshold
        if (showActionLabel && isActivated && activeLabel.isNotEmpty() && currentPullPx > 22f * density) {
            drawActionPill(canvas, edgeX, apexX, centerY, isDark)
        }
    }

    private fun buildFluidPath(
        edgeX: Float,
        apexX: Float,
        topY: Float,
        centerY: Float,
        bottomY: Float,
    ) {
        val halfH = (bottomY - topY) * 0.5f
        val edgeCpOffset = halfH * 0.55f
        val apexCpOffset = halfH * 0.42f

        fluidPath.reset()
        fluidPath.moveTo(edgeX, topY)
        fluidPath.cubicTo(
            edgeX,
            topY + edgeCpOffset,
            apexX,
            centerY - apexCpOffset,
            apexX,
            centerY,
        )
        fluidPath.cubicTo(
            apexX,
            centerY + apexCpOffset,
            edgeX,
            bottomY - edgeCpOffset,
            edgeX,
            bottomY,
        )
        fluidPath.close()
    }

    private fun drawColorOsChevron(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        bulgeWidth: Float,
        progress: Float,
        isDark: Boolean,
    ) {
        val chevronRadius = min(8.5f * density * scaleFactor, bulgeWidth * 0.24f) * (0.72f + 0.28f * progress)
        val strokeW = 2.35f * density * scaleFactor
        chevronPaint.strokeWidth = strokeW

        val baseColor = when {
            activeAction == GestureAction.NONE -> if (isDark) Color.WHITE else 0xFF1F2329.toInt()
            themeMode == IndicatorTheme.ACCENT_PILL || isLongActive -> Color.WHITE
            isDark -> Color.WHITE
            else -> 0xFF16181D.toInt()
        }
        val alphaMultiplier = if (activeAction == GestureAction.NONE) 0.45f else 1.0f
        val chevronAlpha = (255f * progress * alphaMultiplier).toInt().coerceIn(0, 255)
        chevronPaint.color = (baseColor and 0x00FFFFFF) or (chevronAlpha shl 24)

        // Point inward away from the screen edge, aligned with current swipe angle
        val baseFacingDeg = if (activeSide == EdgeSide.LEFT) 0f else 180f
        val rotationDeg = if (activeSide == EdgeSide.LEFT) {
            baseFacingDeg + currentAngleDeg.coerceIn(-48f, 48f)
        } else {
            baseFacingDeg - currentAngleDeg.coerceIn(-48f, 48f)
        }

        canvas.save()
        canvas.translate(cx, cy)
        canvas.rotate(rotationDeg)

        chevronPath.reset()
        chevronPath.moveTo(-chevronRadius * 0.36f, -chevronRadius * 0.78f)
        chevronPath.lineTo(chevronRadius * 0.46f, 0f)
        chevronPath.lineTo(-chevronRadius * 0.36f, chevronRadius * 0.78f)
        canvas.drawPath(chevronPath, chevronPaint)

        canvas.restore()
    }

    private fun drawActionPill(
        canvas: Canvas,
        edgeX: Float,
        apexX: Float,
        centerY: Float,
        isDark: Boolean,
    ) {
        val textW = badgeTextPaint.measureText(activeLabel)
        val padH = 12f * density
        val pillH = 26f * density
        val pillW = textW + padH * 2f
        val gap = 14f * density

        val pillLeft = if (activeSide == EdgeSide.LEFT) {
            (apexX + gap).coerceAtMost(width - pillW - 16f * density)
        } else {
            (apexX - gap - pillW).coerceAtLeast(16f * density)
        }
        val pillTop = (centerY - pillH * 0.5f).coerceIn(16f * density, height - pillH - 16f * density)

        badgeBgPaint.color = when {
            isLongActive -> customAccentColor
            isDark -> 0xE622262E.toInt()
            else -> 0xF2FFFFFF.toInt()
        }
        badgeTextPaint.color = when {
            isLongActive || isDark -> Color.WHITE
            else -> 0xFF171A1F.toInt()
        }

        val radius = pillH * 0.5f
        canvas.drawRoundRect(pillLeft, pillTop, pillLeft + pillW, pillTop + pillH, radius, radius, badgeBgPaint)

        val fm = badgeTextPaint.fontMetrics
        val textY = pillTop + pillH * 0.5f - (fm.ascent + fm.descent) * 0.5f
        canvas.drawText(activeLabel, pillLeft + padH, textY, badgeTextPaint)
    }

    private fun applyColors(
        isDark: Boolean,
        progress: Float,
        edgeX: Float,
        apexX: Float,
        topY: Float,
        bottomY: Float,
    ) {
        val pillAlpha = (145 + (55 * progress)).toInt().coerceIn(0, 220)
        val bgRgb = when {
            activeAction == GestureAction.NONE -> if (isDark) 0x001A2233 else 0x00E4E7ED
            themeMode == IndicatorTheme.ACCENT_PILL -> customAccentColor and 0x00FFFFFF
            isLongActive -> blendRgb(
                if (isDark) 0x001E2434 else 0x00F3F5F9,
                customAccentColor and 0x00FFFFFF,
                0.86f,
            )
            isDark -> 0x00192233
            else -> 0x00EEF2F8
        }
        fillPaint.color = bgRgb or (pillAlpha shl 24)

        val x0 = min(edgeX, apexX)
        val x1 = max(edgeX, apexX)
        borderPaint.strokeWidth = 1.25f * density
        borderPaint.shader = LinearGradient(
            x0,
            topY,
            x1,
            bottomY,
            intArrayOf(
                if (isDark || isLongActive) 0x99FFFFFF.toInt() else 0xE6FFFFFF.toInt(),
                if (isDark || isLongActive) 0x22FFFFFF else 0x55FFFFFF,
                if (isDark || isLongActive) 0x66FFFFFF else 0xA8FFFFFF.toInt(),
            ),
            floatArrayOf(0f, 0.5f, 1f),
            Shader.TileMode.CLAMP,
        )
    }

    private fun resolveIsDarkTheme(): Boolean = when (themeMode) {
        IndicatorTheme.COLOROS_DARK -> true
        IndicatorTheme.COLOROS_LIGHT -> false
        IndicatorTheme.ACCENT_PILL -> true
        IndicatorTheme.COLOROS_SYNC -> {
            val nightMask = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
            nightMask == Configuration.UI_MODE_NIGHT_YES
        }
    }

    private fun blendRgb(c1: Int, c2: Int, ratio: Float): Int {
        val inv = 1f - ratio
        val r = (((c1 shr 16) and 0xFF) * inv + ((c2 shr 16) and 0xFF) * ratio).toInt()
        val g = (((c1 shr 8) and 0xFF) * inv + ((c2 shr 8) and 0xFF) * ratio).toInt()
        val b = ((c1 and 0xFF) * inv + (c2 and 0xFF) * ratio).toInt()
        return (r shl 16) or (g shl 8) or b
    }
}
