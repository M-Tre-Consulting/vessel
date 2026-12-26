package it.mtreconsulting.vessel.ui

import android.animation.ValueAnimator
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import it.mtreconsulting.vessel.R
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.sin

/** Part of the M-Tre logo. Position and size are fractions of the logo; [px], [py] is where it grows from, in fractions of the part. */
private class Part(val image: Int, val x: Float, val y: Float, val w: Float, val h: Float, val px: Float, val py: Float, val turn: Float, val wait: Long, val floats: Boolean = false)
private val PARTS = listOf(
    Part(R.drawable.mtre_sage, .0000f, .3377f, .3770f, .2408f, .95f, .95f, -50f, 420),
    Part(R.drawable.mtre_gold, .0692f, .4223f, .3094f, .2321f, 1f, .7f, -60f, 520),
    Part(R.drawable.mtre_teal, .0334f, .0665f, .3887f, .3861f, .95f, 1f, -45f, 600),
    Part(R.drawable.mtre_three, .4779f, .0535f, .5221f, .6305f, .05f, 1f, 45f, 680),
    Part(R.drawable.mtre_sun, .3903f, .0000f, .2135f, .3608f, .2f, 1f, 30f, 780),
    Part(R.drawable.mtre_trunk, .1184f, .3080f, .7098f, .6920f, .4f, 1f, 0f, 0),
    Part(R.drawable.mtre_bud, .3186f, .0166f, .0801f, .1316f, .5f, 3f, -90f, 1000, true),
    Part(R.drawable.mtre_sprig, .8766f, .2104f, .1234f, .0817f, -1.5f, 1.5f, 90f, 1080, true),
)

/** The M-Tre logo, growing: first the trunk, then every leaf from its branch. */
@Composable fun GrowingTree(modifier: Modifier = Modifier) {
    val still = remember { !ValueAnimator.areAnimatorsEnabled() }
    val name = str(R.string.company)
    val breeze by rememberInfiniteTransition(label = "breeze").animateFloat(0f, 1f, infiniteRepeatable(tween(5200, easing = LinearEasing), RepeatMode.Restart), label = "breeze")
    BoxWithConstraints(modifier.aspectRatio(.867f).semantics { contentDescription = name }) {
        val w = maxWidth; val h = maxHeight
        PARTS.forEachIndexed { i, p ->
            val grown = remember { Animatable(if (still) 1f else 0f) }; val shown = remember { Animatable(if (still) 1f else 0f) }
            LaunchedEffect(Unit) { delay(p.wait); launch { shown.animateTo(1f, tween(160)) }; grown.animateTo(1f, spring(if (p.turn == 0f) .8f else .5f, if (p.turn == 0f) 90f else 130f)) }
            Image(painterResource(p.image), null, Modifier.offset(w * p.x, h * p.y).size(w * p.w, h * p.h).graphicsLayer {
                transformOrigin = TransformOrigin(p.px, p.py); alpha = shown.value; val g = grown.value
                scaleX = if (p.turn == 0f) .6f + .4f * g else g; scaleY = g; rotationZ = p.turn * (1 - g)
                // Only the two loose leaves move afterwards. The others have to keep fitting together.
                if (p.floats && !still) { val s = sin((breeze + i * .37f) * 2 * PI).toFloat(); translationY += s * size.height * .09f; rotationZ += s * 5f }
            }, contentScale = ContentScale.FillBounds)
        }
    }
}
