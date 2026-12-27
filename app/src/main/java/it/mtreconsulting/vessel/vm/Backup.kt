package it.mtreconsulting.vessel.vm

import android.system.ErrnoException
import android.system.Os
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileDescriptor
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/** Copies disks without the space they do not use, and packs whole machines into one file. */
object Backup {
    private const val MAGIC = "VESSEL1\n"
    private const val BLOCK = 1 shl 18
    private const val LARGEST = 1L shl 42
    private const val SEEK_DATA = 3; private const val SEEK_HOLE = 4
    class NotABackup : IOException()

    /** Bytes that [file] really takes on the phone. */
    fun used(file: File): Long = try { Os.stat(file.path).st_blocks * 512 } catch (_: ErrnoException) { 0 } catch (_: RuntimeException) { file.length() }

    /** Calls [block] with every part of the file that is not empty. */
    private inline fun parts(file: RandomAccessFile, block: (Long, ByteArray, Int) -> Unit) {
        val size = file.length(); val buffer = ByteArray(BLOCK); var at = 0L
        while (at < size) {
            val data = seek(file.fd, at, SEEK_DATA) ?: at
            if (data < 0) return
            val end = seek(file.fd, data, SEEK_HOLE)?.takeIf { it > data } ?: size
            at = data
            while (at < end) {
                val n = minOf(BLOCK.toLong(), end - at).toInt(); file.seek(at); file.readFully(buffer, 0, n)
                if (!blank(buffer, n)) block(at, buffer, n)
                at += n
            }
        }
    }
    /** Null if the file system cannot tell, -1 if there is nothing more. */
    private fun seek(fd: FileDescriptor, at: Long, whence: Int): Long? = try { Os.lseek(fd, at, whence) } catch (e: ErrnoException) { if (e.errno == android.system.OsConstants.ENXIO) -1 else null } catch (_: RuntimeException) { null }
    private fun blank(b: ByteArray, count: Int): Boolean { for (i in 0 until count) if (b[i] != 0.toByte()) return false; return true }

    /** [onBytes] gets the number of bytes since the last call, and may throw to stop. */
    fun copy(from: File, to: File, onBytes: (Int) -> Unit = {}) = RandomAccessFile(from, "r").use { source ->
        RandomAccessFile(to, "rw").use { target ->
            target.setLength(0); target.setLength(source.length())
            parts(source) { at, data, n -> target.seek(at); target.write(data, 0, n); onBytes(n) }
            target.fd.sync()
        }
    }

    /** Writes [machine] with its [files], by name. */
    fun pack(machine: Machine, files: Map<String, File>, to: OutputStream, onBytes: (Int) -> Unit = {}) {
        to.write(MAGIC.toByteArray())
        val out = DataOutputStream(object : GZIPOutputStream(to, 1 shl 16) { init { def.setLevel(1) } }.buffered(1 shl 16))
        out.writeUTF(machine.toJson().toString()); out.writeInt(files.size)
        files.forEach { (name, file) ->
            RandomAccessFile(file, "r").use { source ->
                out.writeUTF(name); out.writeLong(source.length())
                parts(source) { at, data, n -> out.writeLong(at); out.writeInt(n); out.write(data, 0, n); onBytes(n) }
                out.writeLong(-1)
            }
        }
        // Also ends the compressed data, so that a cut off file is noticed.
        out.close()
    }

    /** Unpacks into [folder] and returns the machine as it was. The file may come from anyone, so nothing in it is trusted. */
    fun unpack(from: InputStream, folder: File): Machine {
        val magic = ByteArray(MAGIC.length); DataInputStream(from).let { try { it.readFully(magic) } catch (_: IOException) { throw NotABackup() } }
        if (!magic.contentEquals(MAGIC.toByteArray())) throw NotABackup()
        val input = DataInputStream(GZIPInputStream(from, 1 shl 16).buffered(1 shl 16))
        val machine = try { Machine.fromJson(org.json.JSONObject(input.readUTF())) } catch (_: org.json.JSONException) { throw NotABackup() } catch (_: IllegalArgumentException) { throw NotABackup() }
        val names = names(machine); if (names.any { !NAME.matches(it) } || names.toSet().size != names.size) throw NotABackup()
        val buffer = ByteArray(BLOCK)
        repeat(input.readInt().also { if (it !in 0..names.size) throw NotABackup() }) {
            val name = input.readUTF(); val size = input.readLong()
            if (name !in names || size !in 0..LARGEST) throw NotABackup()
            RandomAccessFile(File(folder, name), "rw").use { target ->
                target.setLength(0); target.setLength(size)
                while (true) {
                    val at = input.readLong(); if (at == -1L) break
                    val n = input.readInt(); if (at < 0 || n !in 1..BLOCK || at > size - n) throw NotABackup()
                    input.readFully(buffer, 0, n); target.seek(at); target.write(buffer, 0, n)
                }
            }
        }
        // Reads up to the end, where the checksum is.
        if (input.read() != -1) throw NotABackup()
        if (names.any { it != "initrd" && !File(folder, it).exists() } && (machine.installed || machine.distro == null)) throw NotABackup()
        return machine
    }
    /** Names of all files that belong to a machine, apart from snapshots. */
    fun names(machine: Machine) = machine.drives.map { it.file } + if (machine.source == Source.KERNEL) listOf("kernel", "initrd") else emptyList()
    private val NAME = Regex("(media\\d{1,3}|disk\\.img|kernel|initrd)")
}
