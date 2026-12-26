@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package it.mtreconsulting.vessel.ui

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import it.mtreconsulting.vessel.R
import it.mtreconsulting.vessel.vm.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.UUID

private data class Pick(val uri: Uri, val name: String, val size: Long)
private fun Context.pick(uri: Uri): Pick = contentResolver.query(uri, null, null, null, null)!!.use { c ->
    c.moveToFirst(); Pick(uri, c.getString(c.getColumnIndexOrThrow(OpenableColumns.DISPLAY_NAME)) ?: "file", c.getLong(c.getColumnIndexOrThrow(OpenableColumns.SIZE)))
}

@Composable fun CreateScreen(onClose: () -> Unit, onCreated: (String) -> Unit) {
    val context = LocalContext.current; val res = LocalResources.current; val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf("") }
    var source by remember { mutableStateOf(Source.ALPINE) }
    var palette by remember { mutableStateOf(Palette.entries[Machines.store.machines.value.size % Palette.entries.size]) }
    var memory by remember { mutableIntStateOf(2048) }
    var allCores by remember { mutableStateOf(true) }
    var disk by remember { mutableIntStateOf(16) }
    var network by remember { mutableStateOf(true) }
    var forwards by remember { mutableStateOf(listOf(Forward(Service.SSH.host, Service.SSH.guest))) }
    var lan by remember { mutableStateOf(false) }
    var media by remember { mutableStateOf(listOf<Pick>()) }
    var kernel by remember { mutableStateOf<Pick?>(null) }
    var initrd by remember { mutableStateOf<Pick?>(null) }
    var params by remember { mutableStateOf("console=hvc0 root=/dev/vda rw") }
    var copying by remember { mutableStateOf<Float?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    val ready = copying == null && when (source) { Source.ALPINE -> true; Source.UEFI -> media.isNotEmpty(); Source.KERNEL -> kernel != null }
    val defaultName = when (source) { Source.ALPINE -> str(R.string.alpine); Source.UEFI -> media.firstOrNull()?.name?.substringBeforeLast('.') ?: str(R.string.machine); Source.KERNEL -> str(R.string.source_kernel_short) }

    fun create() {
        val id = UUID.randomUUID().toString().take(8)
        scope.launch {
            error = null; copying = 0f
            try {
                val imports = media.filter { source != Source.ALPINE }.mapIndexed { i, p -> Triple(p, "media$i", p.name.endsWith(".iso", true)) }
                val copies = imports.map { it.first to it.second } + (if (source == Source.KERNEL) listOfNotNull(kernel?.let { it to "kernel" }, initrd?.let { it to "initrd" }) else emptyList())
                withContext(Dispatchers.IO) {
                    val total = copies.sumOf { it.first.size }.coerceAtLeast(1); var done = 0L
                    if (total > context.filesDir.usableSpace) throw IOException(res.getString(R.string.error_space))
                    Machines.store.dir(id).mkdirs()
                    copies.forEach { (pick, file) ->
                        val input = context.contentResolver.openInputStream(pick.uri) ?: throw IOException(res.getString(R.string.error_open, pick.name))
                        input.use { from -> Machines.store.file(id, file).outputStream().use { to ->
                            val buffer = ByteArray(1 shl 18)
                            while (true) { ensureActive(); val n = from.read(buffer); if (n < 0) break; to.write(buffer, 0, n); done += n; copying = (done.toFloat() / total).coerceAtMost(1f) }
                        } }
                    }
                    // The firmware tries drives in order. The new disk goes first, so once a system is installed it wins over the ISO.
                    val drives = (if (disk > 0) listOf(Drive("disk.img", res.getString(R.string.system), sizeGib = disk)) else emptyList()) + imports.map { (p, file, iso) -> Drive(file, p.name, readOnly = iso) }
                    Machines.store.save(Machine(id, name.trim().ifEmpty { defaultName }, source, memory, allCores, drives, network, palette.name, kernelParams = params.trim(), forwards = forwards, lan = lan))
                }
                onCreated(id)
            } catch (e: Exception) {
                withContext(kotlinx.coroutines.NonCancellable + Dispatchers.IO) { Machines.store.delete(id) }
                if (e is CancellationException) throw e
                error = e.message ?: res.getString(R.string.error_create)
            } finally { copying = null }
        }
    }

    MachineTheme(palette) {
        Form(str(R.string.new_machine), onClose, Modifier.container(NEW, 28.dp), bottom = {
            Column {
                error?.let { Text(it, Modifier.padding(bottom = 8.dp), color = MaterialTheme.colorScheme.error) }
                AnimatedContent(copying, contentKey = { it != null }, label = "create") { progress ->
                    if (progress != null) Column { Text(str(R.string.importing), Modifier.padding(bottom = 12.dp), style = MaterialTheme.typography.titleMediumEmphasized); LinearWavyProgressIndicator({ progress }, Modifier.fillMaxWidth()) }
                    else Button(onClick = ::create, enabled = ready, shapes = ButtonDefaults.shapesFor(ButtonDefaults.MediumContainerHeight), modifier = Modifier.fillMaxWidth().heightIn(ButtonDefaults.MediumContainerHeight)) { Text(str(R.string.create), style = MaterialTheme.typography.titleMediumEmphasized) }
                }
            }
        }) {
            Identity(name, defaultName, palette, Phase.Stopped, { name = it }) { palette = it }
            Section(str(R.string.system)) {
                Choice(listOf(Source.ALPINE to str(R.string.alpine), Source.UEFI to str(R.string.source_iso), Source.KERNEL to str(R.string.source_kernel_short)), source) { source = it }
                AnimatedContent(source, label = "source") { s ->
                    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
                        when (s) {
                            Source.ALPINE -> Note(str(R.string.alpine_text))
                            Source.UEFI -> Note(str(R.string.uefi_text))
                            Source.KERNEL -> {
                                Note(str(R.string.kernel_text))
                                FileRow(str(R.string.kernel_file), kernel) { kernel = it }; FileRow(str(R.string.initrd_file), initrd) { initrd = it }
                                OutlinedTextField(params, { params = it }, Modifier.fillMaxWidth(), label = { Text(str(R.string.kernel_params)) }, shape = MaterialTheme.shapes.large)
                            }
                        }
                        if (s != Source.ALPINE) {
                            media.forEach { m -> FileRow(str(if (m.name.endsWith(".iso", true)) R.string.iso_file else R.string.disk_file), m) { new -> media = if (new == null) media - m else media.map { if (it == m) new else it } } }
                            FileRow(str(if (media.isEmpty()) R.string.add_media else R.string.add_another), null) { it?.let { p -> media = media + p } }
                        }
                    }
                }
            }
            Hardware(memory, allCores, { memory = it }) { allCores = it }
            Section(str(R.string.new_disk)) { Choice(listOf(8, 16, 32, 64).map { it to str(R.string.gigabytes, it) } + if (source == Source.ALPINE) emptyList() else listOf(0 to str(R.string.none)), disk) { disk = it }; Note(str(R.string.disk_text)) }
            Devices(network, forwards, lan, { network = it }) { f, l -> forwards = f; lan = l }
        }
    }
}

/** Changes a machine after it was made. Ports apply at once, the rest at the next start. */
@Composable fun EditScreen(id: String, onClose: () -> Unit) {
    val original = remember { Machines.store.get(id) } ?: return
    var m by remember { mutableStateOf(original) }
    val phase by remember { Machines.session(id) }.phase.collectAsState()
    MachineTheme(Palette.of(m.palette)) {
        Form(str(R.string.edit_machine), onClose, bottom = {
            Button(onClick = { Machines.update(m.copy(name = m.name.trim().ifEmpty { original.name }, installed = Machines.store.get(id)?.installed ?: m.installed)); onClose() }, enabled = m != original, shapes = ButtonDefaults.shapesFor(ButtonDefaults.MediumContainerHeight), modifier = Modifier.fillMaxWidth().heightIn(ButtonDefaults.MediumContainerHeight)) { Text(str(R.string.save), style = MaterialTheme.typography.titleMediumEmphasized) }
        }) {
            Identity(m.name, original.name, Palette.of(m.palette), phase, { m = m.copy(name = it) }) { m = m.copy(palette = it.name) }
            if (phase.active) Surface(color = MaterialTheme.colorScheme.tertiaryContainer, shape = MaterialTheme.shapes.large) { Row(Modifier.fillMaxWidth().padding(16.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) { Glyph(R.drawable.ic_info); Text(str(R.string.edit_running)) } }
            Hardware(m.memoryMib, m.allCores, { m = m.copy(memoryMib = it) }) { m = m.copy(allCores = it) }
            Devices(m.network, m.forwards, m.lan, { m = m.copy(network = it) }) { f, lan -> m = m.copy(forwards = f, lan = lan) }
            val media = m.drives.filter { it.readOnly }
            if (media.isNotEmpty()) Section(str(R.string.drives)) {
                val type = str(R.string.iso_file)
                Rows { media.forEach { d -> fact(R.drawable.ic_hard_drive, d.label, type) { IconBtn(R.drawable.ic_close, str(R.string.remove, d.label)) { m = m.copy(drives = m.drives - d) } } } }
                Note(str(R.string.eject_text))
            }
            if (m.source == Source.KERNEL) OutlinedTextField(m.kernelParams, { m = m.copy(kernelParams = it) }, Modifier.fillMaxWidth(), label = { Text(str(R.string.kernel_params)) }, shape = MaterialTheme.shapes.large)
        }
    }
}

/** Page frame for create and edit. While the keyboard is open the button makes room, so the focused field stays in view. */
@Composable private fun Form(title: String, onClose: () -> Unit, modifier: Modifier = Modifier, bottom: @Composable () -> Unit, content: @Composable ColumnScope.() -> Unit) = Scaffold(
    modifier, contentWindowInsets = WindowInsets.safeDrawing,
    topBar = { TopAppBar(title = { Text(title) }, navigationIcon = { IconBtn(R.drawable.ic_close, str(R.string.close), onClick = onClose) }) },
    bottomBar = { if (!WindowInsets.isImeVisible) Box(Modifier.navigationBarsPadding().padding(16.dp)) { bottom() } },
) { padding -> Column(Modifier.padding(padding).consumeWindowInsets(padding).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.spacedBy(28.dp)) { content(); Spacer(Modifier.height(8.dp)) } }

@Composable private fun Identity(name: String, placeholder: String, palette: Palette, phase: Phase, onName: (String) -> Unit, onPalette: (Palette) -> Unit) = Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
    StateShape(phase, 128.dp)
    Row(Modifier.padding(top = 16.dp), Arrangement.spacedBy(4.dp)) { Palette.entries.forEach { p -> Swatch(p.seed, str(p.label), p == palette) { onPalette(p) } } }
    OutlinedTextField(name, { onName(it.take(40)) }, Modifier.fillMaxWidth().padding(top = 12.dp), label = { Text(str(R.string.name)) }, placeholder = { Text(placeholder) }, singleLine = true, shape = MaterialTheme.shapes.large)
}
@Composable private fun Hardware(memory: Int, allCores: Boolean, onMemory: (Int) -> Unit, onCores: (Boolean) -> Unit) {
    Section(str(R.string.memory)) { Choice(listOf(1024, 2048, 4096, 6144).map { it to memoryLabel(it) }, memory, onMemory) }
    Section(str(R.string.processor)) { Choice(listOf(false to str(R.string.one_core), true to str(R.string.all_cores)), allCores, onCores) }
}
@Composable private fun Devices(network: Boolean, forwards: List<Forward>, lan: Boolean, onNetwork: (Boolean) -> Unit, onPorts: (List<Forward>, Boolean) -> Unit) {
    Section(str(R.string.network)) {
        val texts = listOf(R.string.internet, R.string.network_text).map { str(it) }
        Rows { toggle(R.drawable.ic_lan, texts[0], texts[1], network, onNetwork) }
    }
    AnimatedVisibility(network) { Section(str(R.string.ports)) { Note(str(R.string.ports_text)); PortsEditor(forwards, lan, onPorts) } }
}

@Composable private fun FileRow(label: String, pick: Pick?, onPick: (Pick?) -> Unit) {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let { onPick(context.pick(it)) } }
    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.fillMaxWidth().clickable { launcher.launch(arrayOf("*/*")) }) {
        Row(Modifier.padding(16.dp, 8.dp, 8.dp, 8.dp).heightIn(48.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
            Icon(painterResource(if (pick == null) R.drawable.ic_add else R.drawable.ic_hard_drive), null, tint = MaterialTheme.colorScheme.primary)
            Column(Modifier.weight(1f)) { Text(pick?.name ?: label, style = MaterialTheme.typography.bodyLarge); if (pick != null) Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            if (pick != null) IconButton(onClick = { onPick(null) }, shapes = IconButtonDefaults.shapes()) { Icon(painterResource(R.drawable.ic_close), str(R.string.remove, pick.name)) }
        }
    }
}
