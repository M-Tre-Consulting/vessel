package it.mtreconsulting.vessel.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.lifecycleScope
import it.mtreconsulting.vessel.R
import it.mtreconsulting.vessel.Updates
import it.mtreconsulting.vessel.vm.Machine
import it.mtreconsulting.vessel.vm.Machines
import it.mtreconsulting.vessel.vm.Phase
import it.mtreconsulting.vessel.vm.Source
import kotlinx.coroutines.launch

@Composable fun Phase.label() = when (this) {
    Phase.Stopped -> str(R.string.state_off); is Phase.Preparing -> step; Phase.Installing -> str(R.string.state_installing); Phase.Booting -> str(R.string.state_starting)
    Phase.Running -> str(R.string.state_running); Phase.Stopping -> str(R.string.state_stopping); is Phase.Failed -> str(R.string.state_failed)
}
@Composable fun Source.label() = str(when (this) { Source.ALPINE -> R.string.source_alpine; Source.UEFI -> R.string.source_uefi; Source.KERNEL -> R.string.source_kernel })
@Composable fun memoryLabel(mib: Int) = if (mib % 1024 == 0) str(R.string.gigabytes, mib / 1024) else str(R.string.megabytes, mib)

@Composable fun HomeScreen(onOpen: (String) -> Unit, onNew: () -> Unit, onSettings: () -> Unit) {
    val machines by Machines.store.machines.collectAsState()
    val running by Machines.running.collectAsState(); val awake by Machines.awake.collectAsState(); val update by Updates.available.collectAsState()
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    Scaffold(
        Modifier.nestedScroll(scroll.nestedScrollConnection),
        topBar = { LargeFlexibleTopAppBar(title = { Text(str(R.string.machines)) }, actions = {
            AnimatedVisibility(running > 0, enter = scaleIn(MaterialTheme.motionScheme.fastSpatialSpec()) + fadeIn(), exit = scaleOut(MaterialTheme.motionScheme.fastSpatialSpec()) + fadeOut()) {
                FilledTonalIconToggleButton(awake, { Machines.setAwake(it) }, shapes = IconButtonDefaults.toggleableShapes()) { Icon(painterResource(R.drawable.ic_coffee), str(R.string.keep_awake)) }
            }
            BadgedBox({ if (update != null) Badge() }) { IconBtn(R.drawable.ic_settings, str(R.string.settings), onClick = onSettings) }
        }, scrollBehavior = scroll) },
        floatingActionButton = {
            LargeFloatingActionButton(onClick = onNew, modifier = Modifier.container(NEW, 28.dp)) { Icon(painterResource(R.drawable.ic_add), str(R.string.new_machine), Modifier.size(36.dp)) }
        },
    ) { padding ->
        if (machines.isEmpty()) Column(Modifier.fillMaxSize().padding(padding).padding(32.dp), Arrangement.Center, Alignment.CenterHorizontally) {
            MorphingShape(MaterialShapes.Cookie6Sided, MaterialTheme.colorScheme.secondaryContainer, Modifier.size(168.dp)) { Icon(painterResource(R.drawable.ic_computer), null, Modifier.size(64.dp), MaterialTheme.colorScheme.onSecondaryContainer) }
            Text(str(R.string.empty_title), Modifier.padding(top = 28.dp), style = MaterialTheme.typography.headlineMediumEmphasized)
            Text(str(R.string.empty_text), Modifier.padding(top = 8.dp, bottom = 96.dp), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        } else LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp, padding.calculateTopPadding() + 8.dp, 16.dp, padding.calculateBottomPadding() + 128.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(machines, key = { it.id }) { machine -> MachineTheme(Palette.of(machine.palette)) { MachineCard(machine, Modifier.animateItem()) { onOpen(machine.id) } } }
        }
    }
}

@Composable private fun MachineCard(machine: Machine, modifier: Modifier, onOpen: () -> Unit) {
    val session = remember(machine.id) { Machines.session(machine.id) }
    val phase by session.phase.collectAsState()
    Card(onClick = onOpen, modifier = modifier.fillMaxWidth().container(machine.id, 28.dp), shape = MaterialTheme.shapes.extraLarge, colors = CardDefaults.cardColors(MaterialTheme.colorScheme.surfaceContainerHigh)) {
        val usage by session.usage.collectAsState()
        if (phase is Phase.Running && machine.managed) LifecycleStartEffect(machine.id) { val job = lifecycleScope.launch { session.watch() }; onStopOrDispose { job.cancel() } }
        Row(Modifier.padding(20.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
            StateShape(phase, 72.dp)
            Column(Modifier.weight(1f)) {
                Text(machine.name, style = MaterialTheme.typography.titleLargeEmphasized, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(if (phase is Phase.Stopped) "${machine.distro?.let { str(it.label) } ?: machine.source.label()} · ${memoryLabel(machine.memoryMib)}" else phase.label(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (!phase.active) FilledIconButton(onClick = { Machines.start(machine.id) }, shapes = IconButtonDefaults.shapes(), modifier = Modifier.size(56.dp)) { Icon(painterResource(R.drawable.ic_play_arrow), str(R.string.start_name, machine.name)) }
        }
        AnimatedVisibility(usage != null) { usage?.let { UsageRow(it, Modifier.padding(start = 20.dp, end = 20.dp, bottom = 20.dp)) } }
    }
}
