package com.mek.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager

/**
 * Przez pół godziny nie pozwala Androidowi uśpić MEK-a. Bez tego nie wiadomo, czy to strona
 * milczy, czy telefon ją zatrzymał. Sama się wyłącza.
 */
class BackgroundTrialService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private var wake: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Próba w tle", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val notification = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_status)
            .setContentTitle("MEK: próba w tle")
            .setContentText("Trwa $MINUTES minut, potem wyłączy się sama")
            .setContentIntent(open).setOngoing(true).build()
        if (Build.VERSION.SDK_INT >= 29) startForeground(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        else startForeground(1, notification)
        if (!running) {
            running = true
            wake = getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "mek:proba").apply { acquire(MINUTES * 60_000L) }
            Journal.add(this, "próba w tle: start")
            handler.postDelayed({ stopSelf() }, MINUTES * 60_000L)
        }
        return START_NOT_STICKY // po zabiciu procesu nie ma już strony, której można by słuchać
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        wake?.let { if (it.isHeld) it.release() }
        if (running) Journal.add(this, "próba w tle: koniec")
        running = false
        super.onDestroy()
    }

    companion object {
        const val MINUTES = 30L
        private const val CHANNEL = "mek_trial"
        @Volatile var running = false
            private set

        fun start(context: Context) { context.startForegroundService(Intent(context, BackgroundTrialService::class.java)) }
        fun stop(context: Context) { context.stopService(Intent(context, BackgroundTrialService::class.java)) }
    }
}
