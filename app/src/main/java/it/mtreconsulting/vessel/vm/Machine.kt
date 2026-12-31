package it.mtreconsulting.vessel.vm

import org.json.JSONArray
import org.json.JSONObject

/** What Vessel prepares in a new machine, by running vessel-setup in it. */
enum class Preset(val command: String, val forward: Forward?) { PODMAN("podman", null), WEB("web", Forward(3000, 3000)), SERVER("server", Forward(8080, 80)) }

enum class Source { ALPINE, UEFI, KERNEL }

/** A disk or ISO. [file] is relative to the machine's directory. */
data class Drive(val file: String, val label: String, val readOnly: Boolean = false, val sizeGib: Int = 0)

/** Makes a guest port reachable at port [host] on the phone. */
data class Forward(val host: Int, val guest: Int)

data class Machine(
    val id: String,
    val name: String,
    val source: Source = Source.ALPINE,
    val memoryMib: Int = 2048,
    val allCores: Boolean = true,
    /** For [Source.UEFI], also the order to look for a system in. */
    val drives: List<Drive> = listOf(Drive("disk.img", "System", sizeGib = 16)),
    val network: Boolean = true,
    val palette: String = "Tide",
    val installed: Boolean = false,
    /** Only for [Source.KERNEL]: kernel and initrd are files named "kernel" and "initrd" in the machine's directory. */
    val kernelParams: String = "",
    val forwards: List<Forward> = emptyList(),
    /** Forwarded ports answer on the local network, not only on the phone itself. */
    val lan: Boolean = false,
    /** Set if Vessel installs this distribution by itself. Alpine has its own [source]. */
    val distro: Distro? = null,
    val share: Share = Share.NONE,
    /** Still to be prepared. Null once it is done. */
    val preset: Preset? = null,
    /** User-defined preset still to be prepared. Null once it is done. */
    val customPresetId: String? = null,
    /** Starts by itself after the phone did. */
    val autostart: Boolean = false,
) {
    /** Vessel set this system up, so it knows how to talk to it. */
    val managed get() = source == Source.ALPINE || distro != null
    val user get() = if (distro != null) "user" else "root"

    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("name", name).put("source", source.name).put("memoryMib", memoryMib).put("allCores", allCores)
        .put("drives", JSONArray(drives.map { JSONObject().put("file", it.file).put("label", it.label).put("readOnly", it.readOnly).put("sizeGib", it.sizeGib) }))
        .put("network", network).put("palette", palette).put("installed", installed).put("kernelParams", kernelParams)
        .put("forwards", JSONArray(forwards.map { JSONObject().put("host", it.host).put("guest", it.guest) })).put("lan", lan).put("distro", distro?.name ?: "").put("share", share.name)
        .put("preset", preset?.name ?: "").put("customPresetId", customPresetId ?: "").put("autostart", autostart)

    companion object {
        fun fromJson(j: JSONObject): Machine {
            val drives = j.getJSONArray("drives")
            return Machine(
                j.getString("id"), j.getString("name"), Source.valueOf(j.getString("source")), j.getInt("memoryMib"), j.getBoolean("allCores"),
                (0 until drives.length()).map { i -> drives.getJSONObject(i).let { Drive(it.getString("file"), it.getString("label"), it.getBoolean("readOnly"), it.getInt("sizeGib")) } },
                j.getBoolean("network"), j.getString("palette"), j.getBoolean("installed"), j.getString("kernelParams"),
                j.getJSONArray("forwards").let { a -> (0 until a.length()).map { i -> a.getJSONObject(i).let { Forward(it.getInt("host"), it.getInt("guest")) } } },
                j.optBoolean("lan"), Distro.entries.find { it.name == j.optString("distro") }, Share.entries.find { it.name == j.optString("share") } ?: Share.NONE,
                when (val p = j.optString("preset")) { "DOCKER" -> Preset.PODMAN; else -> Preset.entries.find { it.name == p } }, j.optString("customPresetId").ifEmpty { null }, j.optBoolean("autostart"),
            )
        }
    }
}

sealed interface Phase {
    data object Stopped : Phase
    /** [progress] is null while the amount of work is unknown. */
    data class Preparing(val step: String, val progress: Float?) : Phase
    data object Installing : Phase
    data object Booting : Phase
    data object Running : Phase
    data object Stopping : Phase
    data class Failed(val message: String) : Phase

    val active get() = this !is Stopped && this !is Failed
}
