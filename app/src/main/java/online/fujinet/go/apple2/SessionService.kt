package online.fujinet.go.apple2

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat

/**
 * Keeps the process, and so the machine and FujiNet, while another screen is in
 * front. Its notification can shut the app down.
 */
class SessionService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Running", NotificationManager.IMPORTANCE_LOW),
        )
        show()
        Session.start()
    }

    private fun show() {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        val shutdown = PendingIntent.getActivity(
            this, 1, Intent(this, MainActivity::class.java).setAction(MainActivity.ACTION_SHUTDOWN),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(this, CHANNEL)
            .setContentTitle(getString(R.string.app_name))
            .setContentText("The Apple II and FujiNet are running")
            .setSmallIcon(R.drawable.ic_notification)
            .setOngoing(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(open)
            .addAction(0, "Shut down", shutdown)
            .build()
        ServiceCompat.startForeground(
            this, 1, notification,
            if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0,
        )
    }

    /** Started again when the user has answered about notifications: Android
     *  drops one shown before it was allowed. */
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        show()
        // The machine is not worth restarting behind the user's back.
        return START_NOT_STICKY
    }

    /** Swiped off the recents list. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
        shutdown(this)
    }

    companion object {
        private const val CHANNEL = "running"

        fun start(context: Context) =
            ContextCompat.startForegroundService(context, Intent(context, SessionService::class.java))

        /** Stops the machine, FujiNet and the process: FujiNet's library can
         *  not be unloaded, so the next launch starts clean. */
        fun shutdown(context: Context) {
            val service = Intent(context, SessionService::class.java)
            Session.stop()
            Session.run {
                context.applicationContext.stopService(service)
                android.os.Process.killProcess(android.os.Process.myPid())
            }
        }
    }
}
