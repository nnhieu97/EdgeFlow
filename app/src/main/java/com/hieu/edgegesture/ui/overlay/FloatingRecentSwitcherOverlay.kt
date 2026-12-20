package com.hieu.edgegesture.ui.overlay

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.provider.Settings
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.hieu.edgegesture.action.ActionExecutor
import com.hieu.edgegesture.action.UsageStatsHelper

/** Floating recent-apps dock powered by UsageStatsManager (without AccessibilityService). */
class FloatingRecentSwitcherOverlay(
    private val context: Context,
    private val windowManager: WindowManager,
    private val actionExecutor: ActionExecutor,
) {
    private var rootView: View? = null

    fun dismiss() {
        val current = rootView ?: return
        rootView = null
        runCatching { windowManager.removeView(current) }
    }

    fun show(side: com.hieu.edgegesture.model.EdgeSide, anchorY: Float) {
        dismiss()

        val density = context.resources.displayMetrics.density
        val screenH = context.resources.displayMetrics.heightPixels
        val isDark = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES

        val cardBg = if (isDark) 0xF21B1E24.toInt() else 0xF5F6F8FC.toInt()
        val itemBg = if (isDark) 0xFF282D36.toInt() else 0xFFE9EDF4.toInt()
        val textColor = if (isDark) Color.WHITE else 0xFF15181E.toInt()
        val subColor = if (isDark) 0xFFAAB2BF.toInt() else 0xFF5D6573.toInt()

        val backdrop = FrameLayout(context).apply {
            setBackgroundColor(0x28000000)
            setOnClickListener { dismiss() }
        }

        val cardW = (240f * density).toInt()
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            val p = (14f * density).toInt()
            setPadding(p, p, p, p)
            elevation = 16f * density
            background = GradientDrawable().apply {
                setColor(cardBg)
                cornerRadius = 24f * density
                setStroke((1f * density).toInt(), if (isDark) 0x26FFFFFF else 0x1A000000)
            }
            isClickable = true
        }

        val title = TextView(context).apply {
            text = "Ứng dụng gần đây"
            setTextColor(textColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f)
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setPadding((4f * density).toInt(), 0, 0, (10f * density).toInt())
        }
        card.addView(title)

        if (!UsageStatsHelper.hasUsageAccess(context)) {
            val hint = TextView(context).apply {
                text = "Cấp quyền Truy cập dữ liệu sử dụng để đọc chính xác thứ tự ứng dụng vừa dùng (không dùng Trợ năng)."
                setTextColor(subColor)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                setPadding((4f * density).toInt(), 0, (4f * density).toInt(), (10f * density).toInt())
            }
            val btn = TextView(context).apply {
                text = "Mở cài đặt quyền"
                gravity = Gravity.CENTER
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                typeface = android.graphics.Typeface.DEFAULT_BOLD
                val v = (10f * density).toInt()
                setPadding(v, v, v, v)
                background = GradientDrawable().apply {
                    setColor(0xFF1A73E8.toInt())
                    cornerRadius = 14f * density
                }
                setOnClickListener {
                    dismiss()
                    runCatching {
                        context.startActivity(
                            Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                        )
                    }
                }
            }
            card.addView(hint)
            card.addView(btn)
        } else {
            val apps = UsageStatsHelper.getRecentLaunchableApps(context, limit = 7)
            val listContainer = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
            apps.forEach { entry ->
                val row = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    val padH = (10f * density).toInt()
                    val padV = (8f * density).toInt()
                    setPadding(padH, padV, padH, padV)
                    background = GradientDrawable().apply {
                        setColor(itemBg)
                        cornerRadius = 14f * density
                    }
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                    ).apply {
                        bottomMargin = (6f * density).toInt()
                    }
                    setOnClickListener {
                        dismiss()
                        actionExecutor.launchPackage(entry.packageName)
                    }
                }
                val icon = ImageView(context).apply {
                    setImageDrawable(entry.icon)
                    val s = (28f * density).toInt()
                    layoutParams = LinearLayout.LayoutParams(s, s).apply {
                        marginEnd = (10f * density).toInt()
                    }
                }
                val label = TextView(context).apply {
                    text = entry.label
                    setTextColor(textColor)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                }
                row.addView(icon)
                row.addView(label)
                listContainer.addView(row)
            }
            val scroll = ScrollView(context).apply {
                isVerticalScrollBarEnabled = false
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    (280f * density).toInt(),
                )
                addView(listContainer)
            }
            card.addView(scroll)
        }

        val estimatedH = (320f * density).toInt()
        val topOffset = (anchorY - estimatedH * 0.5f)
            .toInt()
            .coerceIn((48f * density).toInt(), (screenH - estimatedH - 48f * density).toInt())

        val cardParams = FrameLayout.LayoutParams(cardW, FrameLayout.LayoutParams.WRAP_CONTENT).apply {
            gravity = (if (side == com.hieu.edgegesture.model.EdgeSide.LEFT) Gravity.START else Gravity.END) or Gravity.TOP
            topMargin = topOffset
            marginStart = (14f * density).toInt()
            marginEnd = (14f * density).toInt()
        }
        backdrop.addView(card, cardParams)

        card.alpha = 0f
        card.scaleX = 0.9f
        card.scaleY = 0.9f
        card.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(160L).start()

        val wmParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        )
        runCatching {
            windowManager.addView(backdrop, wmParams)
            rootView = backdrop
        }
    }
}
