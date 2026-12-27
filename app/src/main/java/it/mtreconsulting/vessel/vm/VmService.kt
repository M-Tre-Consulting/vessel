package it.mtreconsulting.vessel.vm

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import it.mtreconsulting.vessel.MainActivity
import it.mtreconsulting.vessel.R

/** Keeps the process alive while any machine is on, with a wake lock switch in the notification. */
class VmService : Service() {
    override fun onBind(intent: Intent?) = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == TOGGLE) Machines.setAwake(!Machines.awake.value)
        getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.notification_channel), NotificationManager.IMPORTANCE_LOW))
        val awake = Machines.awake.value; val count = Machines.active.coerceAtLeast(1)
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val toggle = PendingIntent.getService(this, 1, Intent(this, VmService::class.java).setAction(TOGGLE), PendingIntent.FLAG_IMMUTABLE)
        startForeground(1, Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_vessel)
            .setContentTitle(resources.getQuantityString(R.plurals.machines_running, count, count))
            .setContentText(getString(if (awake) R.string.awake_on else R.string.awake_off)).setContentIntent(open).setOngoing(true)
            .addAction(Notification.Action.Builder(null, getString(if (awake) R.string.allow_sleep else R.string.keep_awake), toggle).build()).build())
        // Only after startForeground: Android ends the app if a service stops before it.
        if (Machines.active == 0) stopSelf(startId)
        return START_NOT_STICKY
    }
    companion object {
        private const val CHANNEL = "running"; private const val TOGGLE = "toggle-awake"
        /** Shows the current state, and ends the service once no machine is active. */
        fun refresh(context: Context) { runCatching { context.startForegroundService(Intent(context, VmService::class.java)) } }
    }
}
