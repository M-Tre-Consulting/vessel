package it.mtreconsulting.vessel.ui

import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import it.mtreconsulting.vessel.R
import it.mtreconsulting.vessel.vm.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date

/** Copies of a machine: snapshots to go back to, a second machine, or a file to keep somewhere else. */
@Composable fun BackupScreen(id: String, onBack: () -> Unit) {
    val machines by Machines.store.machines.collectAsState(); val machine = machines.find { it.id == id } ?: return
    val context = LocalContext.current; val scope = rememberCoroutineScope()
    val session = remember(id) { Machines.session(id) }; val phase by session.phase.collectAsState(); val problem by session.problem.collectAsState()
    var snapshots by remember { mutableStateOf(emptyList<MachineStore.Snapshot>()) }
    var changes by remember { mutableIntStateOf(0) }
    LaunchedEffect(phase.active, changes) { snapshots = withContext(Dispatchers.IO) { Machines.store.listSnapshots(id) } }
    var restore by remember { mutableStateOf<MachineStore.Snapshot?>(null) }; var delete by remember { mutableStateOf<MachineStore.Snapshot?>(null) }
    var taking by remember { mutableStateOf(false) }; var label by remember { mutableStateOf("") }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri -> uri?.let { Machines.export(id, it) } }
    val format = remember { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT) }
    val idle = !phase.active; val ready = machine.installed || !machine.managed

    MachineTheme(Palette.of(machine.palette)) {
        Scaffold(topBar = { TopAppBar(title = { Text(str(R.string.backup)) }, navigationIcon = { IconBtn(R.drawable.ic_arrow_back, str(R.string.back), onClick = onBack) }) }) { padding ->
            Column(Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(16.dp), Arrangement.spacedBy(28.dp)) {
                AnimatedVisibility(phase.active) { (phase as? Phase.Preparing)?.let { Working(it) { session.shutDown() } } ?: Note(str(R.string.backup_running)) }
                problem?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                if (!ready) Note(str(R.string.backup_not_ready))
                Section(str(R.string.snapshots)) {
                    Note(str(R.string.snapshots_text))
                    val title = str(R.string.restore_name)
                    if (snapshots.isNotEmpty()) Rows { snapshots.forEach { s ->
                        val date = format.format(Date(s.id)); val size = Formatter.formatShortFileSize(context, s.size)
                        val titleText = s.name.ifEmpty { date }; val subText = if (s.name.isNotEmpty()) "$date · $size" else size
                        action(R.drawable.ic_history, titleText, subText, {
                            IconBtn(R.drawable.ic_delete, str(R.string.delete_snapshot, titleText)) { delete = s }
                        }) { if (idle) restore = s }
                    } }
                    if (snapshots.isNotEmpty()) Note(title)
                    Button(onClick = { label = ""; taking = true }, enabled = idle && ready, shapes = ButtonDefaults.shapesFor(ButtonDefaults.MediumContainerHeight), modifier = Modifier.fillMaxWidth().heightIn(ButtonDefaults.MediumContainerHeight)) {
                        Glyph(R.drawable.ic_photo_camera); Spacer(Modifier.width(8.dp)); Text(str(R.string.take_snapshot), style = MaterialTheme.typography.titleMediumEmphasized)
                    }
                }
                Section(str(R.string.copies)) {
                    val copy = str(R.string.copy_name, machine.name); val t = listOf(R.string.duplicate, R.string.duplicate_text, R.string.export, R.string.export_text).map { str(it) }
                    val file = "${machine.name.replace(Regex("[^\\p{L}\\p{N} ._-]"), "_")}.vessel"
                    Rows {
                        action(R.drawable.ic_content_copy, t[0], t[1]) { if (idle && ready) Machines.duplicate(id, copy.take(40)) }
                        action(R.drawable.ic_upload_file, t[2], t[3]) { if (idle && ready) export.launch(file) }
                    }
                }
            }
        }
        if (taking) AlertDialog(
            onDismissRequest = { taking = false }, icon = { Glyph(R.drawable.ic_photo_camera) }, title = { Text(str(R.string.take_snapshot)) },
            text = { OutlinedTextField(label, { label = it.take(60) }, Modifier.fillMaxWidth(), label = { Text(str(R.string.snapshot_label)) }, placeholder = { Text(str(R.string.snapshot_label_hint)) }, singleLine = true, shape = MaterialTheme.shapes.large) },
            confirmButton = { Button(onClick = { taking = false; Machines.takeSnapshot(id, label) }, shapes = ButtonDefaults.shapes()) { Text(str(R.string.take_snapshot)) } },
            dismissButton = { TextButton(onClick = { taking = false }, shapes = ButtonDefaults.shapes()) { Text(str(R.string.cancel)) } },
        )
        restore?.let { s -> Confirm(R.drawable.ic_history, str(R.string.restore_title), str(R.string.restore_text, s.name.ifEmpty { format.format(Date(s.id)) }), str(R.string.restore), { restore = null }) { Machines.restoreSnapshot(id, s.id) } }
        delete?.let { s -> Confirm(R.drawable.ic_delete, str(R.string.delete_snapshot_title), str(R.string.delete_snapshot_text, s.name.ifEmpty { format.format(Date(s.id)) }), str(R.string.delete), { delete = null }) { scope.launch { withContext(Dispatchers.IO) { Machines.store.deleteSnapshot(id, s.id) }; changes++ } } }
    }
    DisposableEffect(Unit) { onDispose { session.clearProblem() } }
}

@Composable fun Working(phase: Phase.Preparing, onCancel: () -> Unit) = Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(16.dp), Alignment.CenterHorizontally) {
    Text(phase.step, style = MaterialTheme.typography.headlineSmallEmphasized); val p = phase.progress
    if (p != null) LinearWavyProgressIndicator({ p }, Modifier.fillMaxWidth()) else LinearWavyProgressIndicator(Modifier.fillMaxWidth())
    TextButton(onClick = onCancel, shapes = ButtonDefaults.shapes()) { Text(str(R.string.cancel)) }
}

@Composable private fun Confirm(icon: Int, title: String, text: String, action: String, onClose: () -> Unit, onConfirm: () -> Unit) = AlertDialog(
    onDismissRequest = onClose, icon = { Glyph(icon) }, title = { Text(title) }, text = { Text(text) },
    confirmButton = { Button(onClick = { onClose(); onConfirm() }, shapes = ButtonDefaults.shapes(), colors = ButtonDefaults.buttonColors(MaterialTheme.colorScheme.error, MaterialTheme.colorScheme.onError)) { Text(action) } },
    dismissButton = { TextButton(onClick = onClose, shapes = ButtonDefaults.shapes()) { Text(str(R.string.cancel)) } },
)
