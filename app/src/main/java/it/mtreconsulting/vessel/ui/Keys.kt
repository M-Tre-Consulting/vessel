package it.mtreconsulting.vessel.ui

import android.view.KeyEvent
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import it.mtreconsulting.vessel.R

/** Anything that takes typing: the terminal and the desktop. Ctrl and Alt apply to the next key only. */
interface KeySink {
    var ctrl: Boolean
    var alt: Boolean
    fun key(code: Int, mods: Int = 0): Boolean
    fun type(text: String)
    fun showKeyboard()
}

/** [cap] is what the key shows, [name] what a screen reader says if that is not clear from the cap. */
private class Key(val cap: Int, val code: Int, val name: Int? = null, val number: Int = 0)
private const val CTRL = -1
private const val ALT = -2
/** Types its own cap. */
private const val SYMBOL = 0
private val KEYS = listOf(
    Key(R.string.cap_esc, KeyEvent.KEYCODE_ESCAPE), Key(R.string.cap_tab, KeyEvent.KEYCODE_TAB), Key(R.string.cap_ctrl, CTRL), Key(R.string.cap_alt, ALT),
    Key(R.string.cap_left, KeyEvent.KEYCODE_DPAD_LEFT, R.string.key_left), Key(R.string.cap_up, KeyEvent.KEYCODE_DPAD_UP, R.string.key_up), Key(R.string.cap_down, KeyEvent.KEYCODE_DPAD_DOWN, R.string.key_down), Key(R.string.cap_right, KeyEvent.KEYCODE_DPAD_RIGHT, R.string.key_right),
    Key(R.string.cap_slash, SYMBOL), Key(R.string.cap_minus, SYMBOL), Key(R.string.cap_pipe, SYMBOL), Key(R.string.cap_tilde, SYMBOL),
    Key(R.string.cap_home, KeyEvent.KEYCODE_MOVE_HOME), Key(R.string.cap_end, KeyEvent.KEYCODE_MOVE_END), Key(R.string.cap_page_up, KeyEvent.KEYCODE_PAGE_UP), Key(R.string.cap_page_down, KeyEvent.KEYCODE_PAGE_DOWN), Key(R.string.cap_delete, KeyEvent.KEYCODE_FORWARD_DEL),
) + (1..12).map { Key(R.string.cap_function, KeyEvent.KEYCODE_F1 + it - 1, number = it) }

/** The keys a phone keyboard lacks, in one scrolling strip, with the keyboard itself always in reach. */
@Composable fun KeyStrip(sink: KeySink?, ctrl: Boolean, alt: Boolean, desktop: Boolean, compact: Boolean = false, modifier: Modifier = Modifier) = Row(modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()).padding(vertical = if (compact) 2.dp else 4.dp), Arrangement.spacedBy(4.dp)) {
        (if (desktop) listOf(Key(R.string.cap_super, KeyEvent.KEYCODE_META_LEFT)) + KEYS else KEYS).forEach { k ->
            val label = str(k.cap, k.number); val name = k.name?.let { str(it) }; val held = k.code == CTRL && ctrl || k.code == ALT && alt
            Button(
                onClick = { when (k.code) { CTRL -> sink?.ctrl = !ctrl; ALT -> sink?.alt = !alt; SYMBOL -> sink?.type(label); else -> sink?.key(k.code) } },
                shapes = ButtonDefaults.shapes(MaterialTheme.shapes.medium, MaterialTheme.shapes.extraLarge), contentPadding = PaddingValues(horizontal = 10.dp), modifier = Modifier.height(if (compact) 36.dp else 44.dp).widthIn(min = 44.dp).semantics { name?.let { contentDescription = it } },
                colors = ButtonDefaults.buttonColors(if (held) colors.primary else colors.surfaceContainerHighest, if (held) colors.onPrimary else colors.onSurface),
            ) { Text(label, style = MaterialTheme.typography.labelLarge) }
        }
    }
    if (!compact) FilledTonalIconButton(onClick = { sink?.showKeyboard() }, shapes = IconButtonDefaults.shapes(), modifier = Modifier.padding(start = 4.dp).size(48.dp)) { Icon(androidx.compose.ui.res.painterResource(R.drawable.ic_keyboard), str(R.string.keyboard)) }
}
