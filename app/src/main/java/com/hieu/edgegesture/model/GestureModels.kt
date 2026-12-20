package com.hieu.edgegesture.model

/** Side of the screen where an edge handle is placed. */
enum class EdgeSide {
    LEFT,
    RIGHT,
}

/** Six supported swipe directions per handle (3 angles x short/long distance). */
enum class GestureDirection(
    val titleVi: String,
    val baseAngleDeg: Float,
    val isLong: Boolean,
) {
    SHORT_STRAIGHT("Vuốt ngang (Ngắn)", 0f, false),
    LONG_STRAIGHT("Vuốt ngang (Dài)", 0f, true),
    SHORT_UP("Vuốt chéo lên (Ngắn)", -40f, false),
    LONG_UP("Vuốt chéo lên (Dài)", -40f, true),
    SHORT_DOWN("Vuốt chéo xuống (Ngắn)", 40f, false),
    LONG_DOWN("Vuốt chéo xuống (Dài)", 40f, true),
}

/** Visual themes for the fluid edge droplet & ColorOS-synced chevron. */
enum class IndicatorTheme(val titleVi: String) {
    COLOROS_SYNC("Đồng bộ ColorOS (Tự động Sáng/Tối)"),
    COLOROS_DARK("ColorOS Tối (Kính đen mờ)"),
    COLOROS_LIGHT("ColorOS Sáng (Kính trắng mờ)"),
    ACCENT_PILL("Màu nhấn hiện đại"),
}

/** Actions assignable to any edge direction without using AccessibilityService. */
enum class GestureAction(
    val titleVi: String,
    val shortLabel: String,
    val requiresShizuku: Boolean = false,
    val requiresUsageStats: Boolean = false,
    val requiresAppPicker: Boolean = false,
) {
    NONE("Nhường hệ thống / Tắt", "Tắt"),
    HOME("Màn hình chính (Home)", "Home"),
    QUICK_TOOLS("Quick Tools nổi", "Quick Tools"),
    RECENT_SWITCHER("Chuyển nhanh app gần đây", "App gần đây", requiresUsageStats = true),
    PREVIOUS_APP("Quay lại app vừa mở", "App trước", requiresUsageStats = true),
    NOTIFICATIONS("Mở Thanh thông báo", "Thông báo"),
    QUICK_SETTINGS("Mở Cài đặt nhanh", "Cài đặt nhanh"),
    FLASHLIGHT("Bật / Tắt Đèn pin", "Đèn pin"),
    MEDIA_PLAY_PAUSE("Phát / Tạm dừng nhạc", "Phát/Dừng"),
    MEDIA_NEXT("Chuyển bài tiếp theo", "Bài tiếp"),
    MEDIA_PREV("Quay lại bài trước", "Bài trước"),
    VOLUME_UP("Tăng âm lượng", "Tăng âm"),
    VOLUME_DOWN("Giảm âm lượng", "Giảm âm"),
    VOLUME_MUTE("Bật / Tắt im lặng", "Im lặng"),
    LAUNCH_APP("Mở ứng dụng chỉ định...", "Mở app", requiresAppPicker = true),
    SNOOZE_EDGE("Tạm ẩn thanh vuốt 15 giây", "Tạm ẩn 15s"),

    // Optional Shizuku actions (never uses AccessibilityService)
    SHIZUKU_BACK("Quay lại (Back) [Shizuku]", "Quay lại", requiresShizuku = true),
    SHIZUKU_RECENTS("Đa nhiệm hệ thống [Shizuku]", "Đa nhiệm", requiresShizuku = true),
    SHIZUKU_LOCK_SCREEN("Khóa màn hình [Shizuku]", "Khóa máy", requiresShizuku = true),
    SHIZUKU_SCREENSHOT("Chụp ảnh màn hình [Shizuku]", "Chụp màn", requiresShizuku = true),
}

data class EdgeConfig(
    val enabled: Boolean,
    val yPercent: Float,
    val heightPercent: Float,
    val touchWidthDp: Int,
)

data class GestureSlotConfig(
    val action: GestureAction,
    val targetPackage: String? = null,
)
