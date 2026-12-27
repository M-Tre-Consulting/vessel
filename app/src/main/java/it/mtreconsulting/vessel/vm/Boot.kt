package it.mtreconsulting.vessel.vm

import java.io.File

/**
 * Decides which drive a UEFI machine starts from.
 *
 * Android's U-Boot always starts the first drive and hides the second one from its boot menu. If the first has no system, it
 * gives up and looks for Android partitions such as init_boot_a. So the drive to start has to be known beforehand and come first.
 */
object Boot {
    private const val FALLBACK = "BOOTAA64.EFI"

    /** The drives as the machine gets them: first the one it starts from, which is the first in the user's order that has a system. */
    fun order(drives: List<Drive>, file: (Drive) -> File): List<Drive> {
        val first = drives.firstOrNull { startable(it, file(it)) } ?: drives.firstOrNull { it.readOnly } ?: return drives
        // Hidden from U-Boot, so preferably something that can never be started.
        return listOf(first) + (drives - first).sortedBy { !it.readOnly }
    }

    /** ISOs are taken at their word. A disk needs an EFI partition with a boot loader for ARM64. */
    fun startable(drive: Drive, file: File) = if (drive.readOnly) file.length() > 0 else Fat.open(file)?.use { fat -> runCatching { loader(fat) != null }.getOrDefault(false) } ?: false

    /**
     * Installers register their boot loader in the firmware's variables, but ours forgets them when the machine stops. Without them
     * only the standard file name is tried, so copy the loader there if the installer did not. Returns whether it changed the disk.
     */
    fun repair(disk: File): Boolean = Fat.open(disk, writable = true)?.use { fat ->
        val efi = fat.find(null, "EFI") ?: return false
        val folder = fat.find(efi, "BOOT")
        if (folder != null && fat.find(folder, FALLBACK) != null) return false
        val data = fat.read(loader(fat) ?: return false)
        fat.write(folder ?: fat.makeDirectory(efi, "BOOT"), FALLBACK, data)
        true
    } ?: false

    private fun loader(fat: Fat): Fat.Entry? {
        val efi = fat.find(null, "EFI")?.takeIf { it.directory } ?: return null
        val folders = fat.list(efi).filter { it.directory && !it.name.startsWith(".") }
        folders.find { it.name.equals("BOOT", true) }?.let { boot -> fat.find(boot, FALLBACK)?.let { return it } }
        return folders.firstNotNullOfOrNull { fat.find(it, "GRUBAA64.EFI") }
    }
}
