package it.mtreconsulting.vessel.vm

import android.graphics.Bitmap
import it.mtreconsulting.vessel.R
import java.io.BufferedInputStream
import java.io.Closeable
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Executors
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec
import kotlin.concurrent.thread

class PasswordNeeded : IOException()
/** A problem worth explaining to the user. [text] is a string resource. */
class RfbError(val text: Int) : IOException()

/** A small VNC (RFB 3.8) client. The link is local, so simple encodings beat compression. */
class RfbClient(input: InputStream, output: OutputStream, private val transport: Closeable, private val password: String?) : Closeable {
    private val inp = DataInputStream(BufferedInputStream(input, 1 shl 18))
    private val out = DataOutputStream(output)
    private val writer = Executors.newSingleThreadExecutor()
    @Volatile var bitmap: Bitmap = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888); private set
    val lock = Any()
    /** False while the desktop is still all black, which means nothing has been drawn yet. */
    @Volatile var painted = false; private set
    @Volatile var onFrame: () -> Unit = {}
    @Volatile var onClipboard: (String) -> Unit = {}
    @Volatile var onEnd: (Throwable?) -> Unit = {}
    @Volatile private var resizable = false
    @Volatile private var wanted: Pair<Int, Int>? = null
    @Volatile private var closed = false

    /** Blocks until the session is open. */
    fun connect() {
        val version = ByteArray(12).also { inp.readFully(it) }.decodeToString()
        if (!version.startsWith("RFB ")) throw RfbError(R.string.error_not_vnc)
        out.write("RFB 003.008\n".toByteArray()); out.flush()
        val count = inp.readUnsignedByte(); if (count == 0) throw IOException(text())
        val types = List(count) { inp.readUnsignedByte() }
        when {
            NONE in types -> out.write(NONE)
            VNC_AUTH in types -> {
                val secret = password ?: throw PasswordNeeded()
                out.write(VNC_AUTH); out.flush()
                val challenge = ByteArray(16).also { inp.readFully(it) }; out.write(respond(challenge, secret))
            }
            else -> throw RfbError(R.string.error_vnc_login)
        }
        out.flush()
        if (inp.readInt() != 0) { if (password != null) throw PasswordNeeded(); throw IOException(text()) }
        out.write(1); out.flush()
        val w = inp.readUnsignedShort(); val h = inp.readUnsignedShort(); inp.skipBytes(16); text()
        resizeTo(w, h)
        out.write(byteArrayOf(0, 0, 0, 0, 32, 24, 0, 1, 0, -1, 0, -1, 0, -1, 16, 8, 0, 0, 0, 0))
        val encodings = intArrayOf(COPY_RECT, RAW, EXT_DESKTOP_SIZE, DESKTOP_SIZE)
        out.write(2); out.write(0); out.writeShort(encodings.size); encodings.forEach(out::writeInt)
        request(false); out.flush()
        thread(name = "rfb") {
            val error = runCatching { while (!closed) message() }.exceptionOrNull()
            close(); onEnd(error)
        }
    }

    private fun message() {
        when (val type = inp.readUnsignedByte()) {
            0 -> { inp.skipBytes(1); repeat(inp.readUnsignedShort()) { rectangle() }; onFrame(); post { request(true) } }
            1 -> { inp.skipBytes(3); inp.skipNBytes(inp.readUnsignedShort() * 6L) }
            2 -> Unit
            3 -> { inp.skipBytes(3); val n = inp.readInt(); if (n in 0..(1 shl 20)) onClipboard(String(ByteArray(n).also { inp.readFully(it) }, Charsets.ISO_8859_1)) else throw IOException("Bad clipboard") }
            else -> throw IOException("Unexpected VNC message $type")
        }
    }
    private fun rectangle() {
        val x = inp.readUnsignedShort(); val y = inp.readUnsignedShort(); val w = inp.readUnsignedShort(); val h = inp.readUnsignedShort()
        when (val encoding = inp.readInt()) {
            RAW -> {
                val rows = maxOf(1, minOf(h, (1 shl 18) / maxOf(1, w))); val bytes = ByteArray(w * rows * 4); val pixels = IntArray(w * rows)
                var row = 0
                while (row < h && w > 0) {
                    val n = minOf(rows, h - row); inp.readFully(bytes, 0, w * n * 4)
                    ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asIntBuffer().get(pixels, 0, w * n)
                    for (i in 0 until w * n) pixels[i] = pixels[i] or 0xff000000.toInt()
                    if (!painted) painted = (0 until w * n).any { pixels[it] and 0xffffff != 0 }
                    synchronized(lock) { bitmap.setPixels(pixels, 0, w, x, y + row, w, n) }; row += n
                }
            }
            COPY_RECT -> { val sx = inp.readUnsignedShort(); val sy = inp.readUnsignedShort(); val p = IntArray(w * h); synchronized(lock) { bitmap.getPixels(p, 0, w, sx, sy, w, h); bitmap.setPixels(p, 0, w, x, y, w, h) } }
            DESKTOP_SIZE -> { resizeTo(w, h); post { request(false) } }
            EXT_DESKTOP_SIZE -> {
                val screens = inp.readUnsignedByte(); inp.skipBytes(3); inp.skipNBytes(screens * 16L); resizable = true
                if (w > 0 && h > 0 && (w != bitmap.width || h != bitmap.height)) { resizeTo(w, h); post { request(false) } }
                wanted?.let { (a, b) -> wanted = null; resize(a, b) }
            }
            else -> throw IOException("Unexpected encoding $encoding")
        }
    }
    private fun resizeTo(w: Int, h: Int) { if (w !in 1..8192 || h !in 1..8192) throw IOException("Bad screen size"); synchronized(lock) { bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888) } }

    /** Asks the guest for a desktop of this size, if it supports that. */
    fun resize(w: Int, h: Int) {
        if (!resizable) { wanted = w to h; return }
        if (w == bitmap.width && h == bitmap.height) return
        post { out.write(251); out.write(0); out.writeShort(w); out.writeShort(h); out.write(1); out.write(0); out.writeInt(1); out.writeShort(0); out.writeShort(0); out.writeShort(w); out.writeShort(h); out.writeInt(0) }
    }
    fun pointer(x: Int, y: Int, buttons: Int) = post { out.write(5); out.write(buttons); out.writeShort(x.coerceIn(0, bitmap.width - 1)); out.writeShort(y.coerceIn(0, bitmap.height - 1)) }
    fun key(keysym: Int, down: Boolean) = post { out.write(4); out.write(if (down) 1 else 0); out.writeShort(0); out.writeInt(keysym) }
    fun clipboard(value: String) = post { val b = value.toByteArray(Charsets.ISO_8859_1); out.write(6); out.write(ByteArray(3)); out.writeInt(b.size); out.write(b) }

    private fun request(incremental: Boolean) { out.write(3); out.write(if (incremental) 1 else 0); out.writeShort(0); out.writeShort(0); out.writeShort(bitmap.width); out.writeShort(bitmap.height) }
    private fun post(write: () -> Unit) { if (!closed) runCatching { writer.execute { runCatching { write(); out.flush() }.onFailure { close() } } } }
    private fun text(): String { val n = inp.readInt(); if (n !in 0..65536) throw IOException("Bad text"); return ByteArray(n).also { inp.readFully(it) }.decodeToString() }
    override fun close() { if (closed) return; closed = true; writer.shutdown(); runCatching { transport.close() } }

    companion object {
        private const val NONE = 1; private const val VNC_AUTH = 2
        private const val RAW = 0; private const val COPY_RECT = 1; private const val DESKTOP_SIZE = -223; private const val EXT_DESKTOP_SIZE = -308

        /** VNC's own scheme: DES with each key byte's bits reversed. Weak, but it is what the protocol defines. */
        fun respond(challenge: ByteArray, password: String): ByteArray {
            val key = ByteArray(8) { i -> (Integer.reverse((password.toByteArray(Charsets.ISO_8859_1).getOrElse(i) { 0 }).toInt() and 0xff) ushr 24).toByte() }
            return Cipher.getInstance("DES/ECB/NoPadding").apply { init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "DES")) }.doFinal(challenge)
        }
    }
}
