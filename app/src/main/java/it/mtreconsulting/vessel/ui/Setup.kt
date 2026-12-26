package it.mtreconsulting.vessel.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings as SystemSettings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.RoundedPolygon
import it.mtreconsulting.vessel.R
import it.mtreconsulting.vessel.Settings
import it.mtreconsulting.vessel.shizuku.ShizukuGrant
import it.mtreconsulting.vessel.vm.VmPermissions
import kotlinx.coroutines.delay
import rikka.shizuku.Shizuku
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private const val SHIZUKU = "moe.shizuku.privileged.api"

/** [around] are the icons that spring out of the big shape. */
private class Step(val title: Int, val text: Int, val shape: RoundedPolygon, val icon: Int?, val around: List<Int> = emptyList())
private const val PERMISSION = 4
private val STEPS = listOf(
    Step(R.string.setup_welcome, R.string.setup_welcome_text, MaterialShapes.Cookie12Sided, null),
    Step(R.string.setup_systems, R.string.setup_systems_text, MaterialShapes.Cookie6Sided, R.drawable.ic_vessel, listOf(R.drawable.ic_terminal, R.drawable.ic_hard_drive, R.drawable.ic_developer_board)),
    Step(R.string.setup_control, R.string.setup_control_text, MaterialShapes.Clover4Leaf, R.drawable.ic_tune, listOf(R.drawable.ic_terminal, R.drawable.ic_desktop_windows, R.drawable.ic_keyboard)),
    Step(R.string.setup_connect, R.string.setup_connect_text, MaterialShapes.Sunny, R.drawable.ic_lan, listOf(R.drawable.ic_key, R.drawable.ic_visibility, R.drawable.ic_public)),
    Step(R.string.setup_permission, R.string.setup_permission_text, MaterialShapes.Cookie9Sided, R.drawable.ic_lock),
    Step(R.string.setup_awake, R.string.setup_awake_text, MaterialShapes.Flower, R.drawable.ic_coffee),
)

fun Context.ignoresBattery() = getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)
/** Machines run for hours by design, which is what this exemption is for. */
@SuppressLint("BatteryLife") fun Context.askBattery() { runCatching { startActivity(Intent(SystemSettings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName"))) } }

/** Welcome, a short tour, the permission and background settings. With [onlyPermission], just the permission. */
@Composable fun SetupScreen(onlyPermission: Boolean, onDone: () -> Unit) = VesselTheme {
    val context = LocalContext.current; val prefs by Settings.prefs.collectAsState(); val motion = MaterialTheme.motionScheme
    var step by remember { mutableIntStateOf(if (onlyPermission) PERMISSION else prefs.setupStep.coerceIn(STEPS.indices)) }
    fun go(to: Int) { step = to; Settings.update { copy(setupStep = to) } }
    var granted by remember { mutableStateOf(VmPermissions.granted(context)) }
    var running by remember { mutableStateOf(Shizuku.pingBinder()) }
    var working by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var battery by remember { mutableStateOf(context.ignoresBattery()) }
    var notify by remember { mutableStateOf(context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) }
    val askNotify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { notify = it }
    LaunchedEffect(Unit) { while (true) { running = Shizuku.pingBinder(); granted = VmPermissions.granted(context); battery = context.ignoresBattery(); delay(700) } }
    LaunchedEffect(granted) { if (granted && onlyPermission) onDone() }
    val installed = remember(running) { context.packageManager.getLaunchIntentForPackage(SHIZUKU) != null }
    BackHandler(step > 0 && !onlyPermission) { go(step - 1) }
    val page = STEPS[step]

    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.safeDrawingPadding().padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), Arrangement.Center, Alignment.CenterHorizontally) {
                Hero(page, working, granted && step == PERMISSION)
                Spacer(Modifier.height(32.dp))
                AnimatedContent(step, label = "words", transitionSpec = {
                    val d = if (targetState > initialState) 1 else -1
                    slideInHorizontally(motion.defaultSpatialSpec<IntOffset>()) { it / 3 * d } + fadeIn(motion.defaultEffectsSpec()) togetherWith slideOutHorizontally(motion.fastSpatialSpec<IntOffset>()) { -it / 3 * d } + fadeOut(motion.fastEffectsSpec()) using SizeTransform(false)
                }) { s ->
                    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
                        Text(str(STEPS[s].title), style = MaterialTheme.typography.displaySmallEmphasized, textAlign = TextAlign.Center)
                        Text(str(STEPS[s].text), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                        when (s) {
                            0 -> Text(str(R.string.by_company), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.labelLargeEmphasized, color = MaterialTheme.colorScheme.primary)
                            PERMISSION -> if (!granted) PermissionHelp(running, installed, error)
                            STEPS.lastIndex -> {
                                val t = listOf(R.string.notifications, R.string.notifications_text, R.string.battery, R.string.battery_text).map { str(it) }; val done: @Composable () -> Unit = { Glyph(R.drawable.ic_check, tint = MaterialTheme.colorScheme.primary) }
                                Rows {
                                    action(R.drawable.ic_notifications, t[0], t[1], if (notify) done else null) { if (!notify) askNotify.launch(Manifest.permission.POST_NOTIFICATIONS) }
                                    action(R.drawable.ic_battery_full, t[2], t[3], if (battery) done else null) { if (!battery) context.askBattery() }
                                }
                            }
                        }
                    }
                }
            }
            if (!onlyPermission) Dots(step, STEPS.size)
            val label = when {
                step == PERMISSION && !granted -> if (running) R.string.allow_shizuku else if (installed) R.string.start_shizuku else R.string.get_shizuku
                step == STEPS.lastIndex -> R.string.finish; step == 0 -> R.string.get_started; else -> R.string.next
            }
            Button(
                onClick = {
                    error = null
                    if (step == PERMISSION && !granted) when {
                        running -> { working = true; ShizukuGrant.run(context) { r -> working = false; r.onFailure { error = it.message } } }
                        installed -> context.startActivity(context.packageManager.getLaunchIntentForPackage(SHIZUKU))
                        else -> context.browse("https://shizuku.rikka.app/")
                    } else if (step == STEPS.lastIndex) onDone() else go(step + 1)
                },
                shapes = ButtonDefaults.shapesFor(ButtonDefaults.LargeContainerHeight), enabled = !working, modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp).heightIn(ButtonDefaults.LargeContainerHeight),
            ) { AnimatedContent(label, label = "button", transitionSpec = { fadeIn(motion.defaultEffectsSpec()) togetherWith fadeOut(motion.fastEffectsSpec()) }) { Text(str(it), style = MaterialTheme.typography.headlineSmallEmphasized, maxLines = 1) } }
        }
    }
}

/** One shape for the whole wizard. It morphs from step to step while its contents change inside it. */
@Composable private fun Hero(step: Step, working: Boolean, done: Boolean) = Box(Modifier.padding(top = 24.dp).size(300.dp, 272.dp), Alignment.Center) {
    val colors = MaterialTheme.colorScheme; val motion = MaterialTheme.motionScheme
    step.around.forEachIndexed { i, icon -> key(step.title, i) { Satellite(icon, i, step.around.size) } }
    MorphingShape(if (working) MaterialShapes.Circle else if (done) MaterialShapes.Sunny else step.shape, colors.primaryContainer, Modifier.size(232.dp)) {
        AnimatedContent(Triple(step.icon, working, done), label = "hero", contentAlignment = Alignment.Center, transitionSpec = { scaleIn(motion.defaultSpatialSpec(), .4f) + fadeIn(motion.defaultEffectsSpec()) togetherWith scaleOut(motion.fastSpatialSpec(), .4f) + fadeOut(motion.fastEffectsSpec()) using SizeTransform(false) }) { (icon, busy, ok) ->
            when {
                busy -> LoadingIndicator(Modifier.size(150.dp), colors.onPrimaryContainer)
                icon == null -> GrowingTree(Modifier.height(168.dp))
                else -> Glyph(if (ok) R.drawable.ic_check else icon, Modifier.size(96.dp), colors.onPrimaryContainer)
            }
        }
    }
}

@Composable private fun Satellite(icon: Int, index: Int, count: Int) {
    val out = remember { Animatable(0f) }; val spec = MaterialTheme.motionScheme.slowSpatialSpec<Float>(); val colors = MaterialTheme.colorScheme
    LaunchedEffect(Unit) { delay(140L + index * 90L); out.animateTo(1f, spec) }
    val angle = -PI / 2 + (index - (count - 1) / 2f) * PI * .56
    val (box, tint) = when (index % 3) { 0 -> colors.tertiaryContainer to colors.onTertiaryContainer; 1 -> colors.primary to colors.onPrimary; else -> colors.secondaryContainer to colors.onSecondaryContainer }
    Box(Modifier.graphicsLayer { val r = 122.dp.toPx() * out.value; translationX = (cos(angle) * r).toFloat(); translationY = (sin(angle) * r).toFloat(); scaleX = out.value; scaleY = out.value; rotationZ = (1 - out.value) * -90f }.size(68.dp).clip(MaterialTheme.shapes.largeIncreased).background(box), Alignment.Center) { Glyph(icon, Modifier.size(32.dp), tint) }
}

@Composable private fun Dots(step: Int, count: Int) {
    val label = str(R.string.step_of, step + 1, count)
    Row(Modifier.padding(top = 16.dp).clearAndSetSemantics { contentDescription = label }, Arrangement.spacedBy(8.dp)) {
        repeat(count) { i ->
            val width by animateDpAsState(if (i == step) 28.dp else 8.dp, MaterialTheme.motionScheme.defaultSpatialSpec(), label = "dot"); val color by animateColorAsState(if (i <= step) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, MaterialTheme.motionScheme.defaultEffectsSpec(), label = "dot")
            Box(Modifier.size(width.coerceAtLeast(4.dp), 8.dp).clip(CircleShape).background(color))
        }
    }
}

@Composable private fun PermissionHelp(running: Boolean, installed: Boolean, error: String?) {
    val context = LocalContext.current; var adb by remember { mutableStateOf(false) }
    Text(str(if (running) R.string.shizuku_ready else if (installed) R.string.shizuku_stopped else R.string.shizuku_missing), textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    error?.let { Text(it, color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center) }
    TextButton(onClick = { adb = !adb }, shapes = ButtonDefaults.shapes()) { Text(str(R.string.use_computer)) }
    AnimatedVisibility(adb) {
        val command = VmPermissions.ALL.joinToString("\n") { "adb shell pm grant ${context.packageName} $it" }
        Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
            Column(Modifier.padding(16.dp)) {
                Text(command, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                FilledTonalButton(onClick = { context.copy(command) }, shapes = ButtonDefaults.shapes(), modifier = Modifier.padding(top = 12.dp).align(Alignment.End)) { Text(str(R.string.copy)) }
            }
        }
    }
}
