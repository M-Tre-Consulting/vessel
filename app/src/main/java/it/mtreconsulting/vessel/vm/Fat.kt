package it.mtreconsulting.vessel.vm

import java.io.Closeable
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** The EFI partition of a raw disk image. Understands GPT and MBR disks and FAT12, FAT16 and FAT32, with short file names only. */
class Fat private constructor(private val raf: RandomAccessFile, private val start: Long) : Closeable {
    class Entry(val name: String, val directory: Boolean, val cluster: Int, val size: Long)

    private val boot = bytes(start, 512)
    private val sector = u16(boot, 11); private val perCluster = u8(boot, 13); private val reserved = u16(boot, 14); private val copies = u8(boot, 16)
    private val rootEntries = u16(boot, 17)
    private val total = u16(boot, 19).toLong().takeIf { it != 0L } ?: u32(boot, 32)
    private val fatSectors = u16(boot, 22).toLong().takeIf { it != 0L } ?: u32(boot, 36)
    private val rootStart = reserved + copies * fatSectors
    private val dataStart = rootStart + (rootEntries * 32 + sector - 1) / sector
    private val clusters = ((total - dataStart) / perCluster).toInt()
    private val bits = if (clusters < 4085) 12 else if (clusters < 65525) 16 else 32
    private val end = when (bits) { 12 -> 0xff8; 16 -> 0xfff8; else -> 0x0ffffff8 }
    private val clusterSize = sector * perCluster
    /** 0 stands for the fixed root directory of FAT12 and FAT16. */
    private val root = if (bits == 32) u32(boot, 44).toInt() else 0

    fun list(directory: Entry? = null): List<Entry> {
        val result = mutableListOf<Entry>()
        for (at in slots(directory?.cluster ?: root)) {
            val e = bytes(at, 32); val first = u8(e, 0)
            if (first == 0) break
            val attributes = u8(e, 11)
            if (first == 0xe5 || attributes and 0x08 != 0) continue
            val base = String(e, 0, 8, Charsets.ISO_8859_1).trimEnd(); val extension = String(e, 8, 3, Charsets.ISO_8859_1).trimEnd()
            result += Entry(if (extension.isEmpty()) base else "$base.$extension", attributes and 0x10 != 0, (u16(e, 20) shl 16) or u16(e, 26), u32(e, 28))
        }
        return result
    }
    fun find(directory: Entry?, name: String) = list(directory).find { it.name.equals(name, true) }

    fun read(file: Entry): ByteArray {
        val out = ByteArray(file.size.toInt()); var done = 0
        for (c in chain(file.cluster)) { val n = minOf(clusterSize, out.size - done); if (n <= 0) break; bytes(position(c), n).copyInto(out, done); done += n }
        check(done == out.size) { "Damaged file" }
        return out
    }

    fun makeDirectory(parent: Entry, name: String): Entry {
        val cluster = store(ByteArray(clusterSize).also { record(".", true, 0, 0).copyInto(it, 0); record("..", true, if (parent.cluster == root) 0 else parent.cluster, 0).copyInto(it, 32) })
        // The entry for the directory itself needs the cluster it ended up in.
        raf.seek(position(cluster)); raf.write(record(".", true, cluster, 0))
        add(parent, record(name, true, cluster, 0))
        return Entry(name, true, cluster, 0)
    }
    fun write(parent: Entry, name: String, data: ByteArray) = add(parent, record(name, false, store(data), data.size))

    private fun add(parent: Entry, record: ByteArray) {
        val at = slots(parent.cluster).firstOrNull { u8(bytes(it, 1), 0).let { b -> b == 0 || b == 0xe5 } } ?: error("Directory is full")
        raf.seek(at); raf.write(record)
    }
    private fun record(name: String, directory: Boolean, cluster: Int, size: Int): ByteArray {
        val dots = name.all { it == '.' }
        val short = if (dots) name.padEnd(11) else name.substringBeforeLast('.').padEnd(8) + name.substringAfterLast('.', "").padEnd(3)
        return ByteBuffer.allocate(32).order(ByteOrder.LITTLE_ENDIAN).put(short.uppercase().toByteArray()).put(if (directory) 0x10 else 0x20)
            .putShort(16, DATE).putShort(18, DATE).putShort(24, DATE).putShort(20, (cluster ushr 16).toShort()).putShort(26, cluster.toShort()).putInt(28, size).array()
    }
    /** Writes [data] to free clusters and returns the first one. Nothing points to them yet, so a failure on the way does no harm. */
    private fun store(data: ByteArray): Int {
        val count = maxOf(1, (data.size + clusterSize - 1) / clusterSize)
        val free = (2 until clusters + 2).asSequence().filter { next(it) == 0 }.take(count).toList()
        check(free.size == count) { "EFI partition is full" }
        free.forEachIndexed { i, c -> raf.seek(position(c)); raf.write(data.copyOfRange(i * clusterSize, minOf(data.size, (i + 1) * clusterSize)).copyOf(clusterSize)) }
        free.forEachIndexed { i, c -> link(c, free.getOrElse(i + 1) { end or 7 }) }
        return free[0]
    }

    /** Where each 32-byte entry of a directory is. */
    private fun slots(cluster: Int): Sequence<Long> =
        if (cluster == 0 && bits != 32) (0 until rootEntries).asSequence().map { start + rootStart * sector + it * 32L }
        else chain(if (cluster == 0) root else cluster).flatMap { c -> (0 until clusterSize / 32).asSequence().map { position(c) + it * 32L } }
    private fun chain(first: Int) = generateSequence(first) { next(it) }.takeWhile { it in 2 until minOf(end, clusters + 2) }.take(clusters)
    private fun position(cluster: Int) = start + (dataStart + (cluster - 2L) * perCluster) * sector

    private fun next(cluster: Int): Int = when (bits) {
        32 -> (u32(bytes(fat(cluster * 4L), 4), 0) and 0x0fffffff).toInt()
        16 -> u16(bytes(fat(cluster * 2L), 2), 0)
        else -> u16(bytes(fat(cluster * 3L / 2), 2), 0).let { if (cluster % 2 == 0) it and 0xfff else it shr 4 }
    }
    private fun link(cluster: Int, to: Int) = repeat(copies) { copy ->
        val shift = copy * fatSectors * sector
        when (bits) {
            32 -> put(fat(cluster * 4L) + shift, to, 4)
            16 -> put(fat(cluster * 2L) + shift, to, 2)
            else -> { val at = fat(cluster * 3L / 2) + shift; val old = u16(bytes(at, 2), 0); put(at, if (cluster % 2 == 0) (old and 0xf000) or (to and 0xfff) else (old and 0xf) or (to and 0xfff shl 4), 2) }
        }
    }
    private fun fat(offset: Long) = start + reserved * sector + offset
    private fun put(at: Long, value: Int, size: Int) { raf.seek(at); raf.write(ByteArray(size) { (value ushr (8 * it)).toByte() }) }
    private fun bytes(at: Long, size: Int) = read(raf, at, size)
    override fun close() = raf.close()

    companion object {
        private const val DATE: Short = 0x5c21
        /** C12A7328-F81F-11D2-BA4B-00A0C93EC93B, the way GPT stores it. */
        private val EFI = byteArrayOf(0x28, 0x73, 0x2a, 0xc1.toByte(), 0x1f, 0xf8.toByte(), 0xd2.toByte(), 0x11, 0xba.toByte(), 0x4b, 0x00, 0xa0.toByte(), 0xc9.toByte(), 0x3e, 0xc9.toByte(), 0x3b)

        /** Opens the EFI partition, or returns null if the disk has none that is formatted. */
        fun open(disk: File, writable: Boolean = false): Fat? {
            val raf = RandomAccessFile(disk, if (writable) "rw" else "r")
            return runCatching { partition(raf)?.takeIf { at -> bytesAreFat(read(raf, at, 512)) }?.let { Fat(raf, it) } }.getOrNull().also { if (it == null) raf.close() }
        }
        private fun bytesAreFat(b: ByteArray) = u16(b, 510) == 0xaa55 && u16(b, 11) in listOf(512, 1024, 2048, 4096) && u8(b, 13).let { it > 0 && it and (it - 1) == 0 } && u8(b, 16) in 1..2 && u16(b, 14) > 0
        private fun partition(raf: RandomAccessFile): Long? {
            val mbr = read(raf, 0, 512); if (u16(mbr, 510) != 0xaa55) return null
            val header = read(raf, 512, 512)
            if (String(header, 0, 8, Charsets.ISO_8859_1) == "EFI PART") {
                val table = u32(header, 72) * 512; val count = u32(header, 80).toInt().coerceAtMost(256); val size = u32(header, 84).toInt()
                for (i in 0 until count) { val e = read(raf, table + i.toLong() * size, 48); if (e.copyOf(16).contentEquals(EFI)) return (u32(e, 32) or (u32(e, 36) shl 32)) * 512 }
                return null
            }
            return (0 until 4).firstOrNull { u8(mbr, 446 + it * 16 + 4) == 0xef }?.let { u32(mbr, 446 + it * 16 + 8) * 512 }
        }
        private fun read(raf: RandomAccessFile, at: Long, size: Int) = ByteArray(size).also { raf.seek(at); raf.readFully(it) }
        private fun u8(b: ByteArray, at: Int) = b[at].toInt() and 0xff
        private fun u16(b: ByteArray, at: Int) = u8(b, at) or (u8(b, at + 1) shl 8)
        private fun u32(b: ByteArray, at: Int) = u16(b, at).toLong() or (u16(b, at + 2).toLong() shl 16)
    }
}
