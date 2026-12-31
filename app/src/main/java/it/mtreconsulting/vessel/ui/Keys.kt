package it.mtreconsulting.vessel.ui

import android.view.KeyEvent
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import it.mtreconsulting.vessel.Prefs
import it.mtreconsulting.vessel.R
import it.mtreconsulting.vessel.Settings

/** Anything that takes typing: the terminal and the desktop. Ctrl and Alt apply to the next key only. */
interface KeySink {
    var ctrl: Boolean
    var alt: Boolean
    fun key(code: Int, mods: Int = 0): Boolean
    fun type(text: String)
    fun showKeyboard()
}

/** [cap] is a string resource or 0 when [literal] is shown directly. */
internal class Key(val cap: Int, val code: Int, val name: Int? = null, val number: Int = 0, val literal: String? = null, val send: String? = null)
private const val CTRL = -1
private const val ALT = -2
/** Types [send] or its own cap. */
private const val SYMBOL = 0

internal fun parseKeys(spec: String): List<Key> = spec.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.flatMap { token ->
    when (val upper = token.uppercase()) {
        "ESC" -> listOf(Key(R.string.cap_esc, KeyEvent.KEYCODE_ESCAPE))
        "TAB" -> listOf(Key(R.string.cap_tab, KeyEvent.KEYCODE_TAB))
        "CTRL" -> listOf(Key(R.string.cap_ctrl, CTRL))
        "ALT" -> listOf(Key(R.string.cap_alt, ALT))
        "LEFT" -> listOf(Key(R.string.cap_left, KeyEvent.KEYCODE_DPAD_LEFT, R.string.key_left))
        "UP" -> listOf(Key(R.string.cap_up, KeyEvent.KEYCODE_DPAD_UP, R.string.key_up))
        "DOWN" -> listOf(Key(R.string.cap_down, KeyEvent.KEYCODE_DPAD_DOWN, R.string.key_down))
        "RIGHT" -> listOf(Key(R.string.cap_right, KeyEvent.KEYCODE_DPAD_RIGHT, R.string.key_right))
        "HOME" -> listOf(Key(R.string.cap_home, KeyEvent.KEYCODE_MOVE_HOME))
        "END" -> listOf(Key(R.string.cap_end, KeyEvent.KEYCODE_MOVE_END))
        "PGUP" -> listOf(Key(R.string.cap_page_up, KeyEvent.KEYCODE_PAGE_UP))
        "PGDN" -> listOf(Key(R.string.cap_page_down, KeyEvent.KEYCODE_PAGE_DOWN))
        "DEL" -> listOf(Key(R.string.cap_delete, KeyEvent.KEYCODE_FORWARD_DEL))
        "F1-F12" -> (1..12).map { Key(R.string.cap_function, KeyEvent.KEYCODE_F1 + it - 1, number = it) }
        else -> when {
            upper.startsWith("F") && upper.drop(1).toIntOrNull() in 1..12 -> {
                val n = upper.drop(1).toInt(); listOf(Key(R.string.cap_function, KeyEvent.KEYCODE_F1 + n - 1, number = n))
            }
            upper.length == 2 && upper[0] == '^' && upper[1] in 'A'..'Z' -> {
                val ctrlChar = (upper[1].code and 0x1f).toChar().toString()
                listOf(Key(0, SYMBOL, literal = upper, send = ctrlChar))
            }
            else -> listOf(Key(0, SYMBOL, literal = token, send = token))
        }
    }
}

/** The keys a phone keyboard lacks, in one scrolling strip, with the keyboard itself always in reach. */
@Composable fun KeyStrip(sink: KeySink?, ctrl: Boolean, alt: Boolean, desktop: Boolean, compact: Boolean = false, modifier: Modifier = Modifier) = Row(modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
    val colors = MaterialTheme.colorScheme
    val prefs by Settings.prefs.collectAsState()
    val keys = remember(prefs.extraKeys, desktop) {
        val base = parseKeys(prefs.extraKeys).ifEmpty { parseKeys(Prefs.DEFAULT_EXTRA_KEYS) }
        if (desktop) listOf(Key(R.string.cap_super, KeyEvent.KEYCODE_META_LEFT)) + base else base
    }
    Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()).padding(vertical = if (compact) 2.dp else 4.dp), Arrangement.spacedBy(4.dp)) {
        keys.forEach { k ->
            val label = k.literal ?: str(k.cap, k.number); val name = k.name?.let { str(it) }; val held = k.code == CTRL && ctrl || k.code == ALT && alt
            Button(
                onClick = { when (k.code) { CTRL -> sink?.ctrl = !ctrl; ALT -> sink?.alt = !alt; SYMBOL -> sink?.type(k.send ?: label); else -> sink?.key(k.code) } },
                shapes = ButtonDefaults.shapes(MaterialTheme.shapes.medium, MaterialTheme.shapes.extraLarge), contentPadding = PaddingValues(horizontal = 10.dp), modifier = Modifier.height(if (compact) 36.dp else 44.dp).widthIn(min = 44.dp).semantics { name?.let { contentDescription = it } },
                colors = ButtonDefaults.buttonColors(if (held) colors.primary else colors.surfaceContainerHighest, if (held) colors.onPrimary else colors.onSurface),
            ) { Text(label, style = MaterialTheme.typography.labelLarge) }
        }
    }
    if (!compact) FilledTonalIconButton(onClick = { sink?.showKeyboard() }, shapes = IconButtonDefaults.shapes(), modifier = Modifier.padding(start = 4.dp).size(48.dp)) { Icon(androidx.compose.ui.res.painterResource(R.drawable.ic_keyboard), str(R.string.keyboard)) }
}
