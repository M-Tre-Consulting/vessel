package it.mtreconsulting.vessel.vm

import android.content.Context
import android.net.Uri
import android.os.PowerManager
import android.provider.DocumentsContract
import it.mtreconsulting.vessel.R
import it.mtreconsulting.vessel.Settings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/** Process-wide owner of the store, the sessions and the wake lock. */
object Machines {
    private lateinit var app: Context
    lateinit var store: MachineStore private set
    private lateinit var alpine: Alpine
    private val sessions = ConcurrentHashMap<String, VmSession>()
    private var lock: PowerManager.WakeLock? = null
    private val awakeState = MutableStateFlow(false)
    /** True while the phone's processor is kept on for running machines. */
    val awake = awakeState.asStateFlow()

    fun init(context: Context) {
        app = context.applicationContext; store = MachineStore(app); alpine = Alpine(app, File(app.filesDir, "images"))
        CustomPresets.init(File(app.filesDir, "presets.json"))
    }
    private val runningState = MutableStateFlow(0)
    /** How many machines are on. */
    val running = runningState.asStateFlow()
    val active get() = sessions.values.count { it.phase.value.active }
    fun session(id: String): VmSession = sessions.getOrPut(id) { VmSession(app, store, alpine, id) }

    /** [byUser] is false when machines start with the phone. */
    fun start(id: String, byUser: Boolean = true) { if (byUser) Settings.update { copy(last = id) }; keepRunning(id) { session, onEnd -> session.start(onEnd) } }

    /** Work on the files of a machine that is off. It can be cancelled like a start, and the service keeps it going in the background. */
    private fun work(id: String, step: Int, block: ((Float) -> Unit) -> Unit) = keepRunning(id) { session, onEnd -> session.work(step, block, onEnd) }
    fun takeSnapshot(id: String, name: String = "") = work(id, R.string.saving_snapshot) { store.takeSnapshot(id, name, it) }
    fun restoreSnapshot(id: String, snapshot: Long) = work(id, R.string.restoring_snapshot) { store.restoreSnapshot(id, snapshot, it) }
    fun duplicate(id: String, name: String) = work(id, R.string.duplicating) { store.duplicate(id, name, it) }
    fun export(id: String, to: Uri) = work(id, R.string.exporting) { progress ->
        try { (app.contentResolver.openOutputStream(to, "wt") ?: throw IOException(to.path)).use { store.export(id, it, progress) } }
        // Half a backup is worse than none.
        catch (e: Throwable) { runCatching { DocumentsContract.deleteDocument(app.contentResolver, to) }; throw e }
    }

    @Synchronized private fun keepRunning(id: String, run: (VmSession, () -> Unit) -> Unit) {
        val session = session(id); if (session.phase.value.active) return
        val first = active == 0
        run(session) { runningState.value = active; if (active == 0) setAwake(false); VmService.refresh(app) }
        runningState.value = active
        if (first) setAwake(Settings.prefs.value.keepAwake)
        VmService.refresh(app)
    }

    @Synchronized fun setAwake(on: Boolean) {
        if (on && lock == null) lock = app.getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Vessel:machines").apply { setReferenceCounted(false); acquire() }
        if (!on) { lock?.release(); lock = null }
        awakeState.value = on; if (active > 0) VmService.refresh(app)
    }

    /** Saves changes. Forwarding applies at once; everything else at the next start. */
    fun update(machine: Machine) { store.save(machine); sessions[machine.id]?.applyForwards() }
    fun delete(id: String) { check(sessions[id]?.phase?.value?.active != true); sessions.remove(id); store.delete(id) }
}
