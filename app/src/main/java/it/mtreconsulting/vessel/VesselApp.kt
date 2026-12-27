package it.mtreconsulting.vessel

import android.app.Application
import it.mtreconsulting.vessel.vm.Machines
import kotlinx.coroutines.launch
import org.lsposed.hiddenapibypass.HiddenApiBypass

class VesselApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // AVF's Java API is hidden. Exempt only that package.
        HiddenApiBypass.addHiddenApiExemptions("Landroid/system/virtualmachine/")
        // The Shizuku helper shares this class but runs as shell, without our files.
        if (getProcessName() == packageName) {
            Settings.init(this); Machines.init(this)
            kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Default).launch { Machines.store.machines.collect { QuickStart.update(this@VesselApp, it) } }
        }
    }
}
