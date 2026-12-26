package it.mtreconsulting.vessel.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.toPath
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.RoundedPolygon
import it.mtreconsulting.vessel.R
import it.mtreconsulting.vessel.vm.Phase

/** A Material shape that morphs, with a spring, whenever [shape] changes. */
@Composable fun MorphingShape(shape: RoundedPolygon, color: Color, modifier: Modifier = Modifier, content: @Composable () -> Unit = {}) {
    var from by remember { mutableStateOf(shape) }
    var to by remember { mutableStateOf(shape) }
    val progress = remember { Animatable(1f) }
    val spec = MaterialTheme.motionScheme.slowSpatialSpec<Float>()
    LaunchedEffect(shape) { if (shape !== to) { from = to; to = shape; progress.snapTo(0f); progress.animateTo(1f, spec) } }
    val morph = remember(from, to) { Morph(from.normalized(), to.normalized()) }
    val path = remember { Path() }
    Box(modifier.drawBehind {
        morph.toPath(progress.value, path)
        path.transform(Matrix().apply { scale(size.width, size.height) })
        rotate((progress.value - 1f) * 60f) { drawPath(path, color) }
    }, Alignment.Center) { content() }
}

/** The machine's state as a shape: calm when off, lively when on. */
@Composable fun StateShape(phase: Phase, size: Dp, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val on = phase is Phase.Running
    val busy = phase.active && !on
    val container by animateColorAsState(
        when { phase is Phase.Failed -> colors.errorContainer; on -> colors.primary; else -> colors.primaryContainer }, MaterialTheme.motionScheme.slowEffectsSpec(), label = "state",
    )
    val content by animateColorAsState(
        when { phase is Phase.Failed -> colors.onErrorContainer; on -> colors.onPrimary; else -> colors.onPrimaryContainer }, MaterialTheme.motionScheme.slowEffectsSpec(), label = "icon",
    )
    val shape = when { phase is Phase.Failed -> MaterialShapes.Triangle; on -> MaterialShapes.Sunny; busy -> MaterialShapes.Circle; else -> MaterialShapes.Cookie6Sided }
    MorphingShape(shape, container, modifier.size(size)) {
        if (busy) LoadingIndicator(Modifier.size(size * .72f), color = content)
        else Icon(painterResource(R.drawable.ic_computer), null, Modifier.size(size * .38f), tint = content)
    }
}
