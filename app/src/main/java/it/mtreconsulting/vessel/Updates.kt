package it.mtreconsulting.vessel

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** Asks GitHub for the latest release. Downloading is left to the browser. */
object Updates {
    const val PAGE = "https://github.com/M-Tre-Consulting/vessel/releases/latest"
    private const val API = "https://api.github.com/repos/M-Tre-Consulting/vessel/releases/latest"
    private val state = MutableStateFlow<String?>(null)
    /** The newer version's name, if there is one. */
    val available = state.asStateFlow()

    fun current(context: Context): String = context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "0"
    /** Returns false if GitHub could not be reached. */
    suspend fun check(context: Context): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val c = URL(API).openConnection() as HttpURLConnection
            c.connectTimeout = 8000; c.readTimeout = 8000; c.setRequestProperty("User-Agent", "vessel/${current(context)}"); c.setRequestProperty("Accept", "application/vnd.github+json")
            val latest = c.inputStream.use { JSONObject(it.reader().readText()) }.getString("tag_name").removePrefix("v")
            state.value = latest.takeIf { newer(it, current(context)) }
        }.isSuccess
    }
    fun newer(a: String, b: String): Boolean {
        fun parts(v: String) = v.substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
        val x = parts(a); val y = parts(b)
        for (i in 0 until maxOf(x.size, y.size)) { val d = x.getOrElse(i) { 0 } - y.getOrElse(i) { 0 }; if (d != 0) return d > 0 }
        return false
    }
}
