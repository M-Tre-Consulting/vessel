package it.mtreconsulting.vessel.vm

import android.content.Context
import android.util.AtomicFile
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import java.io.File
import java.io.RandomAccessFile

/** Each machine is a directory: machine.json plus its drives (new disks are sparse files). */
class MachineStore(context: Context) {
    private val root = File(context.filesDir, "machines").apply { mkdirs() }
    private val state = MutableStateFlow(load())
    val machines = state.asStateFlow()

    fun dir(id: String) = File(root, id)
    fun file(id: String, name: String) = File(dir(id), name)
    fun get(id: String) = state.value.find { it.id == id }

    @Synchronized fun save(machine: Machine) {
        // Files of removed drives. A running machine keeps its open file until it stops.
        get(machine.id)?.let { old -> (old.drives - machine.drives.toSet()).filter { d -> machine.drives.none { it.file == d.file } }.forEach { file(machine.id, it.file).delete() } }
        dir(machine.id).mkdirs()
        val file = AtomicFile(File(dir(machine.id), "machine.json"))
        val out = file.startWrite()
        try { out.write(machine.toJson().toString().toByteArray()); file.finishWrite(out) }
        catch (e: Exception) { file.failWrite(out); throw e }
        // A distribution brings its own disk when it is installed.
        if (machine.distro == null || machine.installed) machine.drives.filter { !it.readOnly && it.sizeGib > 0 }.forEach { drive ->
            val disk = file(machine.id, drive.file)
            if (!disk.exists()) RandomAccessFile(disk, "rw").use { it.setLength(drive.sizeGib.toLong() shl 30) }
        }
        state.value = state.value.filter { it.id != machine.id }.plus(machine).sortedBy { it.name.lowercase() }
    }

    /** A copy of the writable disks. [id] is the time it was made. */
    data class Snapshot(val id: Long, val size: Long, val name: String = "")
    private fun snapshots(id: String) = File(dir(id), "snapshots")
    fun listSnapshots(id: String): List<Snapshot> = snapshots(id).listFiles().orEmpty().mapNotNull { f ->
        f.name.toLongOrNull()?.let { time ->
            val label = File(f, LABEL).takeIf { it.exists() }?.runCatching { readText().trim() }?.getOrDefault("").orEmpty()
            Snapshot(time, f.listFiles().orEmpty().filter { it.name != LABEL }.sumOf(Backup::used), label)
        }
    }.sortedByDescending { it.id }
    fun deleteSnapshot(id: String, snapshot: Long) { File(snapshots(id), "$snapshot").deleteRecursively() }
    private fun disks(machine: Machine) = machine.drives.filter { !it.readOnly }.map { it.file }

    /** Copies files one after the other. [onProgress] gets 0 to 1 and may throw to stop. */
    private fun copyAll(files: List<Pair<File, File>>, onProgress: (Float) -> Unit) {
        val total = files.sumOf { Backup.used(it.first) }; if (total > root.usableSpace) throw NoSpace()
        var done = 0L; files.forEach { (from, to) -> Backup.copy(from, to) { n -> done += n; onProgress((done.toFloat() / total.coerceAtLeast(1)).coerceAtMost(1f)) } }
    }
    class NoSpace : java.io.IOException()

    fun takeSnapshot(id: String, name: String = "", onProgress: (Float) -> Unit) {
        val target = File(snapshots(id), "${System.currentTimeMillis()}"); val part = File(target.path + PART)
        try {
            part.mkdirs(); copyAll(disks(get(id)!!).map { file(id, it) to File(part, it) }.filter { it.first.exists() }, onProgress)
            name.trim().take(60).takeIf { it.isNotEmpty() }?.let { File(part, LABEL).writeText(it) }
            if (!part.renameTo(target)) throw java.io.IOException(target.name)
        }
        finally { part.deleteRecursively() }
    }
    /** The disks are replaced only once all copies are complete. */
    fun restoreSnapshot(id: String, snapshot: Long, onProgress: (Float) -> Unit) {
        val copies = disks(get(id)!!).map { File(File(snapshots(id), "$snapshot"), it) to file(id, it + PART) }.filter { it.first.exists() }
        try { copyAll(copies, onProgress); copies.forEach { (from, part) -> if (!part.renameTo(file(id, from.name))) throw java.io.IOException(from.name) } }
        finally { copies.forEach { it.second.delete() } }
    }
    fun duplicate(id: String, name: String, onProgress: (Float) -> Unit): String {
        val machine = get(id)!!; val copy = newId()
        try { dir(copy).mkdirs(); copyAll(Backup.names(machine).map { file(id, it) to file(copy, it) }.filter { it.first.exists() }, onProgress); save(separate(machine, copy, name)); return copy }
        catch (e: Throwable) { delete(copy); throw e }
    }
    fun export(id: String, out: java.io.OutputStream, onProgress: (Float) -> Unit) {
        val machine = get(id)!!; val files = Backup.names(machine).associateWith { file(id, it) }.filter { it.value.exists() }
        val total = files.values.sumOf(Backup::used).coerceAtLeast(1); var done = 0L
        Backup.pack(machine, files, out) { n -> done += n; onProgress((done.toFloat() / total).coerceAtMost(1f)) }
    }
    fun import(input: java.io.InputStream): String {
        val id = newId()
        // What gives a machine access to the phone or the network has to be allowed again here.
        try { dir(id).mkdirs(); val m = Backup.unpack(input, dir(id)); save(separate(m, id, m.name.take(40)).copy(lan = false, share = Share.NONE)); return id }
        catch (e: Throwable) { delete(id); throw e }
    }
    /** The same machine under another name, on phone ports that no other machine uses. */
    private fun separate(machine: Machine, id: String, name: String): Machine {
        val used = state.value.flatMap { it.forwards }.mapTo(mutableSetOf()) { it.host }
        return machine.copy(id = id, name = name, autostart = false, forwards = machine.forwards.map { f -> f.copy(host = generateSequence(f.host) { it + 1 }.first { used.add(it) }) })
    }
    private fun newId() = java.util.UUID.randomUUID().toString().take(8)

    /** Makes room for a disk that was enlarged in the settings. The system inside sees it at its next start. */
    fun grow(machine: Machine) = machine.drives.filter { !it.readOnly && it.sizeGib > 0 }.forEach { d -> val size = d.sizeGib.toLong() shl 30; file(machine.id, d.file).takeIf { it.exists() && it.length() < size }?.let { f -> RandomAccessFile(f, "rw").use { it.setLength(size) } } }

    @Synchronized fun delete(id: String) {
        dir(id).deleteRecursively()
        state.value = state.value.filter { it.id != id }
    }

    private fun load() = root.listFiles().orEmpty().mapNotNull { dir ->
        // Left behind if Android closed the app in the middle of a copy.
        if (!File(dir, "machine.json").exists() && !File(dir, "machine.json.bak").exists()) { dir.deleteRecursively(); return@mapNotNull null }
        (dir.listFiles().orEmpty().toList() + File(dir, "snapshots").listFiles().orEmpty()).filter { it.name.endsWith(PART) || it.name.endsWith(".download") }.forEach { it.deleteRecursively() }
        runCatching { Machine.fromJson(JSONObject(AtomicFile(File(dir, "machine.json")).readFully().decodeToString())) }.getOrNull()
    }.sortedBy { it.name.lowercase() }
    private companion object { const val PART = ".part"; const val LABEL = "label.txt" }
}
