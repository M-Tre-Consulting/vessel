package it.mtreconsulting.vessel.ui

import android.provider.OpenableColumns
import android.view.WindowInsets as SystemInsets
import android.view.WindowInsetsController
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.lifecycleScope
import it.mtreconsulting.vessel.R
import it.mtreconsulting.vessel.Settings
import it.mtreconsulting.vessel.TerminalTheme
import it.mtreconsulting.vessel.vm.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable fun MachineScreen(id: String, onBack: () -> Unit, onEdit: () -> Unit, onLog: () -> Unit, onBackup: () -> Unit) {
    val machines by Machines.store.machines.collectAsState()
    // Keep the last known machine while the screen animates away after a delete.
    var kept by remember { mutableStateOf<Machine?>(null) }
    val machine = machines.find { it.id == id }?.also { kept = it } ?: kept ?: return
    val session = remember(id) { Machines.session(id) }
    val phase by session.phase.collectAsState()
    var confirm by remember { mutableStateOf(false) }
    var controls by remember { mutableStateOf(false) }
    var desktop by rememberSaveable { mutableStateOf(false) }
    var full by rememberSaveable { mutableStateOf(false) }
    // Output reached the console, so there is something to see even before the machine reports ready.
    var output by remember { mutableStateOf(session.terminal.emulator.cursorRow > 0) }
    LaunchedEffect(phase) { if (phase is Phase.Booting) { output = false; while (!output) { delay(150); output = session.terminal.emulator.cursorRow > 0 } } }
    val usage by session.usage.collectAsState()
    if (phase is Phase.Running && machine.managed) LifecycleStartEffect(id) { val job = lifecycleScope.launch { session.watch() }; onStopOrDispose { job.cancel() } }
    val live = phase is Phase.Running || phase is Phase.Booting && output
    LaunchedEffect(live) { if (!live) { full = false; controls = false } }
    // A phone on its side has little height to give away.
    val wide = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.let { it.height.toDp() < 480.dp && it.width > it.height } }
    var sink by remember { mutableStateOf<KeySink?>(null) }
    var desktopClient by remember { mutableStateOf<RfbClient?>(null) }
    var searching by remember { mutableStateOf(false) }
    HideBars(full || wide && live)
    BackHandler(full) { full = false }

    MachineTheme(Palette.of(machine.palette)) {
        val motion = MaterialTheme.motionScheme
        Surface(Modifier.fillMaxSize().container(id, 28.dp)) {
            val switch: @Composable (Boolean) -> Unit = { vertical ->
                val terminal = str(R.string.terminal); val screen = str(R.string.screen)
                if (vertical) {
                    FilledTonalIconToggleButton(!desktop, { desktop = false }, shapes = IconButtonDefaults.toggleableShapes()) { Icon(painterResource(R.drawable.ic_terminal), terminal) }
                    FilledTonalIconToggleButton(desktop, { desktop = true }, shapes = IconButtonDefaults.toggleableShapes()) { Icon(painterResource(R.drawable.ic_desktop_windows), screen) }
                } else Row(horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
                    ToggleButton(!desktop, { desktop = false }, Modifier.size(52.dp, 40.dp), shapes = ButtonGroupDefaults.connectedLeadingButtonShapes(), contentPadding = PaddingValues(0.dp)) { Icon(painterResource(R.drawable.ic_terminal), terminal, Modifier.size(22.dp)) }
                    ToggleButton(desktop, { desktop = true }, Modifier.size(52.dp, 40.dp), shapes = ButtonGroupDefaults.connectedTrailingButtonShapes(), contentPadding = PaddingValues(0.dp)) { Icon(painterResource(R.drawable.ic_desktop_windows), screen, Modifier.size(22.dp)) }
                }
            }
            // The rail sits on the camera's side, with its buttons above and below the camera, so the content gets the rest.
            val direction = LocalLayoutDirection.current; val cutout = WindowInsets.displayCutout.asPaddingValues()
            val rail = wide && live && !full; val right = cutout.calculateRightPadding(direction) > 0.dp
            val side: @Composable () -> Unit = {
                Column(Modifier.width(56.dp).fillMaxHeight().padding(vertical = 4.dp), Arrangement.SpaceBetween, Alignment.CenterHorizontally) {
                    Column { IconBtn(R.drawable.ic_arrow_back, str(R.string.back), onClick = onBack); IconBtn(R.drawable.ic_tune, str(R.string.controls)) { controls = true } }
                    Column { switch(true); IconBtn(R.drawable.ic_keyboard, str(R.string.keyboard)) { sink?.showKeyboard() } }
                }
            }
            Row(when { full || rail -> Modifier.fillMaxSize().imePadding(); else -> Modifier.fillMaxSize().safeDrawingPadding() }) {
            if (rail && !right) side()
            Column(Modifier.weight(1f)) {
                AnimatedVisibility(!full && !rail, enter = expandVertically(motion.defaultSpatialSpec()) + fadeIn(), exit = shrinkVertically(motion.defaultSpatialSpec()) + fadeOut()) {
                    Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 4.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
                        IconBtn(R.drawable.ic_arrow_back, str(R.string.back), onClick = onBack)
                        Column(Modifier.weight(1f)) {
                            Text(machine.name, style = MaterialTheme.typography.titleMediumEmphasized, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(phase.label(), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (live) {
                            switch(false)
                            IconBtn(R.drawable.ic_tune, str(R.string.controls)) { controls = true }
                        } else if (!phase.active) {
                            IconBtn(R.drawable.ic_edit, str(R.string.edit_machine), onClick = onEdit)
                            IconBtn(R.drawable.ic_delete, str(R.string.delete)) { confirm = true }
                        }
                    }
                }
                AnimatedContent(
                    if (!live) 0 else if (desktop) 2 else 1, Modifier.weight(1f), label = "content",
                    transitionSpec = {
                        if (initialState > 0 && targetState > 0) { val d = targetState - initialState; slideInHorizontally(motion.defaultSpatialSpec()) { it * d } togetherWith slideOutHorizontally(motion.defaultSpatialSpec()) { -it * d } }
                        else fadeIn(motion.defaultEffectsSpec()) + scaleIn(motion.defaultSpatialSpec(), .92f) togetherWith fadeOut(motion.fastEffectsSpec())
                    },
                ) { page ->
                    when (page) {
                        0 -> Overview(machine, phase, onLog, onBackup, { session.shutDown() }) { Machines.start(id) }
                        1 -> Console(session, machine, wide, searching, { searching = false }) { sink = it }
                        else -> DesktopPane(session, machine, full, wide, { sink = it }, { desktopClient = it }, onControls = { controls = true }, onFull = { full = it }, onType = { session.select(null); session.send(it); desktop = false }) { session.show("vessel-desktop"); desktop = false }
                    }
                }
            }
            if (rail && right) side()
            }
        }
        if (controls) Controls(session, machine, usage, desktop, desktopClient, onClose = { controls = false }, onEdit = { controls = false; onEdit() }, onFull = { controls = false; full = true }, onSearch = { controls = false; searching = true }) { controls = false; desktop = false; session.show("vessel-ssh") }
        if (confirm) AlertDialog(
            onDismissRequest = { confirm = false }, icon = { Glyph(R.drawable.ic_delete) },
            title = { Text(str(R.string.delete_title, machine.name)) }, text = { Text(str(R.string.delete_text)) },
            confirmButton = { Button(onClick = { confirm = false; onBack(); Machines.delete(id) }, shapes = ButtonDefaults.shapes(), colors = ButtonDefaults.buttonColors(MaterialTheme.colorScheme.error, MaterialTheme.colorScheme.onError)) { Text(str(R.string.delete)) } },
            dismissButton = { TextButton(onClick = { confirm = false }, shapes = ButtonDefaults.shapes()) { Text(str(R.string.cancel)) } },
        )
    }
}

@Composable private fun HideBars(hide: Boolean) {
    val controller = LocalActivity.current?.window?.insetsController ?: return
    DisposableEffect(hide) {
        if (hide) { controller.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE; controller.hide(SystemInsets.Type.systemBars()) }
        onDispose { if (hide) controller.show(SystemInsets.Type.systemBars()) }
    }
}

@Composable private fun Overview(machine: Machine, phase: Phase, onLog: () -> Unit, onBackup: () -> Unit, onCancel: () -> Unit, onStart: () -> Unit) = Column(Modifier.fillMaxSize().padding(horizontal = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), Arrangement.Center, Alignment.CenterHorizontally) {
        StateShape(phase, 208.dp, Modifier.padding(vertical = 24.dp))
        when (phase) {
            is Phase.Preparing -> Box(Modifier.padding(horizontal = 24.dp)) { Working(phase, onCancel) }
            Phase.Installing -> { Text(str(R.string.installing_alpine), style = MaterialTheme.typography.headlineSmallEmphasized); Note(str(R.string.installing_text), Modifier.padding(top = 8.dp)) }
            Phase.Booting, Phase.Stopping, Phase.Running -> Text(phase.label(), style = MaterialTheme.typography.headlineSmallEmphasized)
            is Phase.Failed -> { Text(phase.label(), style = MaterialTheme.typography.headlineSmallEmphasized); Text(phase.message, Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center); FilledTonalButton(onClick = onLog, shapes = ButtonDefaults.shapes()) { Text(str(R.string.show_log)) }; TextButton(onClick = onBackup, shapes = ButtonDefaults.shapes()) { Text(str(R.string.backup)) } }
            Phase.Stopped -> {
                val network = when { !machine.network -> str(R.string.off); machine.forwards.isEmpty() -> str(R.string.on); else -> machine.forwards.map { f -> Service.of(f)?.let { str(it.label) } ?: "${f.host}" }.joinToString() }
                val rows = listOf(
                    Triple(R.drawable.ic_computer, str(R.string.system), machine.distro?.let { str(it.label) } ?: machine.source.label()), Triple(R.drawable.ic_memory, str(R.string.memory), memoryLabel(machine.memoryMib)),
                    Triple(R.drawable.ic_developer_board, str(R.string.processor), str(if (machine.allCores) R.string.all_cores else R.string.one_core)),
                    Triple(R.drawable.ic_hard_drive, str(R.string.drives), machine.drives.map { if (it.sizeGib > 0) "${it.label} ${str(R.string.gigabytes, it.sizeGib)}" else it.label }.joinToString().ifEmpty { str(R.string.none) }),
                    Triple(R.drawable.ic_lan, str(R.string.network), network),
                )
                val log = str(R.string.log); val logText = str(R.string.log_text); val hasLog = remember(machine.id) { Machines.session(machine.id).logFile.exists() }
                val backup = str(R.string.backup); val backupText = str(R.string.backup_text)
                Box(Modifier.padding(bottom = 16.dp)) { Rows { rows.forEach { (icon, label, value) -> fact(icon, label, value) }; action(R.drawable.ic_history, backup, backupText, onClick = onBackup); if (hasLog) action(R.drawable.ic_article, log, logText, onClick = onLog) } }
            }
        }
    }
    if (!phase.active) Button(onClick = onStart, shapes = ButtonDefaults.shapesFor(ButtonDefaults.LargeContainerHeight), modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp).heightIn(ButtonDefaults.LargeContainerHeight)) {
        Icon(painterResource(R.drawable.ic_play_arrow), null, Modifier.size(ButtonDefaults.LargeIconSize)); Spacer(Modifier.width(12.dp)); Text(str(R.string.start), style = MaterialTheme.typography.headlineSmallEmphasized)
    }
}

@Composable private fun Console(session: VmSession, machine: Machine, wide: Boolean, searching: Boolean, onCloseSearch: () -> Unit, onSink: (KeySink) -> Unit) = Column(Modifier.fillMaxSize()) {
    val colors = MaterialTheme.colorScheme; val prefs by Settings.prefs.collectAsState()
    var view by remember { mutableStateOf<TerminalView?>(null) }
    var mods by remember { mutableStateOf(false to false) }
    var query by remember { mutableStateOf("") }; var hits by remember { mutableStateOf(0 to 0) }
    val shells by session.shells.collectAsState(); val selected by session.selected.collectAsState(); val usage by session.usage.collectAsState()
    AnimatedVisibility(searching) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
            OutlinedTextField(query, { query = it; hits = view?.search(it) ?: (0 to 0) }, Modifier.weight(1f), placeholder = { Text(str(R.string.search_terminal)) }, singleLine = true, shape = MaterialTheme.shapes.large)
            if (query.isNotEmpty()) Text("${hits.first}/${hits.second}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            IconBtn(R.drawable.ic_arrow_upward, str(R.string.key_up)) { hits = view?.stepMatch(-1) ?: (0 to 0) }
            IconBtn(R.drawable.ic_expand_more, str(R.string.key_down)) { hits = view?.stepMatch(1) ?: (0 to 0) }
            IconBtn(R.drawable.ic_close, str(R.string.close)) { query = ""; hits = 0 to 0; view?.search(""); onCloseSearch() }
        }
    }
    if (shells.isNotEmpty() || usage != null && !wide) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
        (listOf<Shell?>(null) + shells).forEach { shell ->
            val number = shell?.number ?: 1; val name = str(R.string.terminal_number, number)
            ToggleButton(shell === selected, { session.select(shell) }, Modifier.heightIn(40.dp).semantics { contentDescription = name; role = Role.Tab }, contentPadding = PaddingValues(horizontal = 16.dp)) { Text(str(R.string.position, number)) }
        }
        if (usage != null) IconBtn(R.drawable.ic_add, str(R.string.new_terminal)) { session.openShell() }
        selected?.let { s -> IconBtn(R.drawable.ic_close, str(R.string.close_terminal, s.number)) { s.close() } }
    }
    val theme = TerminalTheme.of(prefs.terminalTheme)
    key(selected) { AndroidView({ TerminalView(it, selected?.terminal ?: session.terminal).also { v -> if (!machine.managed) v.serial = true; v.onMods = { c, a -> mods = c to a }; view = v; onSink(v) } }, Modifier.weight(1f).fillMaxWidth().clipToBounds().padding(horizontal = 6.dp)) {
        it.background = theme.bg ?: colors.surface.toArgb(); it.foreground = theme.fg ?: colors.onSurface.toArgb(); it.cursor = theme.cursor ?: colors.primary.toArgb(); it.fontSize = prefs.fontSize; it.invalidate()
    } }
    KeyStrip(view, mods.first, mods.second, desktop = false, compact = wide)
}

private sealed interface Link { data object Opening : Link; data class Open(val client: RfbClient) : Link; data class Closed(val password: Boolean, val message: String?) : Link }

@Composable private fun DesktopPane(session: VmSession, machine: Machine, full: Boolean, wide: Boolean, onSink: (KeySink) -> Unit, onClient: (RfbClient?) -> Unit, onControls: () -> Unit, onFull: (Boolean) -> Unit, onType: (String) -> Unit, onInstall: () -> Unit) {
    val context = LocalContext.current; val res = LocalResources.current; val prefs by Settings.prefs.collectAsState(); val alpine = machine.managed
    var link by remember { mutableStateOf<Link>(if (alpine) Link.Opening else Link.Closed(false, null)) }
    var attempt by remember { mutableIntStateOf(0) }
    var port by rememberSaveable { mutableStateOf("5900") }; var password by remember { mutableStateOf("") }
    var lastClip by remember { mutableStateOf<String?>(null) }
    fun pushClipboard(client: RfbClient) { context.clipboard()?.takeIf { it.isNotEmpty() && it != lastClip }?.let { lastClip = it; client.clipboard(it) } }
    LaunchedEffect(attempt) {
        if (attempt == 0 && !alpine) return@LaunchedEffect
        link = Link.Opening; onClient(null)
        // The connection belongs to this pane, so close it if the pane goes away while connecting.
        val result = withContext(Dispatchers.IO) { runCatching { if (alpine) session.openScreen() else session.openVnc(port.toIntOrNull() ?: 5900, password.ifEmpty { null }) } }
        result.onSuccess { client ->
            client.onEnd = { _ -> context.mainExecutor.execute { if ((link as? Link.Open)?.client === client) { onClient(null); link = Link.Closed(false, res.getString(R.string.error_closed)) } } }
            client.onClipboard = { text -> context.mainExecutor.execute { lastClip = text; context.copy(text) } }
            link = Link.Open(client); onClient(client); pushClipboard(client)
        }.onFailure { onClient(null); link = Link.Closed(it is PasswordNeeded, if (it is PasswordNeeded) null else if (it is RfbError) res.getString(it.text) else if (it is java.io.EOFException) res.getString(R.string.error_closed) else it.message) }
    }
    LifecycleResumeEffect(link) { (link as? Link.Open)?.client?.let(::pushClipboard); onPauseOrDispose { } }
    DisposableEffect(Unit) { onDispose { onClient(null); (link as? Link.Open)?.client?.close() } }

    when (val l = link) {
        Link.Opening -> Box(Modifier.fillMaxSize(), Alignment.Center) { ContainedLoadingIndicator(Modifier.size(80.dp)) }
        is Link.Open -> Column(Modifier.fillMaxSize()) {
            // The desktop may get its sound later than its picture, so keep trying.
            if (alpine && prefs.sound) LaunchedEffect(l) { while (true) { val sound = withContext(Dispatchers.IO) { session.openSound() }; try { while (sound?.playing == true) delay(1000) } finally { sound?.close() }; delay(4000) } }
            var view by remember(l) { mutableStateOf<DesktopView?>(null) }; var mods by remember { mutableStateOf(false to false) }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                key(l) { AndroidView({ DesktopView(it, l.client).also { v -> v.contentDescription = res.getString(R.string.screen); v.onMods = { c, a -> mods = c to a }; view = v; onSink(v) } }, Modifier.fillMaxSize().clipToBounds()) { it.desktopScale = prefs.desktopScale; it.trackpad = prefs.trackpad } }
                // The connection is up before the desktop has drawn anything.
                var waiting by remember(l) { mutableStateOf(alpine) }
                LaunchedEffect(l) { repeat(150) { if (!waiting) return@LaunchedEffect; if (l.client.painted) waiting = false; delay(200) }; waiting = false }
                androidx.compose.animation.AnimatedVisibility(waiting, Modifier.fillMaxSize(), enter = fadeIn(), exit = fadeOut(MaterialTheme.motionScheme.slowEffectsSpec())) {
                    Surface { Column(Modifier.fillMaxSize(), Arrangement.spacedBy(24.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) { ContainedLoadingIndicator(Modifier.size(80.dp)); Text(str(R.string.starting_desktop), style = MaterialTheme.typography.titleLargeEmphasized) } }
                }
                if (full) Row(Modifier.align(Alignment.CenterEnd).padding(4.dp)) {
                    VerticalFloatingToolbar(expanded = true, colors = FloatingToolbarDefaults.standardFloatingToolbarColors()) {
                        IconBtn(R.drawable.ic_fullscreen_exit, str(R.string.exit_full)) { onFull(false) }
                        IconBtn(R.drawable.ic_keyboard, str(R.string.keyboard)) { view?.showKeyboard() }
                        IconBtn(R.drawable.ic_tune, str(R.string.controls), onClick = onControls)
                    }
                }
            }
            if (!full || androidx.compose.foundation.layout.WindowInsets.ime.getBottom(LocalDensity.current) > 0) KeyStrip(view, mods.first, mods.second, desktop = true, compact = wide)
        }
        is Link.Closed -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp), Arrangement.spacedBy(16.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
            MorphingShape(MaterialShapes.Cookie6Sided, MaterialTheme.colorScheme.primaryContainer, Modifier.size(144.dp)) { Glyph(R.drawable.ic_desktop_windows, Modifier.size(56.dp), MaterialTheme.colorScheme.onPrimaryContainer) }
            Text(str(if (alpine) R.string.no_desktop else R.string.connect_screen), style = MaterialTheme.typography.headlineSmallEmphasized, textAlign = TextAlign.Center)
            Text(str(if (alpine) R.string.no_desktop_text else R.string.connect_screen_text), color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
            if (alpine) {
                Button(onClick = onInstall, shapes = ButtonDefaults.shapesFor(ButtonDefaults.MediumContainerHeight), enabled = machine.network, modifier = Modifier.fillMaxWidth().heightIn(ButtonDefaults.MediumContainerHeight)) { Text(str(R.string.install_desktop)) }
                TextButton(onClick = { attempt++ }, shapes = ButtonDefaults.shapes()) { Text(str(R.string.try_again)) }
            } else {
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(port, { port = it.filter(Char::isDigit).take(5) }, Modifier.weight(1f), label = { Text(str(R.string.machine_port)) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true, shape = MaterialTheme.shapes.large)
                    OutlinedTextField(password, { password = it }, Modifier.weight(1.4f), label = { Text(str(R.string.password)) }, isError = l.password, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), singleLine = true, shape = MaterialTheme.shapes.large)
                }
                val message = if (l.password) str(R.string.password_needed) else l.message
                message?.let { Text(it, color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center) }
                Button(onClick = { attempt++ }, shapes = ButtonDefaults.shapesFor(ButtonDefaults.MediumContainerHeight), enabled = machine.network, modifier = Modifier.fillMaxWidth().heightIn(ButtonDefaults.MediumContainerHeight)) { Text(str(R.string.connect)) }
            }
            if (!machine.network) Note(str(R.string.needs_network)) else if (!alpine) VncSteps(onType)
        }
    }
}

/** Steps to get a desktop in a system the user installed. The commands are only typed, so nothing runs before the user has seen it. */
@Composable private fun VncSteps(onType: (String) -> Unit) = Section(str(R.string.vnc_title)) {
    val context = LocalContext.current; var system by rememberSaveable { mutableStateOf(VncGuide.DEBIAN) }
    Choice(VncGuide.entries.map { it to str(it.label) }, system) { system = it }
    Note(str(R.string.vnc_text))
    val steps = listOf(Triple(R.string.vnc_install, null, system.install), Triple(R.string.vnc_password, str(R.string.vnc_password_text), VncGuide.PASSWORD), Triple(R.string.vnc_start, null, VncGuide.START))
        .map { (title, text, command) -> Triple(str(title), text, command) }
    val icons = listOf(R.drawable.ic_desktop_windows, R.drawable.ic_key, R.drawable.ic_play_arrow); val connect = str(R.string.vnc_connect); val connectText = str(R.string.vnc_connect_text, VncGuide.PORT)
    Rows {
        steps.forEachIndexed { i, (title, text, command) -> action(icons[i], title, text, { IconBtn(R.drawable.ic_content_copy, str(R.string.copy_step, title)) { context.copy(command) } }) { onType(command) } }
        fact(R.drawable.ic_lan, connect, connectText)
    }
}

/** Everything you can do to a running machine, one tap away from both the terminal and the desktop. */
@Composable private fun Controls(session: VmSession, machine: Machine, usage: Usage?, desktop: Boolean, desktopClient: RfbClient?, onClose: () -> Unit, onEdit: () -> Unit, onFull: () -> Unit, onSearch: () -> Unit, onSsh: () -> Unit) = ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
    val context = LocalContext.current; val prefs by Settings.prefs.collectAsState(); val awake by Machines.awake.collectAsState()
    val graceful = machine.managed
    Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp), Arrangement.spacedBy(24.dp)) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
            val tall = Modifier.weight(1f).heightIn(ButtonDefaults.MediumContainerHeight); val shapes = ButtonDefaults.shapesFor(ButtonDefaults.MediumContainerHeight)
            FilledTonalButton(onClick = { onClose(); session.restart() }, shapes = shapes, modifier = tall, contentPadding = PaddingValues(12.dp)) { Glyph(R.drawable.ic_restart_alt); Spacer(Modifier.width(8.dp)); Text(str(R.string.restart), maxLines = 1) }
            Button(onClick = { onClose(); session.shutDown() }, shapes = shapes, modifier = tall, contentPadding = PaddingValues(12.dp)) { Glyph(R.drawable.ic_power_settings_new); Spacer(Modifier.width(8.dp)); Text(str(if (graceful) R.string.shut_down else R.string.power_off), maxLines = 1) }
        }
        if (!graceful) Note(str(R.string.power_off_text))
        usage?.let { u ->
            UsageRow(u)
            if (u.diskTotal > 0 && u.disk.toFloat() / u.diskTotal > .9f) Surface(color = MaterialTheme.colorScheme.errorContainer, shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth().clickable(onClick = onEdit)) {
                Row(Modifier.padding(16.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
                    Glyph(R.drawable.ic_hard_drive, tint = MaterialTheme.colorScheme.onErrorContainer)
                    Column { Text(str(R.string.disk_almost_full), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onErrorContainer); Text(str(R.string.disk_almost_full_text), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onErrorContainer) }
                }
            }
        }
        val terminal = (session.selected.collectAsState().value?.terminal ?: session.terminal).emulator; val newTerminal = str(R.string.new_terminal); val searchTerminal = str(R.string.search_terminal); val sound = str(R.string.sound); val soundText = str(R.string.sound_text)
        val s = listOf(R.string.keep_awake, R.string.keep_awake_text, R.string.edit_machine, R.string.full_screen, R.string.trackpad, R.string.trackpad_text, R.string.paste, R.string.copy_output, R.string.force_off, R.string.force_off_text).map { str(it) }
        Rows {
            toggle(R.drawable.ic_coffee, s[0], s[1], awake) { Machines.setAwake(it) }
            if (desktop) {
                toggle(R.drawable.ic_mouse, s[4], s[5], prefs.trackpad) { on -> Settings.update { copy(trackpad = on) } }
                if (graceful) toggle(R.drawable.ic_volume_up, sound, soundText, prefs.sound) { on -> Settings.update { copy(sound = on) } }
                if (desktopClient != null) action(R.drawable.ic_content_paste, s[6]) { context.clipboard()?.let { desktopClient.clipboard(it) }; onClose() }
                action(R.drawable.ic_fullscreen, s[3], onClick = onFull)
            }
            else { if (usage != null) action(R.drawable.ic_terminal, newTerminal) { session.openShell(); onClose() }; action(R.drawable.ic_visibility, searchTerminal, onClick = onSearch); action(R.drawable.ic_content_paste, s[6]) { context.clipboard()?.let { terminal.paste(it) }; onClose() }; action(R.drawable.ic_content_copy, s[7]) { context.copy(terminal.screen.transcriptText); onClose() } }
            action(R.drawable.ic_edit, s[2], onClick = onEdit)
        }
        if (graceful && usage != null) {
            val customPresets by CustomPresets.presets.collectAsState()
            if (customPresets.isNotEmpty()) Section(str(R.string.run_preset)) {
                Rows { customPresets.forEach { p -> action(R.drawable.ic_terminal, p.name, p.script.lines().firstOrNull()?.take(60)) { onClose(); session.runCustomPreset(p) } } }
            }
            val scope = rememberCoroutineScope()
            var getDialog by remember { mutableStateOf(false) }; var guestPath by remember { mutableStateOf("~/Inbox/") }; var pendingPath by remember { mutableStateOf("") }
            val sendPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
                uri?.let { u ->
                    scope.launch {
                        val res = context.resources
                        val msg = withContext(Dispatchers.IO) { runCatching {
                            val (name, size) = context.contentResolver.query(u, null, null, null, null)!!.use { c ->
                                c.moveToFirst(); (c.getString(c.getColumnIndexOrThrow(OpenableColumns.DISPLAY_NAME)) ?: "file") to c.getLong(c.getColumnIndexOrThrow(OpenableColumns.SIZE))
                            }
                            val input = context.contentResolver.openInputStream(u) ?: throw java.io.IOException(res.getString(R.string.error_open, name))
                            input.use { session.sendFile(name, size, it) }
                        } }
                        Toast.makeText(context, msg.fold({ res.getString(R.string.file_sent, it) }, { it.message ?: res.getString(R.string.file_transfer_failed) }), Toast.LENGTH_LONG).show()
                    }
                }
            }
            val getSaver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { uri ->
                uri?.let { u ->
                    val target = pendingPath
                    scope.launch {
                        val res = context.resources
                        val msg = withContext(Dispatchers.IO) { runCatching {
                            (context.contentResolver.openOutputStream(u, "wt") ?: throw java.io.IOException(target)).use { session.receiveFile(target, it) }
                        } }
                        Toast.makeText(context, msg.fold({ res.getString(R.string.file_received) }, { it.message ?: res.getString(R.string.file_transfer_failed) }), Toast.LENGTH_LONG).show()
                    }
                }
            }
            val f = listOf(R.string.send_file, R.string.send_file_text, R.string.get_file, R.string.get_file_text).map { str(it) }
            Section(str(R.string.files)) {
                Rows {
                    action(R.drawable.ic_upload_file, f[0], f[1]) { sendPicker.launch(arrayOf("*/*")) }
                    action(R.drawable.ic_folder, f[2], f[3]) { getDialog = true }
                }
            }
            if (getDialog) AlertDialog(
                onDismissRequest = { getDialog = false }, icon = { Glyph(R.drawable.ic_folder) }, title = { Text(str(R.string.get_file)) },
                text = { OutlinedTextField(guestPath, { guestPath = it }, Modifier.fillMaxWidth(), label = { Text(str(R.string.guest_file_path)) }, singleLine = true, shape = MaterialTheme.shapes.large) },
                confirmButton = { Button(onClick = { getDialog = false; pendingPath = guestPath.trim(); getSaver.launch(pendingPath.substringAfterLast('/').ifEmpty { "file" }) }, enabled = guestPath.isNotBlank(), shapes = ButtonDefaults.shapes()) { Text(str(R.string.get_file)) } },
                dismissButton = { TextButton(onClick = { getDialog = false }, shapes = ButtonDefaults.shapes()) { Text(str(R.string.cancel)) } },
            )
        }
        if (machine.share != Share.NONE) {
            val title = str(R.string.phone_storage); val text = if (machine.managed) Share.MOUNT else str(R.string.share_manual, Share.COMMAND); val copyLabel = str(R.string.copy)
            Rows { if (machine.managed) fact(R.drawable.ic_folder, title, text) else action(R.drawable.ic_folder, title, text, { Icon(painterResource(R.drawable.ic_content_copy), copyLabel) }) { context.copy(Share.COMMAND) } }
        }
        if (machine.network) Section(str(R.string.connections)) {
            val host = remember(machine.lan) { hostAddress(machine.lan) }; val copyLabel = str(R.string.copy); val none = str(R.string.no_ports); val add = str(R.string.add_port); val ssh = str(R.string.ssh_setup); val sshText = str(R.string.ssh_setup_text)
            val labels = machine.forwards.map { f -> Service.of(f)?.let { str(it.label) } ?: str(R.string.port_pair, f.host, f.guest) }
            Rows {
                machine.forwards.forEachIndexed { i, f ->
                    val address = f.address(host, machine.user); val web = address.startsWith("http")
                    action(Service.of(f)?.icon ?: R.drawable.ic_lan, labels[i], address, { Icon(painterResource(if (web) R.drawable.ic_open_in_new else R.drawable.ic_content_copy), copyLabel) }) { if (web) context.browse(address) else context.copy(address) }
                }
                if (machine.forwards.isEmpty()) action(R.drawable.ic_add, add, none, onClick = onEdit)
                if (graceful && machine.forwards.any { it.guest == 22 }) action(R.drawable.ic_lock, ssh, sshText, onClick = onSsh)
            }
        }
        Section(str(if (desktop) R.string.desktop_size else R.string.text_size)) { if (desktop) DesktopSizeChoice() else TextSizeChoice() }
        if (graceful) Rows { action(R.drawable.ic_stop, s[8], s[9]) { onClose(); session.forceStop() } }
    }
}

@Composable fun TextSizeChoice() { val prefs by Settings.prefs.collectAsState(); Choice(listOf(9, 11, 12, 14, 17).map { it to "$it" }, prefs.fontSize) { Settings.update { copy(fontSize = it) } } }
@Composable fun DesktopSizeChoice() { val prefs by Settings.prefs.collectAsState(); Choice(listOf(125 to str(R.string.small), 175 to str(R.string.medium), 250 to str(R.string.large)), prefs.desktopScale) { Settings.update { copy(desktopScale = it) } } }
