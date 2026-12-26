package it.mtreconsulting.vessel.shizuku

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import it.mtreconsulting.vessel.R
import rikka.shizuku.Shizuku
import kotlin.concurrent.thread

object ShizukuGrant {
    private const val REQUEST = 1

    fun run(context: Context, onResult: (Result<Unit>) -> Unit) {
        when {
            !Shizuku.pingBinder() -> onResult(Result.failure(IllegalStateException(context.getString(R.string.shizuku_not_running))))
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED -> bind(onResult)
            else -> {
                Shizuku.addRequestPermissionResultListener(object : Shizuku.OnRequestPermissionResultListener {
                    override fun onRequestPermissionResult(requestCode: Int, grantResult: Int) {
                        Shizuku.removeRequestPermissionResultListener(this)
                        if (grantResult == PackageManager.PERMISSION_GRANTED) bind(onResult)
                        else onResult(Result.failure(SecurityException(context.getString(R.string.shizuku_declined))))
                    }
                })
                Shizuku.requestPermission(REQUEST)
            }
        }
    }

    private fun bind(onResult: (Result<Unit>) -> Unit) {
        val args = Shizuku.UserServiceArgs(ComponentName("it.mtreconsulting.vessel", GrantService::class.java.name))
            .daemon(true).processNameSuffix("grant").version(2) // must outlive the app being killed
        Shizuku.bindUserService(args, object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, binder: IBinder) {
                val connection = this
                thread {
                    val result = runCatching {
                        val error = IGrantService.Stub.asInterface(binder).grantVmPermissions()
                        check(error.isEmpty()) { error }
                    }
                    Shizuku.unbindUserService(args, connection, true)
                    onResult(result)
                }
            }
            override fun onServiceDisconnected(name: ComponentName) = Unit
        })
    }
}
