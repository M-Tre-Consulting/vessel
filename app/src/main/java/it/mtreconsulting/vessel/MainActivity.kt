package it.mtreconsulting.vessel

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
import it.mtreconsulting.vessel.ui.HOME
import it.mtreconsulting.vessel.ui.NEW
import it.mtreconsulting.vessel.ui.Rows
import it.mtreconsulting.vessel.ui.SetupScreen
import it.mtreconsulting.vessel.ui.VesselApp
import it.mtreconsulting.vessel.ui.action
import it.mtreconsulting.vessel.ui.str
import it.mtreconsulting.vessel.vm.Machine
import it.mtreconsulting.vessel.vm.Machines
import it.mtreconsulting.vessel.vm.VmPermissions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    /** A machine to show, from a shortcut or the Quick Settings tile. */
    private var request by mutableStateOf<String?>(null)
    /** A file shared to Vessel while multiple managed machines are running. */
    private var pendingShare by mutableStateOf<Pair<Uri, List<Machine>>?>(null)

    private fun open(intent: Intent?) {
        // Opening the app from the recent apps repeats the old request.
        if (intent == null || intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        if (intent.action == Intent.ACTION_SEND) {
            val uri = intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java) ?: return
            val targets = Machines.store.machines.value.filter { it.managed && Machines.session(it.id).usage.value != null }
            when (targets.size) {
                0 -> Toast.makeText(this, getString(R.string.share_no_machine), Toast.LENGTH_LONG).show()
                1 -> deliver(uri, targets.first().id)
                else -> pendingShare = uri to targets
            }
            return
        }
        if (intent.action != QuickStart.ACTION) return
        val id = intent.getStringExtra(QuickStart.MACHINE)?.takeIf { Machines.store.get(it) != null } ?: return
        if (VmPermissions.granted(this)) Machines.start(id)
        request = id
    }

    private fun deliver(uri: Uri, machineId: String) {
        request = machineId
        lifecycleScope.launch {
            val msg = withContext(Dispatchers.IO) { runCatching {
                val (name, size) = contentResolver.query(uri, null, null, null, null)!!.use { c ->
                    c.moveToFirst(); (c.getString(c.getColumnIndexOrThrow(OpenableColumns.DISPLAY_NAME)) ?: "file") to c.getLong(c.getColumnIndexOrThrow(OpenableColumns.SIZE))
                }
                val input = contentResolver.openInputStream(uri) ?: throw java.io.IOException(getString(R.string.error_open, name))
                input.use { Machines.session(machineId).sendFile(name, size, it) }
            } }
            Toast.makeText(this@MainActivity, msg.fold({ getString(R.string.file_sent, it) }, { it.message ?: getString(R.string.file_transfer_failed) }), Toast.LENGTH_LONG).show()
        }
    }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); open(intent) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null && Settings.prefs.value.run { updates && onboarded }) lifecycleScope.launch { Updates.check(this@MainActivity) }
        if (savedInstanceState == null) open(intent)
        setContent {
            val prefs by Settings.prefs.collectAsState()
            var granted by remember { mutableStateOf(VmPermissions.granted(this)) }
            var first by rememberSaveable { mutableStateOf(HOME) }
            if (granted && prefs.onboarded) {
                VesselApp(first, request) { request = null }
                pendingShare?.let { (uri, targets) ->
                    AlertDialog(
                        onDismissRequest = { pendingShare = null },
                        title = { Text(str(R.string.send_file)) },
                        text = { Rows { targets.forEach { m -> action(R.drawable.ic_computer, m.name) { pendingShare = null; deliver(uri, m.id) } } } },
                        confirmButton = {},
                        dismissButton = { TextButton(onClick = { pendingShare = null }) { Text(str(R.string.cancel)) } },
                    )
                }
            }
            else SetupScreen(onlyPermission = prefs.onboarded) {
                // The tutorial leads straight to making the first machine.
                if (!prefs.onboarded && Machines.store.machines.value.isEmpty()) first = NEW
                granted = true; Settings.update { copy(onboarded = true, setupStep = 0) }
            }
        }
    }
}
