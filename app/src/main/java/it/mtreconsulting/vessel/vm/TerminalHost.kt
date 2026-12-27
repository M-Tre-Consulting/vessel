package it.mtreconsulting.vessel.vm

import android.os.Handler
import android.os.Looper
import com.termux.terminal.TerminalEmulator
import com.termux.terminal.TerminalOutput

/** Terminal state for one session. It outlives the screen, so history survives navigation. Main thread only, except [feed]. */
class TerminalHost(private val send: (ByteArray) -> Unit) {
    private val main = Handler(Looper.getMainLooper())
    var onChange: () -> Unit = {}
    var onCopy: (String) -> Unit = {}
    /** Set if the machine can be told about a new size, as columns and rows. */
    var onResize: ((Int, Int) -> Unit)? = null
    /** Columns and rows, once a view has decided them. */
    @Volatile var size: Pair<Int, Int>? = null; private set

    val emulator = TerminalEmulator(object : TerminalOutput() {
        override fun write(data: ByteArray, offset: Int, count: Int) = send(data.copyOfRange(offset, offset + count))
        override fun titleChanged(oldTitle: String?, newTitle: String?) = Unit
        override fun onCopyTextToClipboard(text: String?) { text?.let { onCopy(it) } }
        override fun onPasteTextFromClipboard() = Unit
        override fun onBell() = Unit
        override fun onColorsChanged() = Unit
    }, 80, 24, 4000, null)

    fun feed(data: ByteArray) { main.post { emulator.append(data, data.size); onChange() } }
    fun resize(columns: Int, rows: Int) { emulator.resize(columns, rows); size = columns to rows; onResize?.invoke(columns, rows) }
    fun input(bytes: ByteArray) = send(bytes)
}
