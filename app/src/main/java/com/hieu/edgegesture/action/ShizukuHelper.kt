package com.hieu.edgegesture.action

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import com.hieu.edgegesture.IShellService
import rikka.shizuku.Shizuku
import java.util.concurrent.Executors

/** Optional bridge to Shizuku shell execution without touching AccessibilityService. */
object ShizukuHelper {

    private const val REQUEST_CODE_SHIZUKU = 9401
    private val executor = Executors.newSingleThreadExecutor()

    @Volatile
    private var shellService: IShellService? = null

    @Volatile
    private var bindingInProgress = false

    fun isBinderReady(): Boolean = runCatching { Shizuku.pingBinder() }.getOrDefault(false)

    fun hasPermission(): Boolean {
        if (!isBinderReady()) return false
        return runCatching {
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
    }

    fun requestPermissionIfNeeded() {
        if (!isBinderReady() || hasPermission()) return
        runCatching { Shizuku.requestPermission(REQUEST_CODE_SHIZUKU) }
    }

    fun ensureBound(context: Context) {
        if (!hasPermission() || shellService != null || bindingInProgress) return
        bindingInProgress = true
        val args = Shizuku.UserServiceArgs(
            ComponentName(context.packageName, ShellUserService::class.java.name),
        )
            .daemon(false)
            .processNameSuffix("shizuku_shell")
            .debuggable(false)
            .version(1)

        runCatching {
            Shizuku.bindUserService(args, object : ServiceConnection {
                override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                    shellService = IShellService.Stub.asInterface(binder)
                    bindingInProgress = false
                }

                override fun onServiceDisconnected(name: ComponentName?) {
                    shellService = null
                    bindingInProgress = false
                }
            })
        }.onFailure {
            bindingInProgress = false
        }
    }

    fun runCommand(context: Context, command: String, onDone: ((Boolean) -> Unit)? = null) {
        if (!hasPermission()) {
            onDone?.invoke(false)
            return
        }
        ensureBound(context)
        executor.execute {
            val svc = shellService
            val ok = if (svc != null) {
                runCatching { svc.exec(command) }.getOrDefault(false)
            } else {
                false
            }
            onDone?.invoke(ok)
        }
    }
}
