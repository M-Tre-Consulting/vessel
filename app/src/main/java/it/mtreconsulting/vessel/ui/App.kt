package it.mtreconsulting.vessel.ui

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.SeekableTransitionState
import androidx.compose.animation.core.rememberTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.unit.Dp
import kotlinx.coroutines.CancellationException

/** Screens are plain strings so they survive process death. Anything not listed here is a machine id. */
const val HOME = ""
const val NEW = "new"
const val SETTINGS = "settings"
const val GUIDE = "guide"
const val LEGAL = "legal"
private const val EDIT = "edit:"
private const val LOG = "log:"
private const val BACKUP = "backup:"
private fun parent(screen: String) = when { screen == GUIDE || screen == LEGAL -> SETTINGS; screen.startsWith(EDIT) -> screen.removePrefix(EDIT); screen.startsWith(LOG) -> screen.removePrefix(LOG); screen.startsWith(BACKUP) -> screen.removePrefix(BACKUP); else -> HOME }

val LocalShared = compositionLocalOf<SharedTransitionScope?> { null }
val LocalScreen = compositionLocalOf<AnimatedVisibilityScope?> { null }

/** Container transform: elements with the same key grow into each other between screens. */
fun Modifier.container(key: String, corner: Dp): Modifier = composed {
    val shared = LocalShared.current ?: return@composed this; val screen = LocalScreen.current ?: return@composed this
    val spec = MaterialTheme.motionScheme.defaultSpatialSpec<androidx.compose.ui.geometry.Rect>()
    with(shared) {
        sharedBounds(
            rememberSharedContentState(key), screen, boundsTransform = { _, _ -> spec },
            enter = fadeIn(MaterialTheme.motionScheme.defaultEffectsSpec()), exit = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()),
            resizeMode = SharedTransitionScope.ResizeMode.RemeasureToBounds,
            clipInOverlayDuringTransition = OverlayClip(RoundedCornerShape(corner)),
        )
    }
}

@Composable fun VesselApp(first: String = HOME, request: String? = null, onRequestDone: () -> Unit = {}) = VesselTheme {
    var screen by rememberSaveable { mutableStateOf(first) }
    LaunchedEffect(request) { if (request != null) { screen = request; onRequestDone() } }
    val state = remember { SeekableTransitionState(screen) }
    LaunchedEffect(screen) { if (state.currentState != screen || state.targetState != screen) state.animateTo(screen) }
    PredictiveBackHandler(screen != HOME) { events ->
        try { events.collect { state.seekTo(it.progress * .35f, parent(screen)) }; screen = parent(screen) }
        catch (e: CancellationException) { state.animateTo(screen); throw e }
    }
    val effects = MaterialTheme.motionScheme
    SharedTransitionLayout(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        androidx.compose.runtime.CompositionLocalProvider(LocalShared provides this) {
            rememberTransition(state, "screens").AnimatedContent(
                transitionSpec = { fadeIn(effects.defaultEffectsSpec()) togetherWith fadeOut(effects.fastEffectsSpec()) },
            ) { target ->
                androidx.compose.runtime.CompositionLocalProvider(LocalScreen provides this) {
                    when (target) {
                        HOME -> HomeScreen(onOpen = { screen = it }, onNew = { screen = NEW }, onSettings = { screen = SETTINGS })
                        NEW -> CreateScreen(onClose = { screen = HOME }, onCreated = { screen = it })
                        SETTINGS -> SettingsScreen(onBack = { screen = HOME }, onOpen = { screen = it })
                        GUIDE -> GuideScreen { screen = SETTINGS }
                        LEGAL -> LegalScreen { screen = SETTINGS }
                        else -> if (target.startsWith(BACKUP)) BackupScreen(target.removePrefix(BACKUP)) { screen = parent(target) } else if (target.startsWith(LOG)) LogScreen(target.removePrefix(LOG)) { screen = parent(target) } else if (target.startsWith(EDIT)) EditScreen(target.removePrefix(EDIT)) { screen = parent(target) } else MachineScreen(target, onBack = { screen = HOME }, onEdit = { screen = EDIT + target }, onLog = { screen = LOG + target }, onBackup = { screen = BACKUP + target })
                    }
                }
            }
        }
    }
}
