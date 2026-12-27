package it.mtreconsulting.vessel.vm

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.ParcelFileDescriptor
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.util.concurrent.Executors
import kotlin.concurrent.thread

/** What a machine uses, from 0 to 1 except for the sizes in KiB. */
data class Usage(val cpu: Float, val memory: Long, val memoryTotal: Long, val disk: Long, val diskTotal: Long, val address: String?, private val busy: Long, private val total: Long) {
    companion object {
        /** Processor time only counts up, so the load is what was added since the [last] answer. */
        fun parse(line: String, last: Usage?): Usage? {
            val f = line.trim().split(' '); if (f.size != 7) return null
            val n = f.take(6).map { it.toLongOrNull() ?: return null }
            val time = n[1] - (last?.total ?: 0); val busy = n[0] - (last?.busy ?: 0)
            return Usage(if (time > 0) (busy.toFloat() / time).coerceIn(0f, 1f) else last?.cpu ?: 0f, n[2], n[3], n[4], n[5], f[6].takeIf { it != "-" }, n[0], n[1])
        }
    }
}

/** One more terminal in a running machine, through Vessel's helper. */
class Shell(val number: Int, private val command: String?, private val open: (String) -> ParcelFileDescriptor, private val onOutput: (String) -> Unit, private val onEnd: (Shell) -> Unit) {
    val terminal = TerminalHost(::send).also { it.onResize = ::resize }
    private val writer = Executors.newSingleThreadExecutor()
    @Volatile private var connection: ParcelFileDescriptor? = null
    @Volatile private var closed = false

    fun start() = thread(name = "shell-$number") {
        runCatching {
            val socket = open("shell 24 80${command?.let { " $it" } ?: ""}"); connection = socket
            if (closed) return@runCatching
            terminal.size?.let { (columns, rows) -> resize(columns, rows) }
            val input = FileInputStream(socket.fileDescriptor); val buffer = ByteArray(1 shl 14)
            while (true) { val n = input.read(buffer); if (n < 0) break; terminal.feed(buffer.copyOf(n)); onOutput(String(buffer, 0, n, Charsets.ISO_8859_1)) }
        }
        close(); onEnd(this)
    }
    /** Does nothing once the terminal was closed. */
    private fun frame(size: Int, fill: ByteBuffer.() -> Unit) { val bytes = ByteBuffer.allocate(size).apply(fill).array(); runCatching { writer.execute { runCatching { connection?.let { FileOutputStream(it.fileDescriptor).write(bytes) } } } } }
    private fun send(data: ByteArray) = data.asList().chunked(1 shl 15).forEach { part -> frame(3 + part.size) { put('d'.code.toByte()); putShort(part.size.toShort()); put(part.toByteArray()) } }
    private fun resize(columns: Int, rows: Int) = frame(5) { put('r'.code.toByte()); putShort(rows.toShort()); putShort(columns.toShort()) }
    @Synchronized fun close() {
        if (closed) return
        closed = true; writer.shutdown()
        // Closing alone would not wake the reader.
        connection?.let { runCatching { android.system.Os.shutdown(it.fileDescriptor, android.system.OsConstants.SHUT_RDWR) }; runCatching { it.close() } }
    }
}

/** Plays what the machine's desktop plays. */
class Sound(private val connection: ParcelFileDescriptor) : AutoCloseable {
    @Volatile private var closed = false
    val playing get() = !closed
    init {
        thread(name = "sound") {
            val format = AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(RATE).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build()
            val track = AudioTrack.Builder().setAudioFormat(format).setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())
                .setBufferSizeInBytes(maxOf(AudioTrack.getMinBufferSize(RATE, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT), SECOND / 10)).build()
            try {
                track.play(); val input = FileInputStream(connection.fileDescriptor); val buffer = ByteArray(SECOND / 50); var filled = 0
                while (!closed) {
                    val n = input.read(buffer, filled, buffer.size - filled); if (n < 0) break
                    filled += n; if (filled < buffer.size) continue
                    filled = 0
                    // The two clocks differ slightly. Skip what has piled up, so that the sound does not fall behind the picture.
                    if ((runCatching { input.available() }.getOrDefault(0)) < SECOND / 4) track.write(buffer, 0, buffer.size)
                }
            } catch (_: java.io.IOException) { } finally { track.release(); close() }
        }
    }
    @Synchronized override fun close() {
        if (closed) return
        closed = true; runCatching { android.system.Os.shutdown(connection.fileDescriptor, android.system.OsConstants.SHUT_RDWR) }; runCatching { connection.close() }
    }
    private companion object { const val RATE = 48_000; const val SECOND = RATE * 4 }
}
