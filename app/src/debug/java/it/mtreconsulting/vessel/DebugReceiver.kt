package it.mtreconsulting.vessel

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import it.mtreconsulting.vessel.vm.Drive
import it.mtreconsulting.vessel.vm.Forward
import it.mtreconsulting.vessel.vm.Machine
import it.mtreconsulting.vessel.vm.Source
import it.mtreconsulting.vessel.vm.Machines
import kotlin.concurrent.thread

class DebugReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getStringExtra("id") ?: "debug"
        when (intent.getStringExtra("do")) {
            "start" -> {
                if (Machines.store.get(id) == null) Machines.store.save(if (id == "iso") Machine(id, "ISO", Source.UEFI, drives = listOf(Drive("boot.iso", "ISO", readOnly = true), Drive("disk.img", "System", sizeGib = 4)))
                    else Machine(id, "Debug", drives = listOf(Drive("disk.img", "System", sizeGib = 4)), forwards = listOf(Forward(8022, 22))))
                val session = Machines.session(id); Machines.start(id)
                session.onOutput = { b, n -> String(b, 0, n).lines().filter { it.isNotBlank() }.forEach { Log.i("VesselCon", it) } }
                thread { var last: Any? = null; while (true) { val p = session.phase.value; if (p != last) { Log.i("VesselPhase", "$p"); last = p; if (!p.active && p.toString() != "Stopped") break }; Thread.sleep(20) } }
            }
            "send" -> Machines.session(id).send(intent.getStringExtra("text") + "\n")
            // Text with escapes such as \\r or \\u001b, sent without a line break.
            "raw" -> Machines.session(id).send(org.json.JSONArray("[\"${intent.getStringExtra("text")}\"]").getString(0))
            "watch" -> Machines.session(id).onOutput = { b, n -> String(b, 0, n).lines().filter { it.isNotBlank() }.forEach { Log.i("VesselCon", it) } }
            "stop" -> Machines.session(id).shutDown()
            "delete" -> Machines.delete(id)
        }
    }
}
