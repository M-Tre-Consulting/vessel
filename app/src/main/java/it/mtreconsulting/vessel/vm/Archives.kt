package it.mtreconsulting.vessel.vm

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/** Builds a .tar.gz in memory. Parent directories are added automatically. */
class TarGz {
    private val out = ByteArrayOutputStream()
    private val dirs = mutableSetOf<String>()

    fun file(path: String, content: String, mode: Int = 0b110_100_100) = file(path, content.toByteArray(), mode)
    fun file(path: String, b: ByteArray, mode: Int) = apply {
        parents(path); header(path, mode, b.size, '0', ""); out.write(b); pad(b.size)
    }
    fun link(path: String, target: String) = apply { parents(path); header(path, 0b111_111_111, 0, '2', target) }

    fun build(): ByteArray {
        out.write(ByteArray(1024))
        return ByteArrayOutputStream().also { z -> GZIPOutputStream(z).use { out.writeTo(it) } }.toByteArray()
    }

    private fun parents(path: String) {
        var i = path.indexOf('/')
        while (i > 0) { val d = path.substring(0, i + 1); if (dirs.add(d)) header(d, 0b111_101_101, 0, '5', ""); i = path.indexOf('/', i + 1) }
    }
    private fun pad(size: Int) { val r = size % 512; if (r != 0) out.write(ByteArray(512 - r)) }
    private fun header(name: String, mode: Int, size: Int, type: Char, target: String) {
        val h = ByteArray(512)
        fun put(at: Int, s: String) = s.toByteArray().copyInto(h, at)
        fun octal(at: Int, len: Int, v: Int) = put(at, v.toString(8).padStart(len - 1, '0'))
        put(0, name); octal(100, 8, mode); octal(108, 8, 0); octal(116, 8, 0); octal(124, 12, size); octal(136, 12, 0)
        put(148, "        "); h[156] = type.code.toByte(); put(157, target); put(257, "ustar\u000000")
        octal(148, 7, h.sumOf { it.toInt() and 0xff }); h[154] = 0; h[155] = ' '.code.toByte()
        out.write(h)
    }
}

/** Builds a "newc" cpio. The kernel unpacks archives appended to an initramfs in order. */
class Cpio {
    private val out = ByteArrayOutputStream()
    private val dirs = mutableSetOf<String>()
    private var inode = 1

    fun file(path: String, data: ByteArray, mode: Int = 0b110_100_100) = apply {
        var i = path.indexOf('/')
        while (i > 0) { val d = path.substring(0, i); if (dirs.add(d)) entry(d, ByteArray(0), 0x4000 or 0b111_101_101); i = path.indexOf('/', i + 1) }
        entry(path, data, 0x8000 or mode)
    }
    fun build(): ByteArray { entry("TRAILER!!!", ByteArray(0), 0); return out.toByteArray() }

    private fun pad() { while (out.size() % 4 != 0) out.write(0) }
    private fun entry(n: String, d: ByteArray, mode: Int) {
        val fields = listOf(inode++, mode, 0, 0, 1, 0, d.size, 0, 0, 0, 0, n.length + 1, 0)
        out.write(("070701" + fields.joinToString("") { "%08x".format(it) } + n).toByteArray()); out.write(0); pad(); out.write(d); pad()
    }
}

/** Minimal ISO 9660 reader: finds a file in a top-level directory by name prefix. */
class Iso(file: File) : AutoCloseable {
    private val raf = RandomAccessFile(file, "r")
    private class Entry(val name: String, val sector: Int, val size: Int)

    fun read(dir: String, prefix: String): ByteArray {
        val pvd = bytes(16L * 2048, 2048)
        val root = Entry("", le(pvd, 156 + 2), le(pvd, 156 + 10))
        val folder = list(root).first { it.name.equals(dir, true) }
        val file = list(folder).first { it.name.startsWith(prefix, true) }
        return bytes(file.sector * 2048L, file.size)
    }
    private fun list(d: Entry): List<Entry> {
        val b = bytes(d.sector * 2048L, d.size); val result = mutableListOf<Entry>(); var i = 0
        while (i < b.size) {
            val len = b[i].toInt() and 0xff
            if (len == 0) { i = (i / 2048 + 1) * 2048; continue }
            val nameLen = b[i + 32].toInt() and 0xff
            result += Entry(String(b, i + 33, nameLen).substringBefore(';').trimEnd('.'), le(b, i + 2), le(b, i + 10)); i += len
        }
        return result
    }
    private fun bytes(at: Long, size: Int) = ByteArray(size).also { raf.seek(at); raf.readFully(it) }
    private fun le(b: ByteArray, at: Int) = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN).getInt(at)
    override fun close() = raf.close()
}

/** crosvm wants a raw arm64 Image, while distros ship an EFI "zboot" wrapper around a gzip payload. */
fun unwrapKernel(b: ByteArray): InputStream {
    val h = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN)
    return when {
        String(b, 4, 4) == "zimg" -> {
            check(String(b, 24, 4) == "gzip") { "Unsupported kernel compression" }
            GZIPInputStream(b.inputStream(h.getInt(8), h.getInt(12)))
        }
        b[0] == 0x1f.toByte() && b[1] == 0x8b.toByte() -> GZIPInputStream(b.inputStream())
        else -> b.inputStream()
    }
}
