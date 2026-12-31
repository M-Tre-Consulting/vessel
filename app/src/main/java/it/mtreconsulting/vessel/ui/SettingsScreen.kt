package it.mtreconsulting.vessel.ui

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import it.mtreconsulting.vessel.Prefs
import it.mtreconsulting.vessel.R
import it.mtreconsulting.vessel.Settings
import it.mtreconsulting.vessel.TerminalTheme
import it.mtreconsulting.vessel.Updates
import it.mtreconsulting.vessel.vm.CustomPreset
import it.mtreconsulting.vessel.vm.CustomPresets
import it.mtreconsulting.vessel.vm.SshKey
import org.json.JSONObject
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Year

private fun android.content.Context.addTile() = getSystemService(android.app.StatusBarManager::class.java).requestAddTileService(it.mtreconsulting.vessel.MachineTile.component(this), getString(R.string.app_name), android.graphics.drawable.Icon.createWithResource(this, R.drawable.ic_vessel), mainExecutor) { }

const val SITE = "https://mtre-consulting.it"

@Composable private fun Page(title: String, onBack: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    Scaffold(Modifier.nestedScroll(scroll.nestedScrollConnection), topBar = { LargeFlexibleTopAppBar(title = { Text(title) }, navigationIcon = { IconBtn(R.drawable.ic_arrow_back, str(R.string.back), onClick = onBack) }, scrollBehavior = scroll) }) { padding ->
        Column(Modifier.verticalScroll(rememberScrollState()).padding(padding).padding(16.dp, 8.dp, 16.dp, 24.dp), Arrangement.spacedBy(28.dp), content = content)
    }
}

@Composable fun SettingsScreen(onBack: () -> Unit, onOpen: (String) -> Unit) = Page(str(R.string.settings), onBack) {
    val context = LocalContext.current; val prefs by Settings.prefs.collectAsState(); val update by Updates.available.collectAsState(); val scope = rememberCoroutineScope()
    var battery by remember { mutableStateOf(context.ignoresBattery()) }
    LaunchedEffect(Unit) { while (true) { battery = context.ignoresBattery(); delay(1000) } }
    Section(str(R.string.appearance)) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
            Swatch(MaterialTheme.colorScheme.primary.takeIf { prefs.palette.isEmpty() } ?: MaterialTheme.colorScheme.outline, str(R.string.palette_system), prefs.palette.isEmpty(), R.drawable.ic_palette) { Settings.update { copy(palette = "") } }
            Palette.entries.forEach { p -> Swatch(p.seed, str(p.label), prefs.palette == p.name) { Settings.update { copy(palette = p.name) } } }
        }
        Note(if (prefs.palette.isEmpty()) str(R.string.palette_system_text) else str(Palette.of(prefs.palette).label))
        Choice(listOf(0 to str(R.string.theme_system), 1 to str(R.string.theme_light), 2 to str(R.string.theme_dark)), prefs.dark) { Settings.update { copy(dark = it) } }
    }
    Section(str(R.string.running_machines)) {
        val t = listOf(R.string.keep_awake_default, R.string.keep_awake_default_text, R.string.battery, R.string.tile, R.string.tile_text).map { str(it) }; val state = str(if (battery) R.string.battery_ok else R.string.battery_text)
        Rows { toggle(R.drawable.ic_coffee, t[0], t[1], prefs.keepAwake) { Settings.update { copy(keepAwake = it) } }; action(R.drawable.ic_battery_full, t[2], state) { if (!battery) context.askBattery() }; action(R.drawable.ic_bolt, t[3], t[4]) { context.addTile() } }
    }
    SshKeySection()
    CustomPresetsSection()
    Section(str(R.string.terminal_text_size)) { TextSizeChoice() }
    Section(str(R.string.terminal_theme)) {
        val current = TerminalTheme.of(prefs.terminalTheme)
        Choice(TerminalTheme.entries.map { it to str(it.label) }, current) { Settings.update { copy(terminalTheme = it.name) } }
    }
    ExtraKeysSection()
    Section(str(R.string.desktop_size)) {
        DesktopSizeChoice(); val a = str(R.string.trackpad); val b = str(R.string.trackpad_text)
        Rows { toggle(R.drawable.ic_mouse, a, b, prefs.trackpad) { Settings.update { copy(trackpad = it) } } }
    }
    Section(str(R.string.about)) {
        var checked by remember { mutableStateOf<Int?>(null) }
        val t = listOf(R.string.guide, R.string.guide_text, R.string.updates, R.string.updates_text, R.string.check_now, R.string.legal).map { str(it) }
        val status = update?.let { str(R.string.update_available, it) } ?: checked?.let { str(it) } ?: str(R.string.version, Updates.current(context))
        Rows {
            action(R.drawable.ic_school, t[0], t[1]) { onOpen(GUIDE) }
            toggle(R.drawable.ic_update, t[2], t[3], prefs.updates) { Settings.update { copy(updates = it) } }
            action(R.drawable.ic_info, t[4], status, if (update != null) ({ Glyph(R.drawable.ic_open_in_new) }) else null) { if (update != null) context.browse(Updates.PAGE) else { checked = R.string.checking; scope.launch { checked = if (Updates.check(context)) R.string.up_to_date else R.string.error_github } } }
            action(R.drawable.ic_lock, t[5]) { onOpen(LEGAL) }
        }
    }
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Row(Modifier.clip(MaterialTheme.shapes.small).clickable { context.browse(SITE) }.heightIn(48.dp).padding(horizontal = 8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { Image(painterResource(R.drawable.mtre_logo), null, Modifier.size(20.dp)); Text(str(R.string.company), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        Box(Modifier.clip(MaterialTheme.shapes.small).clickable { onOpen(LEGAL) }.heightIn(48.dp).padding(horizontal = 8.dp), Alignment.Center) { Text(str(R.string.copyright_year, "${Year.now()}"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

@Composable private fun SshKeySection() {
    val context = LocalContext.current; val prefs by Settings.prefs.collectAsState()
    var edit by remember { mutableStateOf(false) }; var draft by remember { mutableStateOf("") }; var privateKey by remember { mutableStateOf<String?>(null) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { runCatching { context.contentResolver.openInputStream(it)?.bufferedReader()?.readText() }.getOrNull()?.let { text -> draft = SshKey.normalize(text) } }
    }
    val savePrivate = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        uri?.let { u -> privateKey?.let { key -> runCatching { context.contentResolver.openOutputStream(u)?.use { it.write(key.toByteArray()) } } } }
    }
    Section(str(R.string.ssh_key)) {
        val summary = SshKey.summary(prefs.sshKey).ifEmpty { str(R.string.ssh_key_none) }
        val title = str(R.string.ssh_key_public)
        Rows { action(R.drawable.ic_key, title, summary) { draft = prefs.sshKey; edit = true } }
        Note(str(R.string.ssh_key_text))
    }
    if (edit) AlertDialog(
        onDismissRequest = { edit = false }, icon = { Glyph(R.drawable.ic_key) }, title = { Text(str(R.string.ssh_key)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(draft, { draft = it }, Modifier.fillMaxWidth(), label = { Text(str(R.string.ssh_key_public)) }, placeholder = { Text("ssh-ed25519 AAAA...") }, minLines = 2, maxLines = 4, isError = draft.isNotBlank() && !SshKey.isValid(draft), shape = MaterialTheme.shapes.large)
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(onClick = { pick.launch(arrayOf("*/*")) }, shapes = ButtonDefaults.shapes(), modifier = Modifier.weight(1f)) { Text(str(R.string.ssh_key_import), maxLines = 1) }
                    FilledTonalButton(onClick = { val (pub, priv) = SshKey.generate(); draft = pub; privateKey = priv }, shapes = ButtonDefaults.shapes(), modifier = Modifier.weight(1f)) { Text(str(R.string.ssh_key_generate), maxLines = 1) }
                }
            }
        },
        confirmButton = { Button(onClick = { Settings.update { copy(sshKey = SshKey.normalize(draft)) }; edit = false }, enabled = draft.isBlank() || SshKey.isValid(draft), shapes = ButtonDefaults.shapes()) { Text(str(R.string.save)) } },
        dismissButton = { TextButton(onClick = { edit = false }, shapes = ButtonDefaults.shapes()) { Text(str(R.string.cancel)) } },
    )
    privateKey?.let { priv ->
        AlertDialog(
            onDismissRequest = { privateKey = null }, icon = { Glyph(R.drawable.ic_key) }, title = { Text(str(R.string.ssh_key_private_title)) },
            text = { Text(str(R.string.ssh_key_private_text)) },
            confirmButton = { Button(onClick = { savePrivate.launch("id_ed25519") }, shapes = ButtonDefaults.shapes()) { Text(str(R.string.ssh_key_save_private)) } },
            dismissButton = { TextButton(onClick = { context.copy(priv); privateKey = null }, shapes = ButtonDefaults.shapes()) { Text(str(R.string.copy)) } },
        )
    }
}

@Composable private fun CustomPresetsSection() {
    val context = LocalContext.current; val presets by CustomPresets.presets.collectAsState()
    var editing by remember { mutableStateOf<CustomPreset?>(null) }; var creating by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }; var script by remember { mutableStateOf("") }
    var exporting by remember { mutableStateOf<CustomPreset?>(null) }
    val importPreset = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { runCatching { context.contentResolver.openInputStream(it)?.bufferedReader()?.readText() }.getOrNull()?.let { text ->
            runCatching { CustomPresets.save(CustomPreset.fromJson(JSONObject(text))) }
        } }
    }
    val exportPreset = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        uri?.let { u -> exporting?.let { p -> runCatching { context.contentResolver.openOutputStream(u)?.use { it.write(p.toJson().toString(2).toByteArray()) } } } }
        exporting = null
    }
    Section(str(R.string.custom_presets)) {
        val addTitle = str(R.string.custom_preset_add); val importTitle = str(R.string.custom_preset_import)
        val exportLabel = str(R.string.export); val deleteLabel = str(R.string.delete)
        Rows {
            presets.forEach { p ->
                action(R.drawable.ic_terminal, p.name, p.script.lines().firstOrNull()?.take(60), {
                    Row {
                        IconBtn(R.drawable.ic_share, exportLabel) { exporting = p; exportPreset.launch("${p.name.replace(Regex("[^\\p{L}\\p{N}_-]"), "_")}.json") }
                        IconBtn(R.drawable.ic_delete, deleteLabel) { CustomPresets.delete(p.id) }
                    }
                }) { editing = p; name = p.name; script = p.script }
            }
            action(R.drawable.ic_add, addTitle) { editing = null; name = ""; script = "vessel-install "; creating = true }
            action(R.drawable.ic_upload_file, importTitle) { importPreset.launch(arrayOf("application/json", "*/*")) }
        }
        Note(str(R.string.custom_presets_text))
    }
    if (creating || editing != null) AlertDialog(
        onDismissRequest = { creating = false; editing = null }, icon = { Glyph(R.drawable.ic_terminal) },
        title = { Text(str(if (editing != null) R.string.custom_preset_edit else R.string.custom_preset_add)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(name, { name = it.take(40) }, Modifier.fillMaxWidth(), label = { Text(str(R.string.name)) }, singleLine = true, shape = MaterialTheme.shapes.large)
                OutlinedTextField(script, { script = it }, Modifier.fillMaxWidth(), label = { Text(str(R.string.custom_preset_script)) }, minLines = 4, maxLines = 8, shape = MaterialTheme.shapes.large)
            }
        },
        confirmButton = {
            Button(onClick = {
                val base = editing
                CustomPresets.save(if (base != null) base.copy(name = name.trim(), script = script) else CustomPreset(name = name.trim(), script = script))
                creating = false; editing = null
            }, enabled = name.isNotBlank() && script.isNotBlank(), shapes = ButtonDefaults.shapes()) { Text(str(R.string.save)) }
        },
        dismissButton = { TextButton(onClick = { creating = false; editing = null }, shapes = ButtonDefaults.shapes()) { Text(str(R.string.cancel)) } },
    )
}

@Composable private fun ExtraKeysSection() {
    val prefs by Settings.prefs.collectAsState()
    var edit by remember { mutableStateOf(false) }; var draft by remember { mutableStateOf("") }
    Section(str(R.string.extra_keys)) {
        val title = str(R.string.extra_keys_edit)
        Rows { action(R.drawable.ic_keyboard, title, prefs.extraKeys) { draft = prefs.extraKeys; edit = true } }
        Note(str(R.string.extra_keys_text))
    }
    if (edit) AlertDialog(
        onDismissRequest = { edit = false }, icon = { Glyph(R.drawable.ic_keyboard) }, title = { Text(str(R.string.extra_keys)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(draft, { draft = it }, Modifier.fillMaxWidth(), label = { Text(str(R.string.extra_keys)) }, minLines = 2, maxLines = 4, shape = MaterialTheme.shapes.large)
                Note(str(R.string.extra_keys_hint))
            }
        },
        confirmButton = { Button(onClick = { Settings.update { copy(extraKeys = draft.trim().ifEmpty { Prefs.DEFAULT_EXTRA_KEYS }) }; edit = false }, shapes = ButtonDefaults.shapes()) { Text(str(R.string.save)) } },
        dismissButton = { TextButton(onClick = { draft = Prefs.DEFAULT_EXTRA_KEYS }, shapes = ButtonDefaults.shapes()) { Text(str(R.string.extra_keys_reset)) } },
    )
}

private val TOPICS = listOf(
    Triple(R.drawable.ic_play_arrow, R.string.guide_first, R.string.guide_first_text), Triple(R.drawable.ic_desktop_windows, R.string.guide_desktop, R.string.guide_desktop_text),
    Triple(R.drawable.ic_key, R.string.guide_ssh, R.string.guide_ssh_text), Triple(R.drawable.ic_lan, R.string.guide_ports, R.string.guide_ports_text),
    Triple(R.drawable.ic_hard_drive, R.string.guide_iso, R.string.guide_iso_text), Triple(R.drawable.ic_history, R.string.guide_backup, R.string.guide_backup_text), Triple(R.drawable.ic_computer, R.string.guide_windows, R.string.guide_windows_text),
    Triple(R.drawable.ic_touch_app, R.string.guide_gestures, R.string.guide_gestures_text), Triple(R.drawable.ic_coffee, R.string.guide_awake, R.string.guide_awake_text),
)
@Composable fun GuideScreen(onBack: () -> Unit) = Page(str(R.string.guide), onBack) {
    var open by remember { mutableIntStateOf(0) }
    Rows {
        TOPICS.forEachIndexed { i, (icon, title, text) ->
            row { shapes ->
                val turn by androidx.compose.animation.core.animateFloatAsState(if (open == i) 180f else 0f, MaterialTheme.motionScheme.defaultSpatialSpec(), label = "arrow")
                SegmentedListItem(onClick = { open = if (open == i) -1 else i }, shapes = shapes, leadingContent = { Glyph(icon) }, trailingContent = { Glyph(R.drawable.ic_expand_more, Modifier.rotate(turn)) }, colors = ListItemDefaults.segmentedColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)) {
                    Column { Text(str(title)); AnimatedVisibility(open == i) { Note(str(text), Modifier.padding(top = 8.dp)) } }
                }
            }
        }
    }
}

/** The last start in detail, ready to copy or share when something went wrong. */
@Composable fun LogScreen(id: String, onBack: () -> Unit) {
    val context = LocalContext.current; val file = remember { it.mtreconsulting.vessel.vm.Machines.session(id).logFile }
    var lines by remember { mutableStateOf(emptyList<String>()) }
    LaunchedEffect(Unit) { while (true) { lines = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { file.readLines() }.getOrDefault(emptyList()) }; delay(2000) } }
    Scaffold(topBar = {
        TopAppBar(title = { Text(str(R.string.log)) }, navigationIcon = { IconBtn(R.drawable.ic_arrow_back, str(R.string.back), onClick = onBack) }, actions = {
            IconBtn(R.drawable.ic_content_copy, str(R.string.copy)) { context.copy(lines.joinToString("\n")) }
            IconBtn(R.drawable.ic_share, str(R.string.share)) { context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, lines.joinToString("\n")), null)) }
        })
    }) { padding ->
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp, padding.calculateTopPadding(), 16.dp, padding.calculateBottomPadding() + 16.dp)) {
            items(lines) { Text(it, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, color = if (" E/" in it || "failed" in it) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface) }
        }
    }
}

@Composable fun LegalScreen(onBack: () -> Unit) = Page(str(R.string.legal), onBack) {
    val context = LocalContext.current; val year = "${Year.now()}"
    Row(Modifier, Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
        Image(painterResource(R.drawable.mtre_logo), null, Modifier.size(56.dp))
        Column { Text(str(R.string.app_name), style = MaterialTheme.typography.titleLargeEmphasized); Note(str(R.string.version, Updates.current(context))); Note(str(R.string.copyright_full, year)) }
    }
    Section(str(R.string.privacy)) { listOf(R.string.privacy_1, R.string.privacy_2, R.string.privacy_3, R.string.privacy_4).forEach { Note(str(it)) } }
    Section(str(R.string.controller)) { Note(str(R.string.controller_text)) }
    Section(str(R.string.license)) { Note(str(R.string.license_text)); Note(str(R.string.third_party)) }
    Section(str(R.string.contacts)) { val mail = str(R.string.email); Rows { action(R.drawable.ic_public, SITE.removePrefix("https://")) { context.browse(SITE) }; action(R.drawable.ic_open_in_new, mail) { context.browse("mailto:$mail") } } }
    Note(str(R.string.privacy_date))
}
