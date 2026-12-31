package it.mtreconsulting.vessel.vm

import android.util.AtomicFile
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Base64
import java.util.UUID

/** A user-defined setup script that can be applied to new or running Linux machines. */
data class CustomPreset(
    val id: String = UUID.randomUUID().toString().take(8),
    val name: String,
    val script: String,
    val forwards: List<Forward> = emptyList(),
) {
    /** Runs [script] via base64 + sh -e so arbitrary quoting and multiline scripts work on Alpine and systemd distros. */
    fun shellCommand(): String {
        val b64 = Base64.getEncoder().encodeToString(script.toByteArray())
        return "printf '%s' '$b64' | base64 -d | sh -e && printf '\\n@@VESSEL-SETUP-DONE@@\\n'"
    }

    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("name", name).put("script", script)
        .put("forwards", JSONArray(forwards.map { JSONObject().put("host", it.host).put("guest", it.guest) }))

    companion object {
        fun fromJson(j: JSONObject): CustomPreset = CustomPreset(
            id = j.optString("id").ifBlank { UUID.randomUUID().toString().take(8) },
            name = j.getString("name").trim().take(40),
            script = j.getString("script"),
            forwards = j.optJSONArray("forwards")?.let { a -> (0 until a.length()).map { i -> a.getJSONObject(i).let { Forward(it.getInt("host"), it.getInt("guest")) } } } ?: emptyList(),
        )
    }
}

/** Persists user-defined presets in a single JSON file. */
object CustomPresets {
    private var file: File? = null
    private val state = MutableStateFlow<List<CustomPreset>>(emptyList())
    val presets = state.asStateFlow()

    fun init(storageFile: File) {
        file = storageFile
        state.value = runCatching {
            val array = JSONArray(AtomicFile(storageFile).readFully().decodeToString())
            (0 until array.length()).map { CustomPreset.fromJson(array.getJSONObject(it)) }
        }.getOrDefault(emptyList()).sortedBy { it.name.lowercase() }
    }

    fun get(id: String): CustomPreset? = state.value.find { it.id == id }

    @Synchronized fun save(preset: CustomPreset) {
        val next = state.value.filter { it.id != preset.id }.plus(preset).sortedBy { it.name.lowercase() }
        persist(next)
    }

    @Synchronized fun delete(id: String) {
        persist(state.value.filter { it.id != id })
    }

    private fun persist(list: List<CustomPreset>) {
        file?.let { f ->
            f.parentFile?.mkdirs()
            val atomic = AtomicFile(f)
            val out = atomic.startWrite()
            try { out.write(JSONArray(list.map { it.toJson() }).toString(2).toByteArray()); atomic.finishWrite(out) }
            catch (e: Exception) { atomic.failWrite(out); throw e }
        }
        state.value = list
    }
}
