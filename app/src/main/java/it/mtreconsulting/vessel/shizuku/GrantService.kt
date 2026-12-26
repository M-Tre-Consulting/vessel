package it.mtreconsulting.vessel.shizuku

import it.mtreconsulting.vessel.vm.VmPermissions
import kotlin.concurrent.thread
import kotlin.system.exitProcess

/** Runs as the shell user inside Shizuku. It takes no arguments, so it can only grant these two permissions to us. */
class GrantService : IGrantService.Stub() {
    override fun destroy() = exitProcess(0)

    override fun grantVmPermissions(): String {
        val errors = VmPermissions.ALL.mapNotNull { permission ->
            shell("pm", "grant", PACKAGE, permission)?.let { "$permission: $it" }
        }
        // The last grant kills the app, so bring it back, then end this process.
        if (errors.isEmpty()) {
            Thread.sleep(400)
            shell("am", "start", "-n", "$PACKAGE/.MainActivity")
            thread { Thread.sleep(500); exitProcess(0) }
        }
        return errors.joinToString("\n")
    }

    /** Returns null on success, otherwise the command's output. */
    private fun shell(vararg command: String): String? {
        val process = ProcessBuilder(*command).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText().trim()
        return if (process.waitFor() == 0) null else output
    }

    private companion object { const val PACKAGE = "it.mtreconsulting.vessel" }
}
