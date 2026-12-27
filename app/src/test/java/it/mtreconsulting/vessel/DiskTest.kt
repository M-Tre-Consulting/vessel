package it.mtreconsulting.vessel

import it.mtreconsulting.vessel.vm.Boot
import it.mtreconsulting.vessel.vm.Distro
import it.mtreconsulting.vessel.vm.Drive
import it.mtreconsulting.vessel.vm.Fat
import it.mtreconsulting.vessel.vm.Qcow2
import it.mtreconsulting.vessel.vm.Alpine
import it.mtreconsulting.vessel.vm.Cpio
import it.mtreconsulting.vessel.vm.Tools
import it.mtreconsulting.vessel.vm.VncGuide
import it.mtreconsulting.vessel.vm.isoImage
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

class DiskTest {
    @get:Rule val folder = TemporaryFolder()
    private val disk = Drive("disk.img", "System", sizeGib = 16)
    private val iso = Drive("media0", "debian.iso", readOnly = true)
    private fun files(vararg f: Pair<Drive, File>) = { d: Drive -> f.toMap().getValue(d) }

    /** An MBR disk with one formatted EFI partition, as an installer leaves it. */
    private fun efiDisk(bits: Int, vararg paths: String): File {
        val file = folder.newFile(); val start = 2048L; val cluster = 1; val sectors = when (bits) { 12 -> 4000; 16 -> 20_000; else -> 80_000 }
        val fat = when (bits) { 12 -> 12; 16 -> 80; else -> 640 }
        RandomAccessFile(file, "rw").use { r ->
            r.setLength((start + sectors) * 512)
            r.seek(446 + 4); r.write(0xef); r.seek(446 + 8); r.writeInt(Integer.reverseBytes(start.toInt())); r.seek(510); r.write(byteArrayOf(0x55, 0xaa.toByte()))
            val b = ByteBuffer.allocate(512).order(ByteOrder.LITTLE_ENDIAN)
            b.putShort(11, 512).put(13, cluster.toByte()).putShort(14, 32).put(16, 2).putShort(17, if (bits == 32) 0 else 512).putInt(32, sectors).putShort(510, 0xaa55.toShort())
            if (bits == 32) b.putInt(36, fat).putInt(44, 2) else b.putShort(22, fat.toShort())
            r.seek(start * 512); r.write(b.array())
            repeat(2) { r.seek((start + 32 + it * fat) * 512); r.writeInt(-1); if (bits == 32) { r.writeInt(-1); r.writeInt(Integer.reverseBytes(0x0fffffff)) } }
        }
        Fat.open(file, true)!!.use { f ->
            val root = Fat.Entry("", true, if (bits == 32) 2 else 0, 0)
            paths.forEach { path ->
                val parts = path.split("/"); var at = root
                parts.dropLast(1).forEach { p -> at = f.find(at, p) ?: f.makeDirectory(at, p) }
                f.write(at, parts.last(), CONTENT)
            }
        }
        return file
    }

    /** Version 0.1.0 put the new, empty disk first, and Android's U-Boot then never saw the ISO. */
    @Test fun emptyDiskDoesNotHideTheIso() {
        val blank = folder.newFile().also { f -> RandomAccessFile(f, "rw").use { it.setLength(1 shl 20) } }; val media = folder.newFile().apply { writeText("iso") }
        assertEquals(listOf(iso, disk), Boot.order(listOf(disk, iso), files(disk to blank, iso to media)))
        assertEquals(listOf(iso, disk), Boot.order(listOf(iso, disk), files(disk to blank, iso to media)))
    }
    @Test fun installedDiskFollowsTheChosenOrder() {
        val installed = efiDisk(32, "EFI/debian/GRUBAA64.EFI"); val media = folder.newFile().apply { writeText("iso") }; val at = files(disk to installed, iso to media)
        assertEquals(listOf(disk, iso), Boot.order(listOf(disk, iso), at)); assertEquals(listOf(iso, disk), Boot.order(listOf(iso, disk), at))
    }
    @Test fun formattedButEmptyPartitionIsSkipped() = assertFalse(Boot.startable(disk, efiDisk(16)))
    @Test fun missingBootLoaderIsCopied() = listOf(12, 16, 32).forEach { bits ->
        val file = efiDisk(bits, "EFI/debian/GRUBAA64.EFI")
        assertTrue("FAT$bits", Boot.repair(file)); assertFalse(Boot.repair(file))
        Fat.open(file)!!.use { f -> assertArrayEquals("FAT$bits", CONTENT, f.read(f.find(f.find(f.find(null, "EFI"), "BOOT"), "BOOTAA64.EFI")!!)) }
    }
    @Test fun existingBootLoaderStays() = assertFalse(Boot.repair(efiDisk(32, "EFI/BOOT/BOOTAA64.EFI", "EFI/debian/GRUBAA64.EFI")))

    @Test fun checksums() {
        val hash = "ab".repeat(32)
        assertEquals(hash, Distro.UBUNTU.checksum("00 *other.img\n$hash *ubuntu-26.04-server-cloudimg-arm64.img"))
        assertEquals(hash, Distro.FEDORA.checksum("# Fedora-Cloud-Base-Generic-45-1.4.aarch64.qcow2: 5 bytes\nSHA256 (Fedora-Cloud-Base-Generic-45-1.4.aarch64.qcow2) = $hash"))
        assertNull(Distro.DEBIAN.checksum("$hash  debian-13-generic-arm64.qcow2.old"))
    }
    @Test fun isoHasItsLabel() = assertEquals("cidata", String(isoImage("cidata", mapOf("a" to "b".toByteArray())), 16 * 2048 + 40, 32).trim())

    /** For the PC test bench: VESSEL_BENCH names a folder with images to convert, repair or write seeds for. */
    @Test fun bench() {
        val dir = System.getenv("VESSEL_BENCH")?.let(::File); assumeTrue(dir != null)
        File(dir, "tools.cpio").writeBytes(Tools.initramfs(::tool)); File(dir, "installer.cpio").writeBytes(Cpio().file("vessel.apkovl.tar.gz", Alpine.overlay()).build())
        File(dir, "params").writeText("${Alpine.INSTALL_PARAMS}\n${Alpine.RUN_PARAMS}\n")
        VncGuide.entries.forEach { File(dir, "vnc-${it.name.lowercase()}.txt").writeText("${it.install}\n${VncGuide.PASSWORD}\n${VncGuide.START}\n") }
        Distro.entries.forEach { d ->
            File(dir, "${d.name.lowercase()}-seed.iso").writeBytes(d.seed("vessel", System.currentTimeMillis() / 1000, Tools.archive(::tool)))
            val image = File(dir, "${d.name.lowercase()}.qcow2"); val raw = File(dir, "${d.name.lowercase()}.raw")
            if (image.exists() && !raw.exists()) Qcow2.toRaw(image, raw, 8L shl 30)
            if (raw.exists()) assertTrue(d.name, Boot.startable(disk, raw))
        }
        File(dir, "repair.raw").takeIf { it.exists() }?.let { assertTrue(Boot.repair(it)) }
    }
    /** The helper itself is only in the finished app, so the bench says where it is. */
    private fun tool(name: String) = if (name == "vesseld") System.getenv("VESSEL_HELPER")?.let { File(it).readBytes() } ?: byteArrayOf(1) else File("src/main/assets/guest/$name").readBytes()
    @Test fun toolsAreComplete() { assertTrue(Tools.archive(::tool).isNotEmpty()); assertTrue(Tools.initramfs(::tool).isNotEmpty()) }

    private companion object { val CONTENT = ByteArray(70_001) { (it * 31).toByte() } }
}
