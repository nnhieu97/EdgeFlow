package com.hieu.edgegesture.action

import androidx.annotation.Keep
import com.hieu.edgegesture.IShellService

/** Runs inside Shizuku's privileged shell process only when the user explicitly opts in. */
@Keep
class ShellUserService : IShellService.Stub() {

    override fun exec(command: String): Boolean = runCatching {
        val process = ProcessBuilder("sh", "-c", command)
            .redirectErrorStream(true)
            .start()
        val exitCode = process.waitFor()
        exitCode == 0
    }.getOrDefault(false)

    override fun destroy() {
        System.exit(0)
    }
}
