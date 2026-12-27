package com.hieu.edgegesture.action

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import com.hieu.edgegesture.IShellService
import rikka.shizuku.Shizuku
import java.util.concurrent.Executors

/** Optional bridge to Shizuku shell execution without touching AccessibilityService. */
object ShizukuHelper {

    private const val REQUEST_CODE_SHIZUKU = 9401
    private const val BIND_TIMEOUT_MS = 4_000L
    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val lock = Any()
    private val pendingCommands = mutableListOf<PendingCommand>()

    private data class PendingCommand(
        val command: String,
        val onDone: ((Boolean) -> Unit)?,
    )

    @Volatile
    private var shellService: IShellService? = null

    @Volatile
    private var bindingInProgress = false

    private val bindTimeoutRunnable = Runnable { failPending(clearService = false) }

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

    private fun getAliveService(): IShellService? {
        val svc = shellService ?: return null
        return if (runCatching { svc.asBinder().isBinderAlive }.getOrDefault(false)) {
            svc
        } else {
            shellService = null
            null
        }
    }

    private fun failPending(clearService: Boolean) {
        mainHandler.removeCallbacks(bindTimeoutRunnable)
        val toFail: List<PendingCommand>
        synchronized(lock) {
            if (clearService) shellService = null
            bindingInProgress = false
            toFail = pendingCommands.toList()
            pendingCommands.clear()
        }
        toFail.forEach { it.onDone?.invoke(false) }
    }

    fun ensureBound(context: Context) {
        if (!hasPermission()) return
        synchronized(lock) {
            if (getAliveService() != null || bindingInProgress) return
            bindingInProgress = true
        }
        mainHandler.removeCallbacks(bindTimeoutRunnable)
        mainHandler.postDelayed(bindTimeoutRunnable, BIND_TIMEOUT_MS)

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
                    val svc = IShellService.Stub.asInterface(binder)
                    if (svc == null) {
                        failPending(clearService = true)
                        return
                    }
                    mainHandler.removeCallbacks(bindTimeoutRunnable)
                    val queued: List<PendingCommand>
                    synchronized(lock) {
                        shellService = svc
                        bindingInProgress = false
                        queued = pendingCommands.toList()
                        pendingCommands.clear()
                    }
                    queued.forEach { dispatch(svc, it.command, it.onDone) }
                }

                override fun onServiceDisconnected(name: ComponentName?) {
                    failPending(clearService = true)
                }
            })
        }.onFailure {
            failPending(clearService = false)
        }
    }

    fun runCommand(context: Context, command: String, onDone: ((Boolean) -> Unit)? = null) {
        if (!hasPermission()) {
            onDone?.invoke(false)
            return
        }
        synchronized(lock) {
            val alive = getAliveService()
            if (alive != null) {
                dispatch(alive, command, onDone)
                return
            }
            pendingCommands.add(PendingCommand(command, onDone))
        }
        ensureBound(context)
    }

    private fun dispatch(svc: IShellService, command: String, onDone: ((Boolean) -> Unit)?) {
        executor.execute {
            val ok = runCatching { svc.exec(command) }.getOrElse {
                shellService = null
                false
            }
            onDone?.invoke(ok)
        }
    }
}
