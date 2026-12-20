package com.hieu.edgegesture.action

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.KeyEvent
import android.widget.Toast
import com.hieu.edgegesture.data.GesturePrefs
import com.hieu.edgegesture.model.EdgeSide
import com.hieu.edgegesture.model.GestureAction
import com.hieu.edgegesture.model.GestureSlotConfig

/** Callback interface from ActionExecutor back to the overlay service UI. */
interface OverlayActionHost {
    fun showQuickTools(side: EdgeSide, anchorY: Float)
    fun showRecentSwitcher(side: EdgeSide, anchorY: Float)
    fun showVolumeStepper(side: EdgeSide, anchorY: Float)
    fun snoozeHandles(durationMs: Long)
}

/** Executes gesture actions cleanly without any AccessibilityService. */
class ActionExecutor(
    private val context: Context,
    private val prefs: GesturePrefs,
    private val host: OverlayActionHost,
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    @Volatile
    private var torchEnabled = false

    private var torchCallbackRegistered = false
    private val torchCallback = object : CameraManager.TorchCallback() {
        override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
            if (cameraId == backFlashCameraId()) {
                torchEnabled = enabled
            }
        }
    }

    init {
        registerTorchCallbackIfPossible()
    }

    fun release() {
        if (torchCallbackRegistered) {
            runCatching { cameraManager?.unregisterTorchCallback(torchCallback) }
            torchCallbackRegistered = false
        }
    }

    fun isTorchOn(): Boolean = torchEnabled

    fun execute(slot: GestureSlotConfig, side: EdgeSide, anchorY: Float) {
        when (slot.action) {
            GestureAction.NONE -> Unit
            GestureAction.HOME -> goHome()
            GestureAction.QUICK_TOOLS -> host.showQuickTools(side, anchorY)
            GestureAction.RECENT_SWITCHER -> host.showRecentSwitcher(side, anchorY)
            GestureAction.PREVIOUS_APP -> switchToPreviousApp()
            GestureAction.NOTIFICATIONS -> expandStatusBar(quickSettings = false)
            GestureAction.QUICK_SETTINGS -> expandStatusBar(quickSettings = true)
            GestureAction.FLASHLIGHT -> toggleFlashlight()
            GestureAction.MEDIA_PLAY_PAUSE -> sendMediaKey(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
            GestureAction.MEDIA_NEXT -> sendMediaKey(KeyEvent.KEYCODE_MEDIA_NEXT)
            GestureAction.MEDIA_PREV -> sendMediaKey(KeyEvent.KEYCODE_MEDIA_PREVIOUS)
            GestureAction.VOLUME_UP -> adjustVolumeWithStepper(AudioManager.ADJUST_RAISE, side, anchorY)
            GestureAction.VOLUME_DOWN -> adjustVolumeWithStepper(AudioManager.ADJUST_LOWER, side, anchorY)
            GestureAction.VOLUME_MUTE -> toggleRingerOrMute()
            GestureAction.LAUNCH_APP -> launchPackage(slot.targetPackage)
            GestureAction.SNOOZE_EDGE -> host.snoozeHandles(15_000L)
            GestureAction.SHIZUKU_BACK -> executeShizukuCommand("input keyevent 4")
            GestureAction.SHIZUKU_RECENTS -> executeShizukuCommand("input keyevent 187")
            GestureAction.SHIZUKU_LOCK_SCREEN -> executeShizukuCommand("input keyevent 223")
            GestureAction.SHIZUKU_SCREENSHOT -> executeShizukuCommand("input keyevent 120")
        }
    }

    fun toggleFlashlight(): Boolean {
        val mgr = cameraManager
        val camId = backFlashCameraId()
        if (camId == null || mgr == null) {
            toast("Thiết bị không hỗ trợ đèn pin")
            return false
        }
        val next = !torchEnabled
        return runCatching {
            mgr.setTorchMode(camId, next)
            torchEnabled = next
            true
        }.getOrElse {
            toast("Không thể bật đèn pin lúc này")
            false
        }
    }

    fun expandStatusBar(quickSettings: Boolean) {
        val methodName = if (quickSettings) "expandSettingsPanel" else "expandNotificationsPanel"
        val invoked = invokeStatusBarMethod(methodName)
        if (!invoked && prefs.shizukuModeEnabled && ShizukuHelper.hasPermission()) {
            val cmd = if (quickSettings) "cmd statusbar expand-settings" else "cmd statusbar expand-notifications"
            executeShizukuCommand(cmd)
        } else if (!invoked) {
            toast("ColorOS chặn kéo thanh trạng thái không quyền hệ thống; hãy bật Shizuku nếu cần thao tác này")
        }
    }

    fun toggleAutoRotate(): Boolean {
        if (!Settings.System.canWrite(context)) {
            val intent = Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching { context.startActivity(intent) }
            toast("Hãy cấp quyền Sửa cài đặt hệ thống để bật/tắt xoay màn hình")
            return false
        }
        val current = Settings.System.getInt(
            context.contentResolver,
            Settings.System.ACCELEROMETER_ROTATION,
            0,
        )
        val next = if (current == 1) 0 else 1
        Settings.System.putInt(context.contentResolver, Settings.System.ACCELEROMETER_ROTATION, next)
        return next == 1
    }

    fun launchPackage(packageName: String?) {
        if (packageName.isNullOrBlank()) {
            toast("Chưa chọn ứng dụng cho cử chỉ này")
            return
        }
        val launchIntent = context.packageManager.getLaunchIntentForPackage(packageName)
        if (launchIntent == null) {
            toast("Không tìm thấy ứng dụng để mở")
            return
        }
        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        runCatching { context.startActivity(launchIntent) }
            .onFailure { toast("Không thể mở ứng dụng") }
    }

    private fun goHome() {
        val intent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_HOME)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        runCatching { context.startActivity(intent) }
    }

    private fun switchToPreviousApp() {
        if (!UsageStatsHelper.hasUsageAccess(context)) {
            toast("Cần cấp Quyền truy cập dữ liệu sử dụng để chuyển nhanh app trước")
            return
        }
        val current = UsageStatsHelper.getCurrentForegroundPackage(context)
        val recents = UsageStatsHelper.getRecentLaunchableApps(context, limit = 6)
        val target = recents.firstOrNull { it.packageName != current } ?: recents.firstOrNull()
        if (target != null) {
            launchPackage(target.packageName)
        } else {
            toast("Chưa có ứng dụng trước đó")
        }
    }

    private fun sendMediaKey(keyCode: Int) {
        val now = SystemClock.uptimeMillis()
        audioManager.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0))
        audioManager.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0))
    }

    private fun adjustVolumeWithStepper(direction: Int, side: EdgeSide, anchorY: Float) {
        val flags = if (prefs.showVolumeStepper) 0 else AudioManager.FLAG_SHOW_UI
        audioManager.adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, flags)
        if (prefs.showVolumeStepper) {
            host.showVolumeStepper(side, anchorY)
        }
    }

    private fun toggleRingerOrMute() {
        val current = audioManager.ringerMode
        val next = when (current) {
            AudioManager.RINGER_MODE_NORMAL -> AudioManager.RINGER_MODE_VIBRATE
            AudioManager.RINGER_MODE_VIBRATE -> AudioManager.RINGER_MODE_SILENT
            else -> AudioManager.RINGER_MODE_NORMAL
        }
        runCatching {
            audioManager.ringerMode = next
        }.onFailure {
            audioManager.adjustStreamVolume(
                AudioManager.STREAM_MUSIC,
                AudioManager.ADJUST_TOGGLE_MUTE,
                AudioManager.FLAG_SHOW_UI,
            )
        }
    }

    private fun executeShizukuCommand(command: String) {
        if (!prefs.shizukuModeEnabled) {
            toast("Tính năng này cần bật chế độ Shizuku trong EdgeFlow")
            return
        }
        if (!ShizukuHelper.isBinderReady() || !ShizukuHelper.hasPermission()) {
            toast("Shizuku chưa chạy hoặc chưa cấp quyền")
            return
        }
        ShizukuHelper.runCommand(context, command) { ok ->
            if (!ok) {
                mainHandler.post { toast("Không thực thi được lệnh qua Shizuku") }
            }
        }
    }

    @SuppressLint("WrongConstant", "PrivateApi")
    private fun invokeStatusBarMethod(methodName: String): Boolean = runCatching {
        val sbService = context.getSystemService("statusbar") ?: return@runCatching false
        val sbClass = Class.forName("android.app.StatusBarManager")
        val method = sbClass.getMethod(methodName)
        method.invoke(sbService)
        true
    }.getOrDefault(false)

    private fun registerTorchCallbackIfPossible() {
        val mgr = cameraManager ?: return
        if (torchCallbackRegistered) return
        runCatching {
            mgr.registerTorchCallback(torchCallback, mainHandler)
            torchCallbackRegistered = true
        }
    }

    private fun backFlashCameraId(): String? {
        val mgr = cameraManager ?: return null
        return runCatching {
            mgr.cameraIdList.firstOrNull { id ->
                val chars = mgr.getCameraCharacteristics(id)
                val hasFlash = chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
                val facing = chars.get(CameraCharacteristics.LENS_FACING)
                hasFlash && facing == CameraCharacteristics.LENS_FACING_BACK
            }
        }.getOrNull()
    }

    private fun toast(message: String) {
        mainHandler.post {
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
        }
    }
}
