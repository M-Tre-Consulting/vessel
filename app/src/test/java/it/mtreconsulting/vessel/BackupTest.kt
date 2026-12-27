package it.mtreconsulting.vessel

import it.mtreconsulting.vessel.vm.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile

class BackupTest {
    @get:Rule val folder = TemporaryFolder()
    private val machine = Machine("a1", "Test", drives = listOf(Drive("disk.img", "System", sizeGib = 1)), installed = true)
    /** Mostly empty, with data at the start, across a block border and at the very end. */
    private fun disk() = folder.newFile().also { f -> RandomAccessFile(f, "rw").use { d ->
        d.setLength(3_000_001); listOf(0L, (1L shl 18) - 5, 3_000_001L - 7).forEach { at -> d.seek(at); d.write(ByteArray(7) { (it + 1).toByte() }) }
    } }
    private fun pack(m: Machine, files: Map<String, File>) = ByteArrayOutputStream().also { Backup.pack(m, files, it) }.toByteArray()

    @Test fun copyIsIdentical() { val from = disk(); val to = folder.newFile().apply { writeText("old") }; Backup.copy(from, to); assertArrayEquals(from.readBytes(), to.readBytes()) }
    @Test fun exportComesBack() {
        val disk = disk(); val out = folder.newFolder(); val packed = pack(machine, mapOf("disk.img" to disk))
        assertEquals(machine, Backup.unpack(packed.inputStream(), out)); assertArrayEquals(disk.readBytes(), File(out, "disk.img").readBytes()); assertTrue(packed.size < 10_000)
    }
    @Test fun cutOffExportIsRefused() { val packed = pack(machine, mapOf("disk.img" to disk())); listOf(3, 60, packed.size / 2, packed.size - 4).forEach { n -> assertThrows("$n bytes", IOException::class.java) { Backup.unpack(packed.copyOf(n).inputStream(), folder.newFolder()) } } }
    @Test fun damagedExportIsRefused() { val packed = pack(machine, mapOf("disk.img" to disk())); packed[packed.size - 7] = (packed[packed.size - 7] + 1).toByte(); assertThrows(IOException::class.java) { Backup.unpack(packed.inputStream(), folder.newFolder()) } }
    /** Somebody else's file must not write outside the new machine's folder, nor over its settings. */
    @Test fun foreignNamesAreRefused() = listOf("../evil", "/data/evil", "machine.json", "snapshots/1", "").forEach { name ->
        val out = folder.newFolder("${name.hashCode()}", "in")
        assertThrows(name, Backup.NotABackup::class.java) { Backup.unpack(pack(machine.copy(drives = listOf(Drive(name, "x"))), mapOf(name to disk())).inputStream(), out) }
        assertThrows(name, Backup.NotABackup::class.java) { Backup.unpack(pack(machine, mapOf(name to disk())).inputStream(), out) }
        assertEquals(0, out.list()!!.size); assertEquals(1, out.parentFile!!.list()!!.size)
    }
    @Test fun otherFilesAreRefused() = assertThrows(Backup.NotABackup::class.java) { Backup.unpack("not a machine at all".byteInputStream(), folder.newFolder()) }.let { }

    @Test fun usage() {
        val first = Usage.parse("100 1000 512 2048 10 40 10.0.0.2\n", null)!!; assertEquals(.1f, first.cpu, .001f); assertEquals("10.0.0.2", first.address)
        val next = Usage.parse("150 1100 512 2048 10 40 -", first)!!; assertEquals(.5f, next.cpu, .001f); assertNull(next.address)
        assertNull(Usage.parse("", null)); assertNull(Usage.parse("a b c d e f g", null))
    }
}
