package it.mtreconsulting.vessel.vm

import java.io.EOFException
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.util.zip.Inflater

/** Unpacks qcow2 images, the format most distributions publish, into the raw disks crosvm needs. */
object Qcow2 {
    private const val OFFSET = 0x00fffffffffffe00L

    fun isQcow2(file: File) = file.length() > 104 && RandomAccessFile(file, "r").use { it.readInt() == 0x514649fb }

    /** Writes a sparse raw disk of at least [size] bytes. Calls [onProgress] with 0 to 1. */
    fun toRaw(source: File, target: File, size: Long = 0, onProgress: (Float) -> Unit = {}) = RandomAccessFile(source, "r").use { input ->
        RandomAccessFile(target, "rw").use { out ->
            fun read(at: Long, count: Int) = ByteBuffer.wrap(ByteArray(count).also { input.seek(at); input.readFully(it) })
            val h = read(0, 104)
            check(h.getInt(0) == 0x514649fb) { "Not a qcow2 image" }
            val version = h.getInt(4); val bits = h.getInt(20); val virtual = h.getLong(24)
            val features = if (version >= 3) h.getLong(72) else 0
            // Dirty and corrupt flags matter only when writing. Anything else (external data, zstd, extended entries) changes the layout.
            check(version in 2..3 && features and 0b11L.inv() == 0L && h.getLong(8) == 0L && h.getInt(32) == 0 && bits in 9..21) { "Unsupported qcow2 image" }
            val cluster = 1 shl bits; val perTable = cluster / 8
            out.setLength(0); out.setLength(maxOf(virtual, size))
            val l1 = read(h.getLong(40), h.getInt(36) * 8); val total = (virtual + cluster - 1) / cluster
            val inflater = Inflater(true); val plain = ByteArray(cluster); val packed = ByteArray(cluster * 2)
            try {
                for (i in 0 until h.getInt(36)) {
                    val table = l1.getLong(i * 8) and OFFSET; if (table == 0L) continue
                    val l2 = read(table, cluster)
                    for (j in 0 until perTable) {
                        val entry = l2.getLong(j * 8); val index = i.toLong() * perTable + j
                        if (index >= total) break
                        val count = minOf(cluster.toLong(), virtual - index * cluster).toInt()
                        if (entry and (1L shl 62) != 0L) {
                            // Compressed: offset in the low bits, then the number of extra 512-byte sectors.
                            val split = 62 - (bits - 8); val at = entry and ((1L shl split) - 1); val sectors = ((entry ushr split) and ((1L shl (bits - 8)) - 1)).toInt() + 1
                            val length = minOf(sectors * 512L - (at and 511), packed.size.toLong(), input.length() - at).toInt()
                            input.seek(at); input.readFully(packed, 0, length)
                            inflater.reset(); inflater.setInput(packed, 0, length)
                            var done = 0
                            while (done < cluster && !inflater.finished()) { val n = inflater.inflate(plain, done, cluster - done); if (n == 0) break; done += n }
                            if (done < count) throw EOFException("Damaged qcow2 image")
                        } else {
                            val at = entry and OFFSET; if (at == 0L || version >= 3 && entry and 1L != 0L) continue
                            plain.fill(0); input.seek(at); input.readFully(plain, 0, minOf(cluster.toLong(), input.length() - at).toInt())
                        }
                        if (!blank(plain, count)) { out.seek(index * cluster); out.write(plain, 0, count) }
                    }
                    onProgress((((i + 1L) * perTable).toFloat() / total).coerceAtMost(1f))
                }
            } finally { inflater.end() }
        }
    }
    private fun blank(b: ByteArray, count: Int): Boolean { for (i in 0 until count) if (b[i] != 0.toByte()) return false; return true }
}
