package it.mtreconsulting.vessel.vm

import android.content.Context
import android.content.pm.PackageManager

object VmPermissions {
    // MANAGE must stay last: granting it changes our group IDs, so Android kills the app.
    val ALL = listOf(
        "android.permission.USE_CUSTOM_VIRTUAL_MACHINE",
        "android.permission.MANAGE_VIRTUAL_MACHINE",
    )
    fun granted(context: Context) = ALL.all { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }
}
