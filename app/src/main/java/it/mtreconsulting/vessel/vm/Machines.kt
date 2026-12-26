package it.mtreconsulting.vessel.vm

import android.content.Context
import android.os.PowerManager
import it.mtreconsulting.vessel.Settings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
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
    }
    private val runningState = MutableStateFlow(0)
    /** How many machines are on. */
    val running = runningState.asStateFlow()
    val active get() = sessions.values.count { it.phase.value.active }
    fun session(id: String): VmSession = sessions.getOrPut(id) { VmSession(app, store, alpine, id) }

    fun start(id: String) {
        val session = session(id); if (session.phase.value.active) return
        val first = active == 0
        session.start(onEnd = { runningState.value = active; if (active == 0) { setAwake(false); VmService.stop(app) } else VmService.refresh(app) })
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
