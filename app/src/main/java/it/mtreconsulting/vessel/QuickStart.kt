package it.mtreconsulting.vessel

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import it.mtreconsulting.vessel.vm.Machine
import it.mtreconsulting.vessel.vm.Machines
import it.mtreconsulting.vessel.vm.VmPermissions

/** Ways to start a machine without looking for it in the app. */
object QuickStart {
    const val ACTION = "it.mtreconsulting.vessel.START"
    const val MACHINE = "machine"

    fun intent(context: Context, id: String): Intent = Intent(context, MainActivity::class.java).setAction(ACTION).putExtra(MACHINE, id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    private fun shortcut(context: Context, machine: Machine) = ShortcutInfo.Builder(context, machine.id).setShortLabel(machine.name).setLongLabel(context.getString(R.string.start_name, machine.name))
        .setIcon(Icon.createWithResource(context, R.mipmap.ic_launcher)).setIntent(intent(context, machine.id)).build()

    /** Shows the machines when the app's icon is held, and renames or turns off the ones on the Home screen. */
    fun update(context: Context, machines: List<Machine>) {
        val manager = context.getSystemService(ShortcutManager::class.java)
        runCatching {
            manager.dynamicShortcuts = machines.take(minOf(4, manager.maxShortcutCountPerActivity)).map { shortcut(context, it) }
            val pinned = manager.pinnedShortcuts.map { it.id }; val (there, gone) = pinned.partition { id -> machines.any { it.id == id } }
            manager.updateShortcuts(machines.filter { it.id in there }.map { shortcut(context, it) })
            if (gone.isNotEmpty()) manager.disableShortcuts(gone, context.getString(R.string.machine_gone))
        }
    }
    fun pin(context: Context, machine: Machine) { val manager = context.getSystemService(ShortcutManager::class.java); if (manager.isRequestPinShortcutSupported) manager.requestPinShortcut(shortcut(context, machine), null) }
}

/** Starts or opens the machine that was used last. */
class MachineTile : TileService() {
    private fun machine() = Machines.store.run { get(Settings.prefs.value.last) ?: machines.value.firstOrNull() }
    override fun onStartListening() {
        val tile = qsTile ?: return; val machine = machine(); val on = machine != null && Machines.session(machine.id).phase.value.active
        tile.state = when { machine == null -> Tile.STATE_UNAVAILABLE; on -> Tile.STATE_ACTIVE; else -> Tile.STATE_INACTIVE }
        tile.label = machine?.name ?: getString(R.string.app_name); tile.subtitle = getString(if (on) R.string.state_running else R.string.state_off); tile.updateTile()
    }
    override fun onClick() {
        val machine = machine() ?: return
        startActivityAndCollapse(PendingIntent.getActivity(this, 2, QuickStart.intent(this, machine.id), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
    }
    companion object { fun component(context: Context) = ComponentName(context, MachineTile::class.java) }
}

/** Starts the machines that should start with the phone. Android sends this after the first unlock, but also when the app is opened after a force stop. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED || !isNew(context)) return
        if (VmPermissions.granted(context)) Machines.store.machines.value.filter { it.autostart }.forEach { Machines.start(it.id, byUser = false) }
    }
    companion object {
        /** Whether this is the first call since the phone started. */
        fun isNew(context: Context): Boolean { val now = android.provider.Settings.Global.getInt(context.contentResolver, android.provider.Settings.Global.BOOT_COUNT, 0); return (now != Settings.prefs.value.boot).also { if (it) Settings.update { copy(boot = now) } } }
    }
}
