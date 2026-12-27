package it.mtreconsulting.vessel

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
import it.mtreconsulting.vessel.ui.HOME
import it.mtreconsulting.vessel.ui.NEW
import it.mtreconsulting.vessel.ui.SetupScreen
import it.mtreconsulting.vessel.ui.VesselApp
import it.mtreconsulting.vessel.vm.Machines
import it.mtreconsulting.vessel.vm.VmPermissions
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    /** A machine to show, from a shortcut or the Quick Settings tile. */
    private var request by mutableStateOf<String?>(null)
    private fun open(intent: Intent?) {
        // Opening the app from the recent apps repeats the old request.
        if (intent?.action != QuickStart.ACTION || intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        val id = intent.getStringExtra(QuickStart.MACHINE)?.takeIf { Machines.store.get(it) != null } ?: return
        if (VmPermissions.granted(this)) Machines.start(id)
        request = id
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
            if (granted && prefs.onboarded) VesselApp(first, request) { request = null }
            else SetupScreen(onlyPermission = prefs.onboarded) {
                // The tutorial leads straight to making the first machine.
                if (!prefs.onboarded && Machines.store.machines.value.isEmpty()) first = NEW
                granted = true; Settings.update { copy(onboarded = true, setupStep = 0) }
            }
        }
    }
}
