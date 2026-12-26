package it.mtreconsulting.vessel.vm

import android.content.Context
import android.os.Build
import it.mtreconsulting.vessel.Updates
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * What happened during a machine's last start, for finding out why it failed. Kept next to the machine, never sent anywhere.
 * Android runs its VM service and crosvm under our own user ID, so logcat lets us read their messages without extra permissions.
 */
class VmLog(private val context: Context, private val file: File) {
    private val time = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.ROOT)
    private var started = 0L

    @Synchronized fun begin(machine: Machine) {
        started = System.currentTimeMillis(); file.parentFile?.mkdirs()
        file.writeText("Vessel ${Updates.current(context)}, ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (${Build.ID}), kernel ${System.getProperty("os.version")}\n" +
            "${machine.source}, ${machine.memoryMib} MiB, ${if (machine.allCores) "all cores" else "1 core"}, network ${machine.network}, ${machine.drives.size} drives\n")
        add("start")
    }
    @Synchronized fun add(line: String) { runCatching { file.appendText("${time.format(Date())}  $line\n") } }

    /** Adds the system's messages and the end of the console. Returns the most telling error, if there is one. */
    @Synchronized fun finish(console: String): String? {
        val system = runCatching {
            val p = ProcessBuilder("logcat", "-d", "-v", "time", "-T", time.format(Date(started)), "-s", "virtmgr:I", "crosvm:I", "VirtualMachine:W", "VesselVm:I", "libc:F", "DEBUG:F").redirectErrorStream(true).start()
            val text = p.inputStream.bufferedReader().readText(); p.waitFor(3, TimeUnit.SECONDS); text.lines().takeLast(400)
        }.getOrDefault(emptyList())
        runCatching { file.appendText("\n--- system ---\n${system.joinToString("\n")}\n\n--- end of console ---\n${console.takeLast(3000).replace(ESCAPES, "")}\n") }
        return system.firstOrNull { it.contains(" E/crosvm") }?.substringAfter("): ")
    }
    private companion object { val ESCAPES = Regex("\u001b\\[[0-9;?]*[A-Za-z]|\r") }
}
