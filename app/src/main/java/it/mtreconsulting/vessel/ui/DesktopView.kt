package it.mtreconsulting.vessel.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.text.InputType
import android.view.HapticFeedbackConstants
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import it.mtreconsulting.vessel.vm.RfbClient
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Shows the machine's desktop and turns touch into mouse input.
 * One finger taps and drags, two fingers scroll or zoom, a two-finger tap or a long press is a right click.
 */
class DesktopView(context: Context, private val rfb: RfbClient) : View(context), KeySink {
    var onMods: (Boolean, Boolean) -> Unit = { _, _ -> }
    override var ctrl = false; set(v) { field = v; onMods(v, alt) }
    override var alt = false; set(v) { field = v; onMods(ctrl, v) }
    /** Moves the pointer like a laptop's trackpad instead of jumping to the finger. */
    var trackpad = false
    /** Phone pixels per desktop pixel, times 100. */
    var desktopScale = 0; set(v) { if (v != field) { field = v; fullW = 0; fullH = 0; if (width > 0) fit(width, height) } }

    private val paint = Paint(Paint.FILTER_BITMAP_FLAG); private val target = RectF()
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var fullW = 0; private var fullH = 0
    private var zoom = 1f; private var panX = 0f; private var panY = 0f; private var scale = 1f
    private var px = 0f; private var py = 0f
    private var downX = 0f; private var downY = 0f; private var lastX = 0f; private var lastY = 0f; private var downTime = 0L
    private var moved = false; private var dragging = false; private var two = false; private var twoMoved = false; private var span = 0f; private var baseZoom = 1f; private var wheel = 0f; private var pinching = false
    private val longPress = Runnable { if (!moved && !two) { performHapticFeedback(HapticFeedbackConstants.LONG_PRESS); if (trackpad) { dragging = true; rfb.pointer(px.toInt(), py.toInt(), 1) } else { click(4); moved = true } } }

    init { isFocusable = true; isFocusableInTouchMode = true; rfb.onFrame = { postInvalidateOnAnimation() } }

    override fun onSizeChanged(w: Int, h: Int, oldW: Int, oldH: Int) = fit(w, h)
    /** The keyboard only covers the desktop. Resizing the guest each time it opens would shuffle its windows. */
    private fun fit(w: Int, h: Int) {
        if (w != fullW || h > fullH) { fullW = w; fullH = h; rfb.resize((w * 100 / desktopScale.coerceAtLeast(50)) and -2, (h * 100 / desktopScale.coerceAtLeast(50)) and -2) }
        invalidate()
    }

    override fun onDraw(canvas: Canvas) = synchronized(rfb.lock) {
        val b = rfb.bitmap; scale = min(fullW.toFloat() / b.width, fullH.toFloat() / b.height) * zoom
        val w = b.width * scale; val h = b.height * scale
        // Keep the pointer visible when the keyboard or the zoom hides part of the desktop.
        panX = if (w <= width) (width - w) / 2 else panX.coerceIn(width - w, 0f)
        panY = if (h <= height) (if (height < fullH) 0f else (height - h) / 2) else panY.coerceIn(height - h, 0f)
        target.set(panX, panY, panX + w, panY + h); canvas.drawBitmap(b, null, target, paint)
    }
    private fun follow() {
        val m = 48 * resources.displayMetrics.density; val x = panX + px * scale; val y = panY + py * scale
        if (x < m) panX += m - x else if (x > width - m) panX -= x - (width - m)
        if (y < m) panY += m - y else if (y > height - m) panY -= y - (height - m)
        invalidate()
    }
    private fun move(x: Float, y: Float, buttons: Int) { px = x.coerceIn(0f, rfb.bitmap.width - 1f); py = y.coerceIn(0f, rfb.bitmap.height - 1f); rfb.pointer(px.toInt(), py.toInt(), buttons) }
    private fun jump(e: MotionEvent, buttons: Int) = move((e.x - panX) / scale, (e.y - panY) / scale, buttons)
    private fun click(button: Int) { val x = px.toInt(); val y = py.toInt(); rfb.pointer(x, y, button); rfb.pointer(x, y, 0) }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.isFromSource(InputDevice.SOURCE_MOUSE)) { jump(e, if (e.actionMasked == MotionEvent.ACTION_UP) 0 else buttons(e)); requestFocus(); return true }
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                requestFocus(); downX = e.x; downY = e.y; lastX = e.x; lastY = e.y; downTime = e.eventTime; moved = false; dragging = false; two = false; twoMoved = false
                if (!trackpad) jump(e, 0); postDelayed(longPress, ViewConfiguration.getLongPressTimeout().toLong())
            }
            MotionEvent.ACTION_POINTER_DOWN -> if (e.pointerCount == 2) {
                removeCallbacks(longPress); if (dragging) { dragging = false; rfb.pointer(px.toInt(), py.toInt(), 0) }
                two = true; twoMoved = false; pinching = false; span = span(e); baseZoom = zoom; lastX = mid(e, 0); lastY = mid(e, 1); wheel = 0f
            }
            MotionEvent.ACTION_MOVE -> if (two) { if (e.pointerCount >= 2) twoFingers(e) } else {
                if (!moved && hypot(e.x - downX, e.y - downY) > slop) {
                    moved = true; removeCallbacks(longPress)
                    if (!trackpad) { dragging = true; move((downX - panX) / scale, (downY - panY) / scale, 1) }
                }
                if (moved && (dragging || trackpad)) {
                    if (trackpad) { val d = (e.x - lastX) to (e.y - lastY); val gain = 1.4f / scale; move(px + d.first * gain, py + d.second * gain, if (dragging) 1 else 0); follow() } else jump(e, 1)
                }
                lastX = e.x; lastY = e.y
            }
            MotionEvent.ACTION_UP -> {
                removeCallbacks(longPress)
                if (dragging) { dragging = false; rfb.pointer(px.toInt(), py.toInt(), 0) }
                else if (two) { if (!twoMoved && e.eventTime - downTime < 400) click(4) }
                else if (!moved) { performClick(); click(1) }
            }
            MotionEvent.ACTION_CANCEL -> { removeCallbacks(longPress); if (dragging) { dragging = false; rfb.pointer(px.toInt(), py.toInt(), 0) } }
        }
        return true
    }
    private fun twoFingers(e: MotionEvent) {
        val s = span(e); val x = mid(e, 0); val y = mid(e, 1); val density = resources.displayMetrics.density
        if (!twoMoved && abs(s - span) > slop * 2) { twoMoved = true; pinching = true }
        if (!twoMoved && hypot(x - lastX, y - lastY) > slop) { twoMoved = true; lastX = x; lastY = y }
        if (!twoMoved) return
        if (pinching) {
            val old = zoom; zoom = (baseZoom * s / span).coerceIn(1f, 4f); val r = zoom / old
            panX = x - (x - panX) * r + (x - lastX); panY = y - (y - panY) * r + (y - lastY); invalidate()
        } else {
            wheel += y - lastY; val step = 24 * density
            while (abs(wheel) >= step) { click(if (wheel > 0) 8 else 16); wheel -= if (wheel > 0) step else -step }
        }
        lastX = x; lastY = y
    }
    private fun span(e: MotionEvent) = max(1f, hypot(e.getX(0) - e.getX(1), e.getY(0) - e.getY(1)))
    private fun mid(e: MotionEvent, axis: Int) = if (axis == 0) (e.getX(0) + e.getX(1)) / 2 else (e.getY(0) + e.getY(1)) / 2
    private fun buttons(e: MotionEvent) = (if (e.isButtonPressed(MotionEvent.BUTTON_PRIMARY)) 1 else 0) or (if (e.isButtonPressed(MotionEvent.BUTTON_TERTIARY)) 2 else 0) or (if (e.isButtonPressed(MotionEvent.BUTTON_SECONDARY)) 4 else 0)
    override fun onGenericMotionEvent(e: MotionEvent): Boolean {
        if (!e.isFromSource(InputDevice.SOURCE_MOUSE)) return super.onGenericMotionEvent(e)
        if (e.actionMasked == MotionEvent.ACTION_SCROLL) click(if (e.getAxisValue(MotionEvent.AXIS_VSCROLL) > 0) 8 else 16) else jump(e, buttons(e))
        return true
    }
    override fun performClick(): Boolean { super.performClick(); return true }

    override fun showKeyboard() { requestFocus(); context.getSystemService(InputMethodManager::class.java).showSoftInput(this, 0) }
    private fun tap(sym: Int) {
        val mods = listOfNotNull(CONTROL.takeIf { ctrl }, ALT.takeIf { alt }); if (ctrl) ctrl = false; if (alt) alt = false
        mods.forEach { rfb.key(it, true) }; rfb.key(sym, true); rfb.key(sym, false); mods.reversed().forEach { rfb.key(it, false) }
    }
    override fun type(text: String) { text.codePoints().forEach { c -> tap(when { c == 10 || c == 13 -> 0xff0d; c == 9 -> 0xff09; c < 0x100 -> c; else -> 0x01000000 or c }) } }
    override fun key(code: Int, mods: Int): Boolean { tap(SYMS[code] ?: return false); return true }

    /** A hardware keyboard sends real presses and releases, so holding keys works. */
    private fun hardware(code: Int, e: KeyEvent, down: Boolean): Boolean {
        val c = e.getUnicodeChar(e.metaState and (KeyEvent.META_CTRL_MASK or KeyEvent.META_ALT_MASK).inv())
        val sym = SYMS[code] ?: when { c == 0 -> return false; c < 0x100 -> c; else -> 0x01000000 or c }
        rfb.key(sym, down); return true
    }
    override fun onKeyDown(code: Int, e: KeyEvent) = !e.isSystem && hardware(code, e, true) || super.onKeyDown(code, e)
    override fun onKeyUp(code: Int, e: KeyEvent) = !e.isSystem && hardware(code, e, false) || super.onKeyUp(code, e)

    override fun onCheckIsTextEditor() = true
    override fun onCreateInputConnection(info: EditorInfo): BaseInputConnection {
        info.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        info.imeOptions = EditorInfo.IME_FLAG_NO_FULLSCREEN or EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_ACTION_NONE
        return object : BaseInputConnection(this, false) {
            override fun commitText(text: CharSequence, position: Int): Boolean { type(text.toString()); return true }
            override fun setComposingText(text: CharSequence, position: Int) = commitText(text, position)
            override fun finishComposingText() = true
            override fun deleteSurroundingText(before: Int, after: Int): Boolean { repeat(max(1, before)) { tap(0xff08) }; return true }
        }
    }

    private companion object {
        const val CONTROL = 0xffe3; const val ALT = 0xffe9
        val SYMS = mapOf(
            KeyEvent.KEYCODE_DEL to 0xff08, KeyEvent.KEYCODE_TAB to 0xff09, KeyEvent.KEYCODE_ENTER to 0xff0d, KeyEvent.KEYCODE_NUMPAD_ENTER to 0xff0d, KeyEvent.KEYCODE_ESCAPE to 0xff1b, KeyEvent.KEYCODE_FORWARD_DEL to 0xffff,
            KeyEvent.KEYCODE_MOVE_HOME to 0xff50, KeyEvent.KEYCODE_DPAD_LEFT to 0xff51, KeyEvent.KEYCODE_DPAD_UP to 0xff52, KeyEvent.KEYCODE_DPAD_RIGHT to 0xff53, KeyEvent.KEYCODE_DPAD_DOWN to 0xff54,
            KeyEvent.KEYCODE_PAGE_UP to 0xff55, KeyEvent.KEYCODE_PAGE_DOWN to 0xff56, KeyEvent.KEYCODE_MOVE_END to 0xff57, KeyEvent.KEYCODE_INSERT to 0xff63,
            KeyEvent.KEYCODE_SHIFT_LEFT to 0xffe1, KeyEvent.KEYCODE_SHIFT_RIGHT to 0xffe2, KeyEvent.KEYCODE_CTRL_LEFT to CONTROL, KeyEvent.KEYCODE_CTRL_RIGHT to 0xffe4, KeyEvent.KEYCODE_ALT_LEFT to ALT, KeyEvent.KEYCODE_ALT_RIGHT to 0xffea,
            KeyEvent.KEYCODE_META_LEFT to 0xffeb, KeyEvent.KEYCODE_META_RIGHT to 0xffec, KeyEvent.KEYCODE_CAPS_LOCK to 0xffe5,
        ) + (0..11).associate { KeyEvent.KEYCODE_F1 + it to 0xffbe + it }
    }
}
