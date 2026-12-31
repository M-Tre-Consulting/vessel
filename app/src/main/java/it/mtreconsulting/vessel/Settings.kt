package it.mtreconsulting.vessel

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Terminal color palettes. Null colors follow the app's Material theme. */
enum class TerminalTheme(val label: Int, val bg: Int?, val fg: Int?, val cursor: Int?) {
    APP(R.string.terminal_theme_app, null, null, null),
    OLED(R.string.terminal_theme_oled, 0xff000000.toInt(), 0xffe6e6e6.toInt(), 0xff64ffda.toInt()),
    SOLARIZED(R.string.terminal_theme_solarized, 0xff002b36.toInt(), 0xff93a1a1.toInt(), 0xff268bd2.toInt()),
    GRUVBOX(R.string.terminal_theme_gruvbox, 0xff282828.toInt(), 0xffebdbb2.toInt(), 0xfffabd2f.toInt()),
    CATPPUCCIN(R.string.terminal_theme_catppuccin, 0xff1e1e2e.toInt(), 0xffcdd6f4.toInt(), 0xfff5e0dc.toInt());
    companion object { fun of(name: String) = entries.find { it.name == name } ?: APP }
}

/** App-wide preferences. Everything about one machine lives in Machine instead. */
data class Prefs(
    /** Palette name, or empty to follow the wallpaper. */
    val palette: String = "",
    /** 0 follows the system, 1 is light, 2 is dark. */
    val dark: Int = 0,
    val keepAwake: Boolean = false,
    val fontSize: Int = 12,
    /** Pixels on the phone per pixel in the guest's desktop, times 100. */
    val desktopScale: Int = 175,
    /** Drags move the desktop's pointer instead of jumping to the finger. */
    val trackpad: Boolean = false,
    val updates: Boolean = true,
    val onboarded: Boolean = false,
    /** Where the setup wizard was, because granting the permission restarts the app. */
    val setupStep: Int = 0,
    /** Play what a desktop plays. */
    val sound: Boolean = true,
    /** The machine that was started last, for the Quick Settings tile. */
    val last: String = "",
    /** Android's count of phone starts, when machines last started by themselves. */
    val boot: Int = 0,
    /** OpenSSH public key injected into managed machines. */
    val sshKey: String = "",
    /** Terminal color theme name. */
    val terminalTheme: String = TerminalTheme.APP.name,
    /** Space-separated tokens shown in the terminal extra-keys strip. */
    val extraKeys: String = DEFAULT_EXTRA_KEYS,
) {
    companion object {
        const val DEFAULT_EXTRA_KEYS = "ESC TAB CTRL ALT ^C LEFT UP DOWN RIGHT / - | ~ HOME END PGUP PGDN DEL F1-F12"
    }
}

object Settings {
    private lateinit var store: android.content.SharedPreferences
    private val state = MutableStateFlow(Prefs())
    val prefs = state.asStateFlow()

    fun init(context: Context) {
        store = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
        val d = Prefs()
        state.value = Prefs(
            store.getString("palette", d.palette)!!, store.getInt("dark", d.dark), store.getBoolean("keepAwake", d.keepAwake), store.getInt("fontSize", d.fontSize),
            store.getInt("desktopScale", d.desktopScale), store.getBoolean("trackpad", d.trackpad), store.getBoolean("updates", d.updates), store.getBoolean("onboarded", d.onboarded), store.getInt("setupStep", d.setupStep),
            store.getBoolean("sound", d.sound), store.getString("last", d.last)!!, store.getInt("boot", d.boot), store.getString("sshKey", d.sshKey)!!, store.getString("terminalTheme", d.terminalTheme)!!, store.getString("extraKeys", d.extraKeys)!!,
        )
    }
    fun update(change: Prefs.() -> Prefs) {
        val p = state.value.change(); state.value = p
        store.edit().putString("palette", p.palette).putInt("dark", p.dark).putBoolean("keepAwake", p.keepAwake).putInt("fontSize", p.fontSize)
            .putInt("desktopScale", p.desktopScale).putBoolean("updates", p.updates).putBoolean("onboarded", p.onboarded).putBoolean("trackpad", p.trackpad).putBoolean("sound", p.sound).putString("last", p.last).putInt("boot", p.boot).putString("sshKey", p.sshKey).putString("terminalTheme", p.terminalTheme).putString("extraKeys", p.extraKeys)
            // The app may be killed right after a change, when the VM permission is granted.
            .putInt("setupStep", p.setupStep).commit()
    }
}
