package it.mtreconsulting.vessel.ui

import android.app.Activity
import android.view.WindowInsetsController
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Typography
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import com.materialkolor.PaletteStyle
import com.materialkolor.rememberDynamicColorScheme
import it.mtreconsulting.vessel.R
import it.mtreconsulting.vessel.Settings

/** Each machine picks one of these. Every role is derived from the seed, so contrast always holds. */
enum class Palette(val label: Int, val seed: Color) {
    Tide(R.string.palette_tide, Color(0xFF00798C)), Ember(R.string.palette_ember, Color(0xFFD1495B)), Moss(R.string.palette_moss, Color(0xFF4F7942)),
    Iris(R.string.palette_iris, Color(0xFF6C5CE7)), Amber(R.string.palette_amber, Color(0xFFC77D00)), Orchid(R.string.palette_orchid, Color(0xFFB5489E));
    companion object { fun of(name: String) = entries.find { it.name == name } ?: Tide }
}

private fun flex(weight: Int, round: Float) = Font(
    R.font.google_sans_flex, FontWeight(weight),
    variationSettings = FontVariation.Settings(FontVariation.weight(weight), FontVariation.Setting("ROND", round)),
)
private val Plain = FontFamily(flex(400, 0f), flex(500, 0f), flex(700, 0f))
/** Rounded letterforms echo the rounded shapes. Emphasized styles only. */
private val Round = FontFamily(flex(500, 100f), flex(600, 100f), flex(700, 100f))

private val Type = Typography().run {
    fun TextStyle.p() = copy(fontFamily = Plain)
    fun TextStyle.r() = copy(fontFamily = Round, fontWeight = FontWeight.Bold)
    copy(
        displayLarge.p(), displayMedium.p(), displaySmall.p(), headlineLarge.p(), headlineMedium.p(), headlineSmall.p(),
        titleLarge.p(), titleMedium.p(), titleSmall.p(), bodyLarge.p(), bodyMedium.p(), bodySmall.p(), labelLarge.p(), labelMedium.p(), labelSmall.p(),
        displayLargeEmphasized.r(), displayMediumEmphasized.r(), displaySmallEmphasized.r(), headlineLargeEmphasized.r(), headlineMediumEmphasized.r(), headlineSmallEmphasized.r(),
        titleLargeEmphasized.r(), titleMediumEmphasized.r(), titleSmallEmphasized.r(), bodyLargeEmphasized.r(), bodyMediumEmphasized.r(), bodySmallEmphasized.r(), labelLargeEmphasized.r(), labelMediumEmphasized.r(), labelSmallEmphasized.r(),
    )
}

/** The user's choice of light or dark, or the system's. */
@Composable fun isDark(): Boolean {
    val prefs by Settings.prefs.collectAsState()
    return when (prefs.dark) { 1 -> false; 2 -> true; else -> isSystemInDarkTheme() }
}

@Composable fun VesselTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current; val dark = isDark(); val prefs by Settings.prefs.collectAsState()
    val view = LocalView.current
    SideEffect {
        val light = if (dark) 0 else WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
        (context as? Activity)?.window?.insetsController?.setSystemBarsAppearance(light, WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS)
        view.isForceDarkAllowed = false
    }
    if (prefs.palette.isNotEmpty()) return MachineTheme(Palette.of(prefs.palette), content)
    MaterialExpressiveTheme(
        colorScheme = if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context),
        motionScheme = MotionScheme.expressive(), typography = Type, content = content,
    )
}

@Composable fun MachineTheme(palette: Palette, content: @Composable () -> Unit) = MaterialExpressiveTheme(
    colorScheme = rememberDynamicColorScheme(palette.seed, isDark(), style = PaletteStyle.TonalSpot),
    motionScheme = MotionScheme.expressive(), typography = Type, content = content,
)
