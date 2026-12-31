package it.mtreconsulting.vessel.vm

import android.content.Context
import android.system.virtualmachine.VirtualMachine
import android.system.virtualmachine.VirtualMachineCallback
import android.system.virtualmachine.VirtualMachineConfig
import android.system.virtualmachine.VirtualMachineCustomImageConfig
import android.system.virtualmachine.VirtualMachineCustomImageConfig.Disk
import android.system.virtualmachine.VirtualMachineCustomImageConfig.GpuConfig
import android.system.virtualmachine.VirtualMachineManager
import android.os.ParcelFileDescriptor
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import it.mtreconsulting.vessel.R
import it.mtreconsulting.vessel.Settings
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** Runs one machine, from download to shutdown. The same object is reused each time it starts. */
class VmSession(private val context: Context, private val store: MachineStore, private val alpine: Alpine, val id: String) {
    private val phaseState = MutableStateFlow<Phase>(Phase.Stopped)
    val phase = phaseState.asStateFlow()
    val terminal = TerminalHost(::send)
    @Volatile var onOutput: (ByteArray, Int) -> Unit = { _, _ -> }

    private val writer = Executors.newSingleThreadExecutor()
    @Volatile private var input: OutputStream? = null
    @Volatile private var vm: VirtualMachine? = null
    @Volatile private var stopRequested = false
    @Volatile private var restart = false
    private val forwarder = PortForwarder { address() }
    private val usageState = MutableStateFlow<Usage?>(null)
    /** Null until Vessel's helper answers. It only changes while someone calls [watch]. */
    val usage = usageState.asStateFlow()
    private val shellState = MutableStateFlow(emptyList<Shell>())
    /** Terminals next to the console. */
    val shells = shellState.asStateFlow()
    private val selectedState = MutableStateFlow<Shell?>(null)
    /** The terminal on screen, or null for the console. */
    val selected = selectedState.asStateFlow()
    private val problemState = MutableStateFlow<String?>(null)
    /** Why the last [work] did not succeed. */
    val problem = problemState.asStateFlow()
    private val log = VmLog(context, logFile)
    val logFile get() = store.file(id, "log.txt")

    fun start(onEnd: () -> Unit) {
        stopRequested = false; restart = false; phaseState.value = Phase.Booting
        terminal.feed("\u001bc\u001b[3J".toByteArray())
        thread(name = "vm-$id") {
            do { restart = false; stopRequested = false; cycle() } while (restart)
            onEnd()
        }
    }

    fun work(step: Int, block: ((Float) -> Unit) -> Unit, onEnd: () -> Unit) {
        val title = context.getString(step)
        stopRequested = false; problemState.value = null; phaseState.value = Phase.Preparing(title, null)
        thread(name = "work-$id") {
            var shown = -1
            try { block { p -> if (stopRequested) throw Cancelled(); val now = (p * 200).toInt(); if (now != shown) { shown = now; phaseState.value = Phase.Preparing(title, p) } } }
            catch (e: Throwable) { if (!stopRequested) { Log.e(TAG, "Work failed", e); problemState.value = if (e is MachineStore.NoSpace) context.getString(R.string.error_space) else e.message ?: e.javaClass.simpleName } }
            phaseState.value = Phase.Stopped; onEnd()
        }
    }
    fun clearProblem() { problemState.value = null }
    private class Cancelled : IOException()
    /** Stops downloads and copies too, at their next step. */
    private fun report(step: String, progress: Float?) { if (stopRequested) throw Cancelled(); phaseState.value = Phase.Preparing(step, progress) }

    private fun cycle() {
        log.begin(store.get(id)!!)
        try {
            val machine = store.get(id)!!; val alpineLinux = machine.source == Source.ALPINE
            if (machine.distro != null && !machine.installed) install(machine, machine.distro)
            if (alpineLinux && !alpine.ready) synchronized(LOCK) { alpine.prepare(::report) }
            if (alpineLinux && !store.get(id)!!.installed && !stopRequested) {
                phaseState.value = Phase.Installing
                val tail = run(install = true)
                if (!stopRequested) {
                    check(Alpine.INSTALLED in tail) { context.getString(R.string.error_install) + " " + tail.lines().lastOrNull { "failed" in it }.orEmpty() }
                    store.save(store.get(id)!!.copy(installed = true))
                }
            }
            if (!stopRequested) { phaseState.value = Phase.Booting; run(install = false) }
            phaseState.value = Phase.Stopped
        } catch (e: Throwable) {
            Log.e(TAG, "Session failed", e); log.add("failed: ${e.stackTraceToString()}")
            phaseState.value = if (stopRequested) Phase.Stopped else Phase.Failed(e.message ?: e.javaClass.simpleName)
        }
    }

    /** Downloads the distribution's image and makes it the machine's disk. */
    private fun install(machine: Machine, distro: Distro) {
        val drive = machine.drives.first { !it.readOnly }
        distro.install(context, store.file(id, drive.file), drive.sizeGib.toLong() shl 30, { stopRequested }, ::report)
        if (!stopRequested) store.save(store.get(id)!!.copy(installed = true))
    }

    fun send(text: String) = send(text.toByteArray())
    fun send(bytes: ByteArray) { writer.execute { runCatching { input?.apply { write(bytes); flush() } } } }

    /** Asks the guest to power off, then forces it if it has not stopped in time. */
    fun shutDown() {
        val machine = store.get(id); val wasRunning = phase.value is Phase.Running && machine?.managed == true
        phaseState.value = Phase.Stopping; stopRequested = true
        if (wasRunning) send("\u0003\n${if (machine.distro != null) "sudo " else ""}poweroff\n") else forceStop()
        thread { Thread.sleep(if (machine?.distro != null) 30_000 else 10_000); if (phaseState.value is Phase.Stopping) forceStop() }
    }
    fun restart() { restart = true; shutDown() }
    fun applyForwards() { if (vm != null) store.get(id)?.let { m -> thread { forwarder.update(if (m.network) m.forwards else emptyList(), m.lan) } } }

    /** Asks Vessel's helper in the machine. Throws if it is not there. */
    private fun ask(request: String): ParcelFileDescriptor {
        val socket = (vm ?: throw IOException(context.getString(R.string.state_off))).connectVsock(HELPER_PORT)
        try { FileOutputStream(socket.fileDescriptor).write("$request\n".toByteArray()) } catch (e: IOException) { socket.close(); throw e }
        return socket
    }
    private fun measure(): Usage? = runCatching { ask("stats").use { s -> FileInputStream(s.fileDescriptor).bufferedReader().readLine() } }.getOrNull()?.let { Usage.parse(it, usageState.value) }
    /** The machine's address on the phone's own network. It can change only when the machine starts again. */
    private fun address(): String? = if (store.get(id)?.managed != true) null else usageState.value?.address ?: measure()?.address
    /** Keeps [usage] up to date until it is cancelled. */
    suspend fun watch() = withContext(Dispatchers.IO) { while (true) { if (vm != null && store.get(id)?.managed == true) { val now = measure(); if (vm != null) usageState.value = now }; delay(2000) } }

    @Synchronized fun openShell(command: String? = null, onOutput: (String) -> Unit = {}) {
        val number = generateSequence(2) { it + 1 }.first { n -> shellState.value.none { it.number == n } }
        val shell = Shell(number, command, ::ask, onOutput, ::ended)
        shellState.value += shell; selectedState.value = shell; shell.start()
    }
    @Synchronized private fun ended(shell: Shell) { shellState.value -= shell; if (selectedState.value === shell) selectedState.value = shellState.value.lastOrNull() }
    fun select(shell: Shell?) { selectedState.value = shell }
    /** Runs [command] where the user can see it. With our helper it gets a terminal of its own, so it cannot end up in another program. */
    fun show(command: String) { if (usageState.value != null) openShell(keep(command)) else { selectedState.value = null; send("$command\n") } }
    /** Leaves the result on screen instead of closing the terminal. */
    private fun keep(command: String) = "$command; exec \"\$SHELL\" -l"

    /** Runs a preset's setup in a terminal of its own as soon as the machine can. Tries again at the next start if it did not get to the end. */
    private fun prepare(current: VirtualMachine, command: String) = thread(name = "setup-$id") {
        while (vm === current && measure() == null) Thread.sleep(2000)
        if (vm !== current) return@thread
        var tail = ""
        openShell(keep(command)) { text ->
            tail = (tail + text).takeLast(4096)
            if (SETUP_DONE in tail) { tail = ""; store.get(id)?.takeIf { it.preset != null || it.customPresetId != null }?.let { store.save(it.copy(preset = null, customPresetId = null)) } }
        }
    }

    /** Runs a user-defined preset in a new terminal on an already-running machine. */
    fun runCustomPreset(preset: CustomPreset) = show(preset.shellCommand())

    /** Plays the desktop's sound, or returns null if the machine has none. */
    fun openSound(): Sound? = runCatching { Sound(ask("audio")) }.getOrNull()

    /** Sends a file into ~/Inbox/<name> inside a running managed machine, returning its guest path. */
    fun sendFile(name: String, size: Long, input: java.io.InputStream): String {
        val safe = name.substringAfterLast('/').substringAfterLast('\\').replace('\n', '_').replace('\r', '_').ifBlank { "file" }
        ask("put $size $safe").use { socket ->
            val out = FileOutputStream(socket.fileDescriptor); val buf = ByteArray(1 shl 16); var left = size
            while (left > 0) {
                val n = input.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
                if (n < 0) throw IOException("Unexpected end of file")
                out.write(buf, 0, n); left -= n
            }
            out.flush()
            val reply = FileInputStream(socket.fileDescriptor).bufferedReader().readLine() ?: throw IOException("No reply from machine")
            if (reply.startsWith("OK ")) return reply.removePrefix("OK ")
            throw IOException(reply.removePrefix("ERR "))
        }
    }

    /** Downloads a file from a running managed machine into [output], returning the byte count. */
    fun receiveFile(path: String, output: OutputStream): Long {
        val clean = path.trim().replace('\n', ' ').replace('\r', ' ')
        ask("get $clean").use { socket ->
            val inp = java.io.BufferedInputStream(FileInputStream(socket.fileDescriptor), 1 shl 16)
            val header = StringBuilder()
            while (true) { val b = inp.read(); if (b < 0 || b == '\n'.code) break; header.append(b.toChar()) }
            val line = header.toString()
            if (!line.startsWith("OK ")) throw IOException(line.removePrefix("ERR ").ifEmpty { "Transfer failed" })
            val size = line.removePrefix("OK ").toLongOrNull() ?: throw IOException("Bad size")
            val buf = ByteArray(1 shl 16); var left = size
            while (left > 0) {
                val n = inp.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
                if (n < 0) throw IOException("Unexpected end of stream")
                output.write(buf, 0, n); left -= n
            }
            output.flush(); return size
        }
    }

    /** Opens the desktop our Alpine offers over vsock. Throws if there is none. */
    fun openScreen(): RfbClient {
        val socket = (vm ?: throw IOException(context.getString(R.string.state_off))).connectVsock(Alpine.SCREEN_PORT)
        return RfbClient(FileInputStream(socket.fileDescriptor), FileOutputStream(socket.fileDescriptor), socket, null).also { try { it.connect() } catch (e: Exception) { it.close(); throw e } }
    }
    /** Opens a VNC server that the guest runs on its network. */
    fun openVnc(port: Int, password: String?): RfbClient {
        val socket = PortForwarder.connect(port) ?: throw IOException(context.getString(R.string.error_no_vnc, port))
        socket.tcpNoDelay = true
        return RfbClient(socket.getInputStream(), socket.getOutputStream(), socket, password).also { try { it.connect() } catch (e: Exception) { it.close(); throw e } }
    }

    fun forceStop() { stopRequested = true; runCatching { vm?.stop() } }

    /** Runs the VM until it stops and returns the end of its console output. */
    private fun run(install: Boolean): String {
        val machine = store.get(id)!!
        val image = VirtualMachineCustomImageConfig.Builder().setName(id)
        when (machine.source) {
            Source.ALPINE -> {
                image.setKernelPath(alpine.kernel.path).setInitrdPath((if (install) alpine.installerInitrd else alpine.startInitrd).path)
                val params = if (install) Alpine.INSTALL_PARAMS else "${Alpine.RUN_PARAMS} vessel.time=${System.currentTimeMillis() / 1000}"
                params.split(" ").forEach { image.addParam(it) }
            }
            Source.UEFI -> image.setBootloaderPath(UEFI_FIRMWARE)
            Source.KERNEL -> {
                image.setKernelPath(store.file(id, "kernel").path)
                store.file(id, "initrd").takeIf { it.exists() }?.let { image.setInitrdPath(it.path) }
                machine.kernelParams.split(" ").filter { it.isNotBlank() }.forEach { image.addParam(it) }
            }
        }
        store.grow(machine)
        if (install) image.addDisk(Disk.RODisk(alpine.iso.path))
        val drives = if (machine.source == Source.UEFI) Boot.order(machine.drives) { store.file(id, it.file) } else machine.drives
        if (machine.source == Source.UEFI) drives.firstOrNull()?.let { first ->
            log.add("starting from ${first.label}")
            if (!first.readOnly) runCatching { if (Boot.repair(store.file(id, first.file))) log.add("copied its boot loader to the standard place") }.onFailure { log.add("boot loader check failed: $it") }
        }
        val disks = drives.map { val path = store.file(id, it.file).path; if (it.readOnly) Disk.RODisk(path) else Disk.RWDisk(path) }
        // Second place, where U-Boot does not look for systems.
        val seed = machine.distro?.let { distro -> store.file(id, "seed.iso").also { it.writeBytes(distro.seed("vessel", System.currentTimeMillis() / 1000, Tools.archive(Tools.reader(context)), Settings.prefs.value.sshKey)) }.let { Disk.RODisk(it.path) } }
        (disks.take(1) + listOfNotNull(seed) + disks.drop(1)).forEach { image.addDisk(it) }
        if (machine.share != Share.NONE && !install) if (Share.allowed) runCatching { machine.share.attach(image) }.onFailure { log.add("phone storage is not available: $it") } else log.add("phone storage is not shared: Vessel may not access all files")
        image.useNetwork(machine.network && !install)
        // Always attached: without a GPU, Android switches to a reduced crosvm that has no network support.
        image.setGpuConfig(
            GpuConfig.Builder().setBackend("gfxstream")
                .setRendererUseEgl(false).setRendererUseGles(false).setRendererUseGlx(false)
                .setRendererUseSurfaceless(true).setRendererUseVulkan(true)
                .setContextTypes(arrayOf("gfxstream-vulkan", "gfxstream-composer")).build(),
        )
        val config = VirtualMachineConfig.Builder(context).setProtectedVm(false)
            .setMemoryBytes(machine.memoryMib.toLong() shl 20).setCpuTopology(if (machine.allCores) 1 else 0)
            .setDebugLevel(1).setVmOutputCaptured(true).setVmConsoleInputSupported(true).setConsoleInputDevice(if (machine.source == Source.UEFI) "ttyS0" else "hvc0")
            .setCustomImageConfig(image.build()).build()

        val manager = context.getSystemService(VirtualMachineManager::class.java)
        runCatching { manager.delete(id) }
        val stopped = CountDownLatch(1); var error: String? = null
        val current = manager.create(id, config)
        current.setCallback(Executors.newSingleThreadExecutor(), object : VirtualMachineCallback {
            override fun onPayloadStarted(vm: VirtualMachine) = Unit
            override fun onPayloadReady(vm: VirtualMachine) = Unit
            override fun onPayloadFinished(vm: VirtualMachine, exitCode: Int) = Unit
            override fun onError(vm: VirtualMachine, errorCode: Int, message: String) { error = message; log.add("error $errorCode: $message") }
            override fun onStopped(vm: VirtualMachine, reason: Int) { Log.i(TAG, "stopped, reason $reason"); log.add("stopped, reason $reason"); if (reason == VirtualMachineCallback.STOP_REASON_REBOOT && !stopRequested) restart = true; stopped.countDown() }
        })
        vm = current; val began = System.nanoTime()
        val tail = StringBuilder()
        try {
            current.run()
            input = current.consoleInput
            if (!install) applyForwards()
            if (!install) {
                val cmd = machine.preset?.let { "vessel-setup ${it.command}" } ?: machine.customPresetId?.let { CustomPresets.get(it)?.shellCommand() }
                if (cmd != null) prepare(current, cmd)
            }
            // Only our own Alpine image reports when it is ready.
            if (machine.source != Source.ALPINE) phaseState.value = Phase.Running
            thread { runCatching { current.logOutput.bufferedReader().forEachLine { log.add("vm: $it") } } }
            val reader = thread {
                runCatching {
                    val stream = current.consoleOutput; val buffer = ByteArray(1 shl 14)
                    while (true) {
                        val n = stream.read(buffer); if (n < 0) break
                        if (!install) terminal.feed(buffer.copyOf(n))
                        onOutput(buffer, n)
                        tail.append(String(buffer, 0, n, Charsets.ISO_8859_1)); if (tail.length > 8192) tail.delete(0, tail.length - 4096)
                        if (phaseState.value is Phase.Booting && Alpine.READY in tail) phaseState.value = Phase.Running
                    }
                }
            }
            if (install) check(stopped.await(3, TimeUnit.MINUTES)) { context.getString(R.string.error_install) } else stopped.await()
            reader.join(1000)
        } finally {
            forwarder.close(); input = null; vm = null; usageState.value = null; shellState.value.forEach { it.close() }
            runCatching { current.close() }; runCatching { manager.delete(id) }
        }
        val reason = log.finish(tail.toString())
        error?.let { if (!stopRequested) throw IllegalStateException(it) }
        // Shutting down from inside is fine. Stopping before the system was up is not.
        val early = if (machine.source == Source.ALPINE) phaseState.value is Phase.Booting else System.nanoTime() - began < 5_000_000_000
        if (!stopRequested && !restart && early) throw IllegalStateException(context.getString(R.string.error_stopped) + (reason?.let { "\n$it" } ?: ""))
        return tail.toString()
    }

    private companion object {
        const val TAG = "VesselVm"
        const val HELPER_PORT = 7000L
        const val SETUP_DONE = "@@VESSEL-SETUP-DONE@@"
        /** U-Boot from the phone's own virtualization module. It implements UEFI, so it can start ARM64 ISOs. */
        const val UEFI_FIRMWARE = "/apex/com.android.virt/etc/u-boot.bin"
        val LOCK = Any()
    }
}
