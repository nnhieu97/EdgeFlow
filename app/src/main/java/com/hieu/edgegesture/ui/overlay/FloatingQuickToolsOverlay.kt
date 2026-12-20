package com.hieu.edgegesture.ui.overlay

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.media.AudioManager
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import com.hieu.edgegesture.R
import com.hieu.edgegesture.action.ActionExecutor
import com.hieu.edgegesture.model.EdgeSide

/** Floating Quick Tools glass card anchored near the swiped edge. */
class FloatingQuickToolsOverlay(
    private val context: Context,
    private val windowManager: WindowManager,
    private val actionExecutor: ActionExecutor,
    private val onSnooze: (Long) -> Unit,
) {
    private var rootView: View? = null

    fun isShowing(): Boolean = rootView != null

    fun dismiss() {
        val current = rootView ?: return
        rootView = null
        runCatching { windowManager.removeView(current) }
    }

    fun show(side: EdgeSide, anchorY: Float) {
        dismiss()

        val density = context.resources.displayMetrics.density
        val screenH = context.resources.displayMetrics.heightPixels
        val isDark = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES

        val cardBgColor = if (isDark) 0xF21B1E24.toInt() else 0xF5F6F8FC.toInt()
        val tileBgColor = if (isDark) 0xFF282D36.toInt() else 0xFFE6EAF2.toInt()
        val activeTileBg = 0xFF1A73E8.toInt()
        val textColor = if (isDark) Color.WHITE else 0xFF16191E.toInt()
        val subTextColor = if (isDark) 0xFFB0B7C3.toInt() else 0xFF5A6270.toInt()

        val backdrop = FrameLayout(context).apply {
            setBackgroundColor(0x28000000)
            setOnClickListener { dismiss() }
        }

        val cardW = (276f * density).toInt()
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            val pad = (16f * density).toInt()
            setPadding(pad, pad, pad, pad)
            elevation = 16f * density
            background = GradientDrawable().apply {
                setColor(cardBgColor)
                cornerRadius = 26f * density
                setStroke((1f * density).toInt(), if (isDark) 0x26FFFFFF else 0x1A000000)
            }
            isClickable = true
            isFocusable = true
        }

        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, (12f * density).toInt())
        }
        val title = TextView(context).apply {
            text = "Quick Tools"
            setTextColor(textColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val snoozeBtn = TextView(context).apply {
            text = "Ẩn 15s"
            setTextColor(activeTileBg)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setPadding((10f * density).toInt(), (4f * density).toInt(), (10f * density).toInt(), (4f * density).toInt())
            background = GradientDrawable().apply {
                setColor(if (isDark) 0x291A73E8 else 0x181A73E8)
                cornerRadius = 14f * density
            }
            setOnClickListener {
                dismiss()
                onSnooze(15_000L)
            }
        }
        header.addView(title)
        header.addView(snoozeBtn)
        card.addView(header)

        // Row 1: Action tiles (Torch, Rotate, Home, Notifications)
        val row1 = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                bottomMargin = (10f * density).toInt()
            }
        }

        fun makeActionTile(
            iconRes: Int,
            label: String,
            initiallyActive: Boolean = false,
            onClick: (View) -> Boolean,
        ): LinearLayout {
            val container = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                val vPad = (10f * density).toInt()
                setPadding(4, vPad, 4, vPad)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginStart = (4f * density).toInt()
                    marginEnd = (4f * density).toInt()
                }
            }
            val iconView = ImageView(context).apply {
                setImageResource(iconRes)
                val size = (22f * density).toInt()
                layoutParams = LinearLayout.LayoutParams(size, size)
            }
            val textView = TextView(context).apply {
                text = label
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                maxLines = 1
                gravity = Gravity.CENTER
                setPadding(0, (5f * density).toInt(), 0, 0)
            }

            fun applyTileState(active: Boolean) {
                container.background = GradientDrawable().apply {
                    setColor(if (active) activeTileBg else tileBgColor)
                    cornerRadius = 16f * density
                }
                val fg = if (active) Color.WHITE else textColor
                iconView.setColorFilter(fg)
                textView.setTextColor(if (active) Color.WHITE else subTextColor)
            }

            applyTileState(initiallyActive)
            container.setOnClickListener {
                val nowActive = onClick(it)
                applyTileState(nowActive)
            }
            container.addView(iconView)
            container.addView(textView)
            return container
        }

        row1.addView(
            makeActionTile(R.drawable.ic_torch, "Đèn pin", actionExecutor.isTorchOn()) {
                actionExecutor.toggleFlashlight()
                actionExecutor.isTorchOn()
            },
        )
        val initialRotate = Settings.System.getInt(
            context.contentResolver,
            Settings.System.ACCELEROMETER_ROTATION,
            0,
        ) == 1
        row1.addView(
            makeActionTile(R.drawable.ic_rotate, "Xoay", initialRotate) {
                actionExecutor.toggleAutoRotate()
            },
        )
        row1.addView(
            makeActionTile(R.drawable.ic_notifications, "Thông báo") {
                dismiss()
                actionExecutor.expandStatusBar(quickSettings = false)
                false
            },
        )
        row1.addView(
            makeActionTile(R.drawable.ic_wifi, "Mạng") {
                dismiss()
                runCatching {
                    val panelIntent = Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    context.startActivity(panelIntent)
                }
                false
            },
        )
        card.addView(row1)

        // Row 2: Media Controls
        val mediaBar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding((12f * density).toInt(), (6f * density).toInt(), (12f * density).toInt(), (6f * density).toInt())
            background = GradientDrawable().apply {
                setColor(tileBgColor)
                cornerRadius = 16f * density
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                bottomMargin = (12f * density).toInt()
            }
        }
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        fun sendMedia(code: Int) {
            val now = android.os.SystemClock.uptimeMillis()
            audioManager.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, code, 0))
            audioManager.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, code, 0))
        }
        val mediaLabel = TextView(context).apply {
            text = "Điều khiển nhạc"
            setTextColor(subTextColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        fun mediaBtn(iconRes: Int, keyCode: Int): ImageButton = ImageButton(context).apply {
            setImageResource(iconRes)
            setColorFilter(textColor)
            background = null
            val s = (34f * density).toInt()
            layoutParams = LinearLayout.LayoutParams(s, s)
            setOnClickListener { sendMedia(keyCode) }
        }
        mediaBar.addView(mediaLabel)
        mediaBar.addView(mediaBtn(R.drawable.ic_media_prev, KeyEvent.KEYCODE_MEDIA_PREVIOUS))
        mediaBar.addView(mediaBtn(R.drawable.ic_media_play_pause, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE))
        mediaBar.addView(mediaBtn(R.drawable.ic_media_next, KeyEvent.KEYCODE_MEDIA_NEXT))
        card.addView(mediaBar)

        // Volume Slider
        val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val curVol = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
        card.addView(buildSliderRow(R.drawable.ic_volume, textColor, maxVol, curVol) { progress, fromUser ->
            if (fromUser) {
                audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, progress, 0)
            }
        })

        // Brightness Slider
        val curBrightness = Settings.System.getInt(
            context.contentResolver,
            Settings.System.SCREEN_BRIGHTNESS,
            128,
        ).coerceIn(10, 255)
        card.addView(buildSliderRow(R.drawable.ic_brightness, textColor, 255, curBrightness) { progress, fromUser ->
            if (!fromUser) return@buildSliderRow
            if (!Settings.System.canWrite(context)) {
                dismiss()
                runCatching {
                    context.startActivity(
                        Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                }
                Toast.makeText(context, "Cấp quyền Sửa cài đặt để chỉnh độ sáng", Toast.LENGTH_SHORT).show()
            } else {
                Settings.System.putInt(
                    context.contentResolver,
                    Settings.System.SCREEN_BRIGHTNESS,
                    progress.coerceIn(5, 255),
                )
            }
        })

        val estimatedCardH = (260f * density).toInt()
        val topOffset = (anchorY - estimatedCardH * 0.5f)
            .toInt()
            .coerceIn((48f * density).toInt(), (screenH - estimatedCardH - 48f * density).toInt())

        val cardParams = FrameLayout.LayoutParams(cardW, FrameLayout.LayoutParams.WRAP_CONTENT).apply {
            gravity = (if (side == EdgeSide.LEFT) Gravity.START else Gravity.END) or Gravity.TOP
            topMargin = topOffset
            marginStart = (14f * density).toInt()
            marginEnd = (14f * density).toInt()
        }
        backdrop.addView(card, cardParams)

        card.alpha = 0f
        card.scaleX = 0.88f
        card.scaleY = 0.88f
        card.pivotX = if (side == EdgeSide.LEFT) 0f else cardW.toFloat()
        card.animate()
            .alpha(1f)
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(170L)
            .start()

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

    private fun buildSliderRow(
        iconRes: Int,
        tint: Int,
        max: Int,
        initial: Int,
        onChange: (Int, Boolean) -> Unit,
    ): LinearLayout {
        val density = context.resources.displayMetrics.density
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, (4f * density).toInt(), 0, (4f * density).toInt())

            val icon = ImageView(context).apply {
                setImageResource(iconRes)
                setColorFilter(tint)
                val s = (20f * density).toInt()
                layoutParams = LinearLayout.LayoutParams(s, s).apply {
                    marginEnd = (8f * density).toInt()
                }
            }
            val seekBar = SeekBar(context).apply {
                this.max = max
                this.progress = initial
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                        onChange(p, fromUser)
                    }

                    override fun onStartTrackingTouch(sb: SeekBar?) = Unit
                    override fun onStopTrackingTouch(sb: SeekBar?) = Unit
                })
            }
            addView(icon)
            addView(seekBar)
        }
    }
}
