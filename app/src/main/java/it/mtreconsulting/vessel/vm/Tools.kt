package it.mtreconsulting.vessel.vm

import android.content.Context
import java.io.FileNotFoundException
import java.util.zip.ZipFile

/** Vessel's own programs inside the machines it sets up. They are put there at every start, so older machines get them too. */
object Tools {
    private const val HELPER = "vesseld"
    /** Where a file of assets/guest belongs. Everything else is a program. */
    private val PLACES = mapOf(
        "vesseld.service" to "etc/systemd/system/vesseld.service", "vessel-desktop.service" to "etc/systemd/system/vessel-desktop.service",
        "vesseld.init" to "etc/init.d/vesseld", "vessel-desktop.init" to "etc/init.d/vessel-desktop",
    )
    private val COMMON = listOf("vessel-audio", "vessel-sound").map { "common/$it" }
    private val SHARED = listOf("vessel-ssh", "vessel-install", "vessel-desktop", "vessel-session", "vessel-setup")

    /** Files by path, with whether they can be run. [read] returns a file of assets/guest, or the helper itself. */
    private fun files(names: List<String>, bin: String, read: (String) -> ByteArray) = names.associate { name ->
        val short = name.substringAfter('/'); (PLACES[short] ?: "$bin/$short") to (read(name) to !name.endsWith(".service"))
    }

    /** For systems with systemd and cloud-init, which unpacks this from the settings CD. */
    fun archive(read: (String) -> ByteArray): ByteArray = TarGz().apply {
        files(COMMON + HELPER + (SHARED + "vesseld.service" + "vessel-desktop.service").map { "systemd/$it" }, "usr/local/bin", read)
            .forEach { (path, file) -> file(path, file.first, if (file.second) EXECUTABLE else READABLE) }
    }.build()

    /** For Alpine: added to its initramfs, which copies them to the disk. */
    fun initramfs(read: (String) -> ByteArray, sshKey: String = ""): ByteArray = Cpio().apply {
        listOf("init", "copy").forEach { file("vessel/$it", read("alpine/$it"), EXECUTABLE) }
        files(COMMON + HELPER + (SHARED + "vesseld.init" + "vessel-desktop.init").map { "alpine/$it" }, "usr/bin", read).forEach { (path, file) -> file("vessel/root/$path", file.first, EXECUTABLE) }
        SshKey.normalize(sshKey).takeIf { it.isNotEmpty() }?.let { file("vessel/ssh_key", "$it\n".toByteArray(), READABLE) }
    }.build()

    /** The helper is built with the app and lies next to its libraries, although it runs in the machines. */
    fun reader(context: Context): (String) -> ByteArray = { name ->
        if (name != HELPER) context.assets.open("guest/$name").use { it.readBytes() }
        else ZipFile(context.applicationInfo.sourceDir).use { apk -> apk.getInputStream(apk.getEntry("lib/arm64-v8a/lib$HELPER.so") ?: throw FileNotFoundException(HELPER)).readBytes() }
    }
    private const val EXECUTABLE = 0b111_101_101; private const val READABLE = 0b110_100_100
}
