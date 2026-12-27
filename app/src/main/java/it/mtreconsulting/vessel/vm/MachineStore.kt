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

    @Synchronized fun delete(id: String) {
        dir(id).deleteRecursively()
        state.value = state.value.filter { it.id != id }
    }

    private fun load() = root.listFiles().orEmpty().mapNotNull { dir ->
        runCatching { Machine.fromJson(JSONObject(AtomicFile(File(dir, "machine.json")).readFully().decodeToString())) }.getOrNull()
    }.sortedBy { it.name.lowercase() }
}
