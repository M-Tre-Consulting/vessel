package it.mtreconsulting.vessel.ui

import android.content.ClipboardManager
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.text.InputType
import android.view.GestureDetector
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import com.termux.terminal.KeyHandler
import com.termux.terminal.TerminalRow
import com.termux.terminal.TextStyle
import com.termux.terminal.WcWidth
import it.mtreconsulting.vessel.R
import it.mtreconsulting.vessel.vm.TerminalHost
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/** Draws the terminal and turns touch and keyboard input into bytes. */
class TerminalView(context: Context, private val host: TerminalHost) : View(context), KeySink {
    var background = 0; var foreground = -1; var cursor = -1
    var onMods: (Boolean, Boolean) -> Unit = { _, _ -> }
    override var ctrl = false; set(v) { field = v; onMods(v, alt) }
    override var alt = false; set(v) { field = v; onMods(ctrl, v) }
    private val emulator get() = host.emulator
    private val density = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = resources.getFont(R.font.jetbrains_mono) }
    private var cellW = 1f; private var cellH = 1f; private var ascent = 0f
    /** Text size in sp. */
    var fontSize = 0; set(v) {
        if (v == field) return
        field = v; measure(); if (width > 0) onSizeChanged(width, height, width, height)
    }
    /** Systems on a serial console draw for 80 columns, whatever the real size. The text is scaled so that 80 by 24 fills the view. */
    var serial = false
    private fun measure() {
        paint.textSize = fontSize * density * resources.configuration.fontScale
        if (serial && width > 0) paint.textSize *= min(width / (paint.measureText("M") * 80), height / (ceil(paint.fontSpacing) * 24)) * .995f
        cellW = paint.measureText("M"); cellH = ceil(paint.fontSpacing); ascent = -paint.fontMetrics.ascent; sized = false
    }
    private var topRow = 0; private var scrolled = 0f; private var sized = false
    private var query = ""; private var matches = emptyList<Triple<Int, Int, Int>>(); private var matchIndex = -1

    /** Searches scrollback and screen rows (case-insensitive) and jumps to the last match. Returns (1-based index, total). */
    fun search(text: String): Pair<Int, Int> {
        query = text; matches = emptyList(); matchIndex = -1
        if (text.isEmpty()) { invalidate(); return 0 to 0 }
        val screen = emulator.screen; val found = mutableListOf<Triple<Int, Int, Int>>()
        for (row in -screen.activeTranscriptRows until emulator.mRows) {
            val line = screen.allocateFullLineIfNecessary(screen.externalToInternalRow(row))
            val str = String(line.mText, 0, line.spaceUsed)
            var at = 0
            while (true) {
                val idx = str.indexOf(text, at, ignoreCase = true); if (idx < 0) break
                val startCol = (0 until idx).sumOf { max(1, WcWidth.width(line.mText, it)) }
                val spanCols = (idx until idx + text.length).sumOf { max(1, WcWidth.width(line.mText, it)) }
                found += Triple(row, startCol, startCol + spanCols)
                at = idx + max(1, text.length)
            }
        }
        matches = found
        if (found.isNotEmpty()) { matchIndex = found.lastIndex; scrollToRow(found[matchIndex].first) }
        invalidate(); return (if (matchIndex >= 0) matchIndex + 1 else 0) to found.size
    }

    /** Moves to the previous (-1) or next (+1) search match. */
    fun stepMatch(delta: Int): Pair<Int, Int> {
        if (matches.isEmpty()) return 0 to 0
        matchIndex = (matchIndex + delta + matches.size) % matches.size
        scrollToRow(matches[matchIndex].first); invalidate()
        return (matchIndex + 1) to matches.size
    }

    private fun scrollToRow(row: Int) {
        val visible = max(1, (height / cellH).toInt())
        topRow = (row - visible / 2).coerceIn(-emulator.screen.activeTranscriptRows, 0)
    }

    private val gestures = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent) = true
        override fun onSingleTapUp(e: MotionEvent): Boolean { showKeyboard(); return true }
        override fun onScroll(e1: MotionEvent?, e2: MotionEvent, dx: Float, dy: Float): Boolean {
            scrolled += dy; val rows = (scrolled / cellH).toInt(); scrolled -= rows * cellH
            topRow = (topRow + rows).coerceIn(-emulator.screen.activeTranscriptRows, 0); invalidate(); return true
        }
        override fun onLongPress(e: MotionEvent) {
            val clip = context.getSystemService(ClipboardManager::class.java)
            clip.primaryClip?.getItemAt(0)?.coerceToText(context)?.let { emulator.paste(it.toString()) }
        }
    })

    init {
        fontSize = 12
        isFocusable = true; isFocusableInTouchMode = true; contentDescription = context.getString(R.string.terminal)
        host.onChange = { topRow = 0; postInvalidateOnAnimation() }
        host.onCopy = { context.copy(it) }
    }
    override fun showKeyboard() { requestFocus(); context.getSystemService(InputMethodManager::class.java).showSoftInput(this, 0) }

    override fun onSizeChanged(w: Int, h: Int, oldW: Int, oldH: Int) {
        // A serial console cannot tell the guest about new sizes, so rows only grow. The keyboard pans the view instead.
        if (w != oldW) measure()
        val columns = if (serial) 80 else max(20, (w / cellW).toInt()); val rows = max(8, (h / cellH).toInt())
        if (w > 0 && h > 0 && (!sized || columns != emulator.mColumns || rows > emulator.mRows || host.onResize != null && rows != emulator.mRows)) { host.resize(columns, rows); sized = true }
        invalidate()
    }
    override fun onTouchEvent(event: MotionEvent) = gestures.onTouchEvent(event)

    override fun onDraw(canvas: Canvas) {
        // Compose does not clip views, so an unbounded fill would cover the bars around this one.
        canvas.clipRect(0, 0, width, height); canvas.drawColor(background)
        val screen = emulator.screen; val columns = emulator.mColumns; val palette = emulator.mColors.mCurrentColors
        val visible = (height / cellH).toInt()
        val pan = if (topRow == 0) max(0, emulator.cursorRow - visible + 1) else 0
        canvas.translate(if (serial) (width - columns * cellW) / 2 else 0f, -pan * cellH)
        fun color(index: Int, fallback: Int) = when {
            index and 0xff000000.toInt() == 0xff000000.toInt() -> index
            index == TextStyle.COLOR_INDEX_FOREGROUND || index == TextStyle.COLOR_INDEX_BACKGROUND || index == TextStyle.COLOR_INDEX_CURSOR -> fallback
            else -> palette[index]
        }
        for (r in pan until min(emulator.mRows, pan + visible + 1)) {
            val row = r + topRow; if (row < -screen.activeTranscriptRows) continue
            val line: TerminalRow = screen.allocateFullLineIfNecessary(screen.externalToInternalRow(row))
            val y = r * cellH; var column = 0; var i = 0; val text = line.mText; val used = line.spaceUsed
            while (column < columns && i < used) {
                val first = text[i]; val count = if (Character.isHighSurrogate(first) && i + 1 < used) 2 else 1
                val width = max(1, WcWidth.width(text, i))
                var end = i + count; while (end < used && WcWidth.width(text, end) <= 0) end++
                val style = line.getStyle(column); val effect = TextStyle.decodeEffect(style)
                var fg = color(TextStyle.decodeForeColor(style), foreground); var bg = color(TextStyle.decodeBackColor(style), background)
                val isCursor = topRow == 0 && r == emulator.cursorRow && column == emulator.cursorCol && emulator.shouldCursorBeVisible()
                if (effect and TextStyle.CHARACTER_ATTRIBUTE_INVERSE != 0) { val t = fg; fg = bg; bg = t }
                if (isCursor) { bg = cursor; fg = background }
                val x = column * cellW
                if (bg != background) { paint.color = bg; canvas.drawRect(x, y, x + width * cellW + .5f, y + cellH, paint) }
                if (query.isNotEmpty()) {
                    val active = matchIndex in matches.indices && matches[matchIndex].let { it.first == row && column in it.second until it.third }
                    val hit = active || matches.any { it.first == row && column in it.second until it.third }
                    if (hit) { paint.color = if (active) 0x99ffb300.toInt() else 0x55ffd54f; canvas.drawRect(x, y, x + width * cellW + .5f, y + cellH, paint) }
                }
                if (first != ' ' && effect and TextStyle.CHARACTER_ATTRIBUTE_INVISIBLE == 0) {
                    paint.color = fg; paint.isFakeBoldText = effect and TextStyle.CHARACTER_ATTRIBUTE_BOLD != 0
                    paint.isUnderlineText = effect and TextStyle.CHARACTER_ATTRIBUTE_UNDERLINE != 0
                    canvas.drawText(text, i, end - i, x, y + ascent, paint)
                }
                column += width; i = end
            }
        }
    }

    override fun type(text: String) {
        if (text.isEmpty()) return
        val out = if (ctrl && text.length == 1) { ctrl = false; (text[0].uppercaseChar().code and 0x1f).toChar().toString() } else text.replace('\n', '\r')
        if (alt) { alt = false; host.input(byteArrayOf(27)) }
        topRow = 0; host.input(out.toByteArray())
    }
    override fun key(code: Int, mods: Int): Boolean {
        val mod = mods or (if (ctrl) KeyHandler.KEYMOD_CTRL else 0) or if (alt) KeyHandler.KEYMOD_ALT else 0
        val sequence = KeyHandler.getCode(code, mod, emulator.isCursorKeysApplicationMode, emulator.isKeypadApplicationMode) ?: return false
        ctrl = false; alt = false
        host.input(sequence.toByteArray()); return true
    }
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (event.isSystem) return super.onKeyDown(keyCode, event)
        val mods = (if (event.isCtrlPressed) KeyHandler.KEYMOD_CTRL else 0) or (if (event.isAltPressed) KeyHandler.KEYMOD_ALT else 0) or (if (event.isShiftPressed) KeyHandler.KEYMOD_SHIFT else 0)
        if (key(keyCode, mods)) return true
        val c = event.getUnicodeChar(event.metaState and (KeyEvent.META_CTRL_MASK or KeyEvent.META_ALT_MASK).inv()); if (c == 0) return super.onKeyDown(keyCode, event)
        if (event.isCtrlPressed) ctrl = true
        type((if (event.isAltPressed) "\u001b" else "") + String(Character.toChars(c))); return true
    }

    override fun onCheckIsTextEditor() = true
    override fun onCreateInputConnection(info: EditorInfo): BaseInputConnection {
        // "Visible password" stops keyboards from composing or autocorrecting commands.
        info.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        info.imeOptions = EditorInfo.IME_FLAG_NO_FULLSCREEN or EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_ACTION_NONE
        return object : BaseInputConnection(this, false) {
            override fun commitText(text: CharSequence, position: Int): Boolean { type(text.toString()); return true }
            override fun setComposingText(text: CharSequence, position: Int) = commitText(text, position)
            override fun finishComposingText() = true
            override fun deleteSurroundingText(before: Int, after: Int): Boolean { repeat(max(1, before)) { key(KeyEvent.KEYCODE_DEL) }; return true }
        }
    }
}
