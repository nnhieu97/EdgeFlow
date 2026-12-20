package com.hieu.edgegesture.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.tabs.TabLayout
import com.hieu.edgegesture.R
import com.hieu.edgegesture.action.ShizukuHelper
import com.hieu.edgegesture.action.UsageStatsHelper
import com.hieu.edgegesture.data.GesturePrefs
import com.hieu.edgegesture.model.EdgeConfig
import com.hieu.edgegesture.model.EdgeSide
import com.hieu.edgegesture.model.GestureAction
import com.hieu.edgegesture.model.GestureDirection
import com.hieu.edgegesture.model.GestureSlotConfig
import com.hieu.edgegesture.model.IndicatorTheme
import com.hieu.edgegesture.service.EdgeGestureService
import kotlin.math.roundToInt

/**
 * Main configuration screen for EdgeFlow: configure edge handle position, 6-direction mappings,
 * ColorOS-synced fluid animation style, and zero-Accessibility banking-safe protections.
 */
class MainActivity : AppCompatActivity() {

    private lateinit var prefs: GesturePrefs
    private var selectedSide = EdgeSide.RIGHT

    private lateinit var masterSwitch: MaterialSwitch
    private lateinit var statusSubtitle: TextView
    private lateinit var overlayBadgeBtn: MaterialButton
    private lateinit var batteryBadgeBtn: MaterialButton
    private lateinit var usageBadgeBtn: MaterialButton

    private lateinit var edgeEnableSwitch: MaterialSwitch
    private lateinit var yPosSliderRow: SliderHolder
    private lateinit var heightSliderRow: SliderHolder
    private lateinit var widthSliderRow: SliderHolder
    private lateinit var directionsContainer: LinearLayout

    private lateinit var themeValueText: TextView
    private lateinit var shizukuSwitch: MaterialSwitch
    private lateinit var shizukuStatusText: TextView
    private lateinit var shizukuActionBtn: MaterialButton
    private lateinit var autoHideSwitch: MaterialSwitch
    private lateinit var excludedCountText: TextView

    private val notifPermLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) {
        EdgeGestureService.syncRunningState(this)
        refreshUiState()
    }

    private data class SliderHolder(
        val valueView: TextView,
        val seekBar: SeekBar,
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = GesturePrefs(this)
        setContentView(buildContentView())
        maybeRequestNotificationPermission()
    }

    override fun onResume() {
        super.onResume()
        refreshUiState()
        EdgeGestureService.syncRunningState(this, inAppPreview = true)
    }

    override fun onPause() {
        super.onPause()
        EdgeGestureService.setPreviewVisible(this, false)
    }

    private fun maybeRequestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    private fun dp(value: Float): Int = (value * resources.displayMetrics.density).roundToInt()

    private fun buildContentView(): View {
        val scroll = ScrollView(this).apply {
            setBackgroundColor(getColor(R.color.surface_bg))
            isVerticalScrollBarEnabled = false
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val h = dp(16f)
            val v = dp(20f)
            setPadding(h, v, h, dp(36f))
        }

        root.addView(buildHeaderCard())
        root.addView(buildParallelTipCard())
        root.addView(buildEdgeConfigCard())
        root.addView(buildAnimationCard())
        root.addView(buildPrivacyAndShizukuCard())

        scroll.addView(root)
        return scroll
    }

    private fun makeCard(): MaterialCardView = MaterialCardView(this).apply {
        radius = dp(22f).toFloat()
        cardElevation = 0f
        strokeWidth = dp(1f)
        strokeColor = 0x1A808999
        setCardBackgroundColor(getColor(R.color.card_bg))
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
        ).apply {
            bottomMargin = dp(14f)
        }
    }

    private fun makeCardContent(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        val p = dp(16f)
        setPadding(p, p, p, p)
    }

    private fun makeSectionTitle(text: String): TextView = TextView(this).apply {
        this.text = text
        setTextColor(getColor(R.color.text_primary))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        typeface = Typeface.DEFAULT_BOLD
        setPadding(0, 0, 0, dp(8f))
    }

    private fun buildHeaderCard(): View {
        val card = makeCard()
        val col = makeCardContent()

        val topRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val titleCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val appTitle = TextView(this).apply {
            text = "EdgeFlow"
            setTextColor(getColor(R.color.text_primary))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
            typeface = Typeface.DEFAULT_BOLD
        }
        val safePill = TextView(this).apply {
            text = "Không Trợ năng • An toàn App Ngân hàng"
            setTextColor(0xFF137333.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(8f), dp(3f), dp(8f), dp(3f))
            background = GradientDrawable().apply {
                setColor(0x1F1E8E3E)
                cornerRadius = dp(10f).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = dp(4f)
            }
        }
        statusSubtitle = TextView(this).apply {
            setTextColor(getColor(R.color.text_secondary))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setPadding(0, dp(6f), 0, 0)
        }

        titleCol.addView(appTitle)
        titleCol.addView(safePill)
        titleCol.addView(statusSubtitle)

        masterSwitch = MaterialSwitch(this).apply {
            setOnCheckedChangeListener { _, isChecked ->
                if (isChecked && !Settings.canDrawOverlays(this@MainActivity)) {
                    this.isChecked = false
                    requestOverlayPermission()
                    return@setOnCheckedChangeListener
                }
                prefs.serviceEnabled = isChecked
                EdgeGestureService.syncRunningState(this@MainActivity, inAppPreview = true)
                refreshStatusSummary()
            }
        }

        topRow.addView(titleCol)
        topRow.addView(masterSwitch)
        col.addView(topRow)

        val permRow = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(12f), 0, 0)
        }
        overlayBadgeBtn = MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            setOnClickListener { requestOverlayPermission() }
        }
        batteryBadgeBtn = MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            setOnClickListener { requestIgnoreBatteryOptimizations() }
        }
        usageBadgeBtn = MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            setOnClickListener {
                runCatching { startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }
            }
        }
        permRow.addView(overlayBadgeBtn)
        permRow.addView(batteryBadgeBtn)
        permRow.addView(usageBadgeBtn)
        col.addView(permRow)

        card.addView(col)
        return card
    }

    private fun buildParallelTipCard(): View {
        val card = makeCard()
        val col = makeCardContent()
        col.addView(makeSectionTitle("Dùng song song với Back mặc định ColorOS"))
        col.addView(TextView(this).apply {
            text = "• Phần thanh Handle (vạch mờ ở cạnh) ưu tiên bắt 6 hướng vuốt của EdgeFlow (kể cả vuốt chéo lên/xuống).\n" +
                "• Mọi vùng cạnh bên ngoài thanh Handle (ví dụ nửa dưới màn hình) vẫn giữ 100% thao tác vuốt Back gốc của ColorOS."
            setTextColor(getColor(R.color.text_secondary))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setLineSpacing(dp(2f).toFloat(), 1.15f)
        })
        card.addView(col)
        return card
    }

    private fun buildEdgeConfigCard(): View {
        val card = makeCard()
        val col = makeCardContent()
        col.addView(makeSectionTitle("Cấu hình Cạnh & 6 Hướng vuốt"))

        val tabs = TabLayout(this).apply {
            addTab(newTab().setText("Cạnh Trái"))
            addTab(newTab().setText("Cạnh Phải"))
            selectTab(getTabAt(if (selectedSide == EdgeSide.LEFT) 0 else 1))
            addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
                override fun onTabSelected(tab: TabLayout.Tab?) {
                    selectedSide = if (tab?.position == 0) EdgeSide.LEFT else EdgeSide.RIGHT
                    bindSelectedEdgeUi()
                }

                override fun onTabUnselected(tab: TabLayout.Tab?) = Unit
                override fun onTabReselected(tab: TabLayout.Tab?) = Unit
            })
        }
        col.addView(tabs)

        edgeEnableSwitch = MaterialSwitch(this).apply {
            text = "Bật vùng vuốt cho cạnh này"
            setTextColor(getColor(R.color.text_primary))
            setPadding(0, dp(10f), 0, dp(6f))
            setOnCheckedChangeListener { _, checked ->
                val cur = prefs.getEdgeConfig(selectedSide)
                if (cur.enabled != checked) {
                    prefs.setEdgeConfig(selectedSide, cur.copy(enabled = checked))
                }
            }
        }
        col.addView(edgeEnableSwitch)

        val onlyInAppSwitch = MaterialSwitch(this).apply {
            text = "Chỉ hiện 2 vạch căn chỉnh khi đang mở app này"
            setTextColor(getColor(R.color.text_primary))
            isChecked = prefs.showHandlesOnlyInApp
            setPadding(0, dp(4f), 0, dp(6f))
            setOnCheckedChangeListener { _, checked -> prefs.showHandlesOnlyInApp = checked }
        }
        col.addView(onlyInAppSwitch)

        val initCfg = prefs.getEdgeConfig(selectedSide)

        yPosSliderRow = addSliderRow(
            col,
            "Vị trí dọc (Y)",
            8,
            92,
            (initCfg.yPercent * 100f).roundToInt(),
            formatValue = { progress -> "${progress}%" },
            onUserChanged = { progress ->
                val cur = prefs.getEdgeConfig(selectedSide)
                prefs.setEdgeConfig(selectedSide, cur.copy(yPercent = progress / 100f))
            },
        )
        heightSliderRow = addSliderRow(
            col,
            "Chiều cao vùng vuốt",
            10,
            75,
            (initCfg.heightPercent * 100f).roundToInt(),
            formatValue = { progress ->
                val approxDp = (resources.displayMetrics.heightPixels * (progress / 100f) / resources.displayMetrics.density).roundToInt()
                if (approxDp > 195) "${progress}% (~${approxDp}dp, >200dp dễ lẫn Back)" else "${progress}% (~${approxDp}dp)"
            },
            onUserChanged = { progress ->
                val cur = prefs.getEdgeConfig(selectedSide)
                prefs.setEdgeConfig(selectedSide, cur.copy(heightPercent = progress / 100f))
            },
        )
        widthSliderRow = addSliderRow(
            col,
            "Độ rộng vùng chạm",
            6,
            48,
            initCfg.touchWidthDp,
            formatValue = { progress -> "${progress} dp" },
            onUserChanged = { progress ->
                val cur = prefs.getEdgeConfig(selectedSide)
                prefs.setEdgeConfig(selectedSide, cur.copy(touchWidthDp = progress))
            },
        )

        val subHeader = TextView(this).apply {
            text = "Hành động theo hướng vuốt"
            setTextColor(getColor(R.color.text_primary))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, dp(10f), 0, dp(6f))
        }
        col.addView(subHeader)

        directionsContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        col.addView(directionsContainer)

        card.addView(col)
        return card
    }

    private fun buildAnimationCard(): View {
        val card = makeCard()
        val col = makeCardContent()
        col.addView(makeSectionTitle("Hiệu ứng mũi tên đồng bộ ColorOS"))

        val themeRow = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12f), dp(10f), dp(12f), dp(10f))
            background = GradientDrawable().apply {
                setColor(0x12808999)
                cornerRadius = dp(14f).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                bottomMargin = dp(10f)
            }
            setOnClickListener { showThemePickerDialog() }
        }
        val themeLabel = TextView(this).apply {
            text = "Chủ đề mũi tên & giọt nước"
            setTextColor(getColor(R.color.text_secondary))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        }
        themeValueText = TextView(this).apply {
            setTextColor(getColor(R.color.text_primary))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, dp(2f), 0, 0)
        }
        themeRow.addView(themeLabel)
        themeRow.addView(themeValueText)
        col.addView(themeRow)

        addSliderRow(
            col,
            "Kích thước hiệu ứng",
            70,
            140,
            (prefs.indicatorScale * 100).roundToInt(),
            formatValue = { p -> "${p}%" },
            onUserChanged = { p -> prefs.indicatorScale = p / 100f },
        )
        addSliderRow(
            col,
            "Độ đậm vạch cạnh",
            0,
            75,
            (prefs.handleVisibleAlpha * 100).roundToInt(),
            formatValue = { p -> if (p == 0) "Ẩn hoàn toàn" else "${p}%" },
            onUserChanged = { p -> prefs.handleVisibleAlpha = p / 100f },
        )
        addSliderRow(
            col,
            "Khoảng cách vuốt ngắn",
            20,
            72,
            prefs.shortSwipeDistanceDp,
            formatValue = { p -> "$p dp" },
            onUserChanged = { p -> prefs.shortSwipeDistanceDp = p },
        )
        addSliderRow(
            col,
            "Khoảng cách vuốt dài",
            68,
            170,
            prefs.longSwipeDistanceDp,
            formatValue = { p -> "$p dp" },
            onUserChanged = { p -> prefs.longSwipeDistanceDp = p },
        )
        addSliderRow(
            col,
            "Góc phân biệt vuốt chéo",
            14,
            38,
            prefs.diagonalAngleDeg.roundToInt(),
            formatValue = { p -> "${p}°" },
            onUserChanged = { p -> prefs.diagonalAngleDeg = p.toFloat() },
        )

        val actionLabelSwitch = MaterialSwitch(this).apply {
            text = "Hiện tên tác vụ cạnh mũi tên khi vuốt"
            setTextColor(getColor(R.color.text_primary))
            isChecked = prefs.showActionLabelOnSwipe
            setPadding(0, dp(6f), 0, 0)
            setOnCheckedChangeListener { _, checked -> prefs.showActionLabelOnSwipe = checked }
        }
        col.addView(actionLabelSwitch)

        val volStepperSwitch = MaterialSwitch(this).apply {
            text = "Thanh âm lượng ColorOS ở tầm ngón cái (ẩn thanh hệ thống)"
            setTextColor(getColor(R.color.text_primary))
            isChecked = prefs.showVolumeStepper
            setPadding(0, dp(4f), 0, 0)
            setOnCheckedChangeListener { _, checked -> prefs.showVolumeStepper = checked }
        }
        col.addView(volStepperSwitch)

        addSliderRow(
            col,
            "Vị trí dọc thanh âm lượng",
            30,
            84,
            (prefs.volumeBarYPercent * 100f).roundToInt(),
            formatValue = { p -> "${p}% từ trên xuống" },
            onUserChanged = { p -> prefs.volumeBarYPercent = p / 100f },
        )

        val initialTimeoutDecisec = (prefs.volumeBarTimeoutMs / 500L).toInt().coerceIn(3, 12)
        addSliderRow(
            col,
            "Tự ẩn sau lần tác động cuối",
            3,
            12,
            initialTimeoutDecisec,
            formatValue = { step ->
                val secs = step / 2.0f
                if (step % 2 == 0) "${secs.toInt()} giây" else "$secs giây"
            },
            onUserChanged = { step -> prefs.volumeBarTimeoutMs = step * 500L },
        )

        val vibSwitch = MaterialSwitch(this).apply {
            text = "Rung phản hồi khi chạm ngưỡng"
            setTextColor(getColor(R.color.text_primary))
            isChecked = prefs.vibrationEnabled
            setPadding(0, dp(4f), 0, 0)
            setOnCheckedChangeListener { _, checked -> prefs.vibrationEnabled = checked }
        }
        col.addView(vibSwitch)

        card.addView(col)
        return card
    }

    private fun buildPrivacyAndShizukuCard(): View {
        val card = makeCard()
        val col = makeCardContent()
        col.addView(makeSectionTitle("App Ngân hàng & Chế độ nâng cao"))

        autoHideSwitch = MaterialSwitch(this).apply {
            text = "Tự động ẩn Handle trong ứng dụng chỉ định"
            setTextColor(getColor(R.color.text_primary))
            isChecked = prefs.autoHideExcludedApps
            setOnCheckedChangeListener { _, checked ->
                if (checked && !UsageStatsHelper.hasUsageAccess(this@MainActivity)) {
                    isChecked = false
                    Toast.makeText(
                        this@MainActivity,
                        "Hãy cấp quyền Truy cập dữ liệu sử dụng ở trên trước",
                        Toast.LENGTH_SHORT,
                    ).show()
                    runCatching { startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }
                    return@setOnCheckedChangeListener
                }
                prefs.autoHideExcludedApps = checked
            }
        }
        col.addView(autoHideSwitch)

        excludedCountText = TextView(this).apply {
            setTextColor(getColor(R.color.text_secondary))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setPadding(0, dp(2f), 0, dp(8f))
        }
        col.addView(excludedCountText)

        val pickExcludedBtn = MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            text = "Chọn ứng dụng tự ẩn (VD: Ngân hàng, Game...)"
            setOnClickListener {
                AppPickerDialog.showMultiSelect(
                    context = this@MainActivity,
                    title = "Chọn ứng dụng tự ẩn Handle",
                    initialSelected = prefs.excludedPackages,
                ) { updated ->
                    prefs.excludedPackages = updated
                    refreshUiState()
                }
            }
        }
        col.addView(pickExcludedBtn)

        val divider = View(this).apply {
            setBackgroundColor(0x1A808999)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1f)).apply {
                topMargin = dp(14f)
                bottomMargin = dp(12f)
            }
        }
        col.addView(divider)

        shizukuSwitch = MaterialSwitch(this).apply {
            text = "Tích hợp Shizuku (Tùy chọn, không dùng Trợ năng)"
            setTextColor(getColor(R.color.text_primary))
            isChecked = prefs.shizukuModeEnabled
            setOnCheckedChangeListener { _, checked ->
                prefs.shizukuModeEnabled = checked
                if (checked) {
                    ShizukuHelper.requestPermissionIfNeeded()
                    ShizukuHelper.ensureBound(this@MainActivity)
                }
                refreshShizukuUi()
            }
        }
        col.addView(shizukuSwitch)

        shizukuStatusText = TextView(this).apply {
            setTextColor(getColor(R.color.text_secondary))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setPadding(0, dp(4f), 0, dp(8f))
        }
        col.addView(shizukuStatusText)

        shizukuActionBtn = MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            text = "Kiểm tra / Cấp quyền Shizuku"
            setOnClickListener {
                if (!ShizukuHelper.isBinderReady()) {
                    Toast.makeText(
                        this@MainActivity,
                        "Chưa phát hiện dịch vụ Shizuku đang chạy",
                        Toast.LENGTH_SHORT,
                    ).show()
                } else {
                    ShizukuHelper.requestPermissionIfNeeded()
                    ShizukuHelper.ensureBound(this@MainActivity)
                }
                refreshShizukuUi()
            }
        }
        col.addView(shizukuActionBtn)

        card.addView(col)
        return card
    }

    private fun addSliderRow(
        parent: LinearLayout,
        label: String,
        min: Int,
        max: Int,
        initial: Int,
        formatValue: (Int) -> String,
        onUserChanged: (Int) -> Unit,
    ): SliderHolder {
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(8f), 0, 0)
        }
        val titleView = TextView(this).apply {
            text = label
            setTextColor(getColor(R.color.text_secondary))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val valueView = TextView(this).apply {
            setTextColor(getColor(R.color.text_primary))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = Typeface.DEFAULT_BOLD
            text = formatValue(initial.coerceIn(min, max))
        }
        header.addView(titleView)
        header.addView(valueView)

        val seekBar = SeekBar(this).apply {
            this.max = max - min
            progress = (initial - min).coerceIn(0, max - min)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    val actual = min + p
                    valueView.text = formatValue(actual)
                    if (fromUser) {
                        onUserChanged(actual)
                    }
                }

                override fun onStartTrackingTouch(sb: SeekBar?) = Unit
                override fun onStopTrackingTouch(sb: SeekBar?) = Unit
            })
        }

        parent.addView(header)
        parent.addView(seekBar)
        return SliderHolder(valueView, seekBar)
    }

    private fun refreshUiState() {
        val hasOverlay = Settings.canDrawOverlays(this)
        masterSwitch.isChecked = prefs.serviceEnabled && hasOverlay
        refreshStatusSummary()

        overlayBadgeBtn.text = if (hasOverlay) {
            "Quyền Hiển thị trên ứng dụng khác: Đã cấp ✓"
        } else {
            "Cấp quyền Hiển thị trên ứng dụng khác (Bắt buộc)"
        }
        overlayBadgeBtn.isEnabled = !hasOverlay

        val pm = getSystemService(POWER_SERVICE) as PowerManager
        val ignoringBattery = pm.isIgnoringBatteryOptimizations(packageName)
        batteryBadgeBtn.text = if (ignoringBattery) {
            "Tối ưu pin: Không hạn chế ✓"
        } else {
            "Bỏ qua tối ưu pin ColorOS (Khuyên dùng)"
        }
        batteryBadgeBtn.isEnabled = !ignoringBattery

        val hasUsage = UsageStatsHelper.hasUsageAccess(this)
        usageBadgeBtn.text = if (hasUsage) {
            "Dữ liệu sử dụng (App gần đây / Tự ẩn): Đã cấp ✓"
        } else {
            "Cấp quyền Dữ liệu sử dụng (Tùy chọn, không dùng Trợ năng)"
        }
        usageBadgeBtn.isEnabled = !hasUsage

        themeValueText.text = prefs.indicatorTheme.titleVi
        bindSelectedEdgeUi()
        excludedCountText.text = "Đang chọn ${prefs.excludedPackages.size} ứng dụng tự ẩn Handle"
        refreshShizukuUi()
    }

    private fun refreshStatusSummary() {
        val hasOverlay = Settings.canDrawOverlays(this)
        statusSubtitle.text = when {
            !hasOverlay -> "Cần cấp quyền Hiển thị trên ứng dụng khác để kích hoạt"
            prefs.serviceEnabled -> "Đang hoạt động trên nền (hỗ trợ Quick Settings Tile)"
            else -> "Đang tạm tắt"
        }
    }

    private fun bindSelectedEdgeUi() {
        val cfg: EdgeConfig = prefs.getEdgeConfig(selectedSide)
        edgeEnableSwitch.isChecked = cfg.enabled

        yPosSliderRow.seekBar.progress = ((cfg.yPercent * 100f).roundToInt() - 8).coerceIn(0, 84)
        yPosSliderRow.valueView.text = "${(cfg.yPercent * 100f).roundToInt()}%"

        heightSliderRow.seekBar.progress = ((cfg.heightPercent * 100f).roundToInt() - 10).coerceIn(0, 65)
        val heightPct = (cfg.heightPercent * 100f).roundToInt()
        val approxDp = (resources.displayMetrics.heightPixels * cfg.heightPercent / resources.displayMetrics.density).roundToInt()
        heightSliderRow.valueView.text = if (approxDp > 195) "${heightPct}% (~${approxDp}dp, >200dp dễ lẫn Back)" else "${heightPct}% (~${approxDp}dp)"

        widthSliderRow.seekBar.progress = (cfg.touchWidthDp - 6).coerceIn(0, 42)
        widthSliderRow.valueView.text = "${cfg.touchWidthDp} dp"

        directionsContainer.removeAllViews()
        GestureDirection.entries.forEach { dir ->
            val slot = prefs.getGestureSlot(selectedSide, dir)
            directionsContainer.addView(buildDirectionRow(dir, slot))
        }
    }

    private fun buildDirectionRow(dir: GestureDirection, slot: GestureSlotConfig): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12f), dp(10f), dp(12f), dp(10f))
            background = GradientDrawable().apply {
                setColor(0x10808999)
                cornerRadius = dp(14f).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                bottomMargin = dp(8f)
            }
            setOnClickListener { showActionPickerDialog(dir) }
        }

        val leftCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val title = TextView(this).apply {
            text = dir.titleVi
            setTextColor(getColor(R.color.text_primary))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = Typeface.DEFAULT_BOLD
        }
        val subtitle = TextView(this).apply {
            text = formatSlotSummary(slot)
            setTextColor(getColor(R.color.brand_primary))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setPadding(0, dp(2f), 0, 0)
        }
        leftCol.addView(title)
        leftCol.addView(subtitle)

        val arrow = TextView(this).apply {
            text = "›"
            setTextColor(getColor(R.color.text_secondary))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
        }

        row.addView(leftCol)
        row.addView(arrow)
        return row
    }

    private fun formatSlotSummary(slot: GestureSlotConfig): String {
        if (slot.action != GestureAction.LAUNCH_APP || slot.targetPackage.isNullOrBlank()) {
            return slot.action.titleVi
        }
        val appLabel = runCatching {
            val info = packageManager.getApplicationInfo(slot.targetPackage, 0)
            packageManager.getApplicationLabel(info).toString()
        }.getOrDefault(slot.targetPackage)
        return "Mở app: $appLabel"
    }

    private fun showActionPickerDialog(direction: GestureDirection) {
        val actions = GestureAction.entries
        val labels = actions.map { it.titleVi }.toTypedArray()
        val current = prefs.getGestureSlot(selectedSide, direction).action
        val checkedIndex = actions.indexOf(current).coerceAtLeast(0)

        MaterialAlertDialogBuilder(this)
            .setTitle("${if (selectedSide == EdgeSide.LEFT) "Cạnh Trái" else "Cạnh Phải"} • ${direction.titleVi}")
            .setSingleChoiceItems(labels, checkedIndex) { dialog, which ->
                val chosen = actions[which]
                dialog.dismiss()
                if (chosen.requiresAppPicker) {
                    AppPickerDialog.showSingleSelect(this, "Chọn ứng dụng để mở") { app ->
                        prefs.setGestureSlot(selectedSide, direction, GestureSlotConfig(chosen, app.packageName))
                        bindSelectedEdgeUi()
                    }
                } else {
                    prefs.setGestureSlot(selectedSide, direction, GestureSlotConfig(chosen, null))
                    bindSelectedEdgeUi()
                }
            }
            .setNegativeButton("Hủy", null)
            .show()
    }

    private fun showThemePickerDialog() {
        val themes = IndicatorTheme.entries
        val labels = themes.map { it.titleVi }.toTypedArray()
        val currentIdx = themes.indexOf(prefs.indicatorTheme).coerceAtLeast(0)

        MaterialAlertDialogBuilder(this)
            .setTitle("Phong cách mũi tên vuốt")
            .setSingleChoiceItems(labels, currentIdx) { dialog, which ->
                prefs.indicatorTheme = themes[which]
                themeValueText.text = themes[which].titleVi
                dialog.dismiss()
            }
            .setNegativeButton("Đóng", null)
            .show()
    }

    private fun refreshShizukuUi() {
        val ready = ShizukuHelper.isBinderReady()
        val granted = ShizukuHelper.hasPermission()
        shizukuStatusText.text = when {
            !prefs.shizukuModeEnabled -> "Đang tắt (dùng hoàn toàn không cần Shizuku hay Trợ năng)."
            !ready -> "Chưa thấy dịch vụ Shizuku chạy. Hãy mở app Shizuku để kích hoạt trước."
            !granted -> "Đã thấy Shizuku nhưng chưa cấp quyền cho EdgeFlow."
            else -> "Shizuku đã kết nối sẵn sàng ✓ (hỗ trợ thêm Back / Đa nhiệm / Khóa màn hình)."
        }
        shizukuActionBtn.visibility = if (prefs.shizukuModeEnabled) View.VISIBLE else View.GONE
    }

    private fun requestOverlayPermission() {
        val intent = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:$packageName"),
        )
        runCatching { startActivity(intent) }
    }

    @SuppressLint("BatteryLife")
    private fun requestIgnoreBatteryOptimizations() {
        val intent = Intent(
            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
            Uri.parse("package:$packageName"),
        )
        runCatching { startActivity(intent) }
    }
}
