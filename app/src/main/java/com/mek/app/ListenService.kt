package com.mek.app

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock

/** Trzyma stronę przy życiu, gdy okno jest zamknięte albo ekran zgaszony. Tylko po włączeniu powiadomień w menu. */
class ListenService : Service() {
    private var wake: PowerManager.WakeLock? = null
    private var shown = ""

    override fun onBind(intent: Intent?): IBinder? = null
    override fun onCreate() { super.onCreate(); instance = this }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOP) { enable(this, false); return START_NOT_STICKY }
        Page.ready(this, false)
        try {
            foreground(false)
        } catch (e: Exception) {
            Journal.add(this, "Android nie pozwolił wznowić nasłuchu")
            if (enabled(this)) Page.notifier.stopped()
            stopSelf()
            return START_NOT_STICKY
        }
        if (!enabled(this)) { stopSelf(); return START_NOT_STICKY }
        Page.notifier.started()
        Page.ready(this, true)
        check(this)
        refresh()
        return START_STICKY
    }

    private var talking = false

    /** W trakcie rozmowy usługa używa też mikrofonu, inaczej Android wycisza Cię po zejściu z MEK-a. */
    private fun foreground(call: Boolean) {
        if (Build.VERSION.SDK_INT < 29) return startForeground(ID, notification())
        var type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_REMOTE_MESSAGING else ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        if (call && Build.VERSION.SDK_INT >= 30) type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        startForeground(ID, notification(), type)
        talking = call
    }

    private fun refresh() {
        val call = Page.talking && checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED
        // Mikrofon wolno dołączyć tylko wtedy, gdy okno jest na ekranie.
        if (call != talking && (Page.visible || !call)) runCatching { foreground(call) }.onFailure { Journal.add(this, "Android nie dał mikrofonu w tle") }
        // Procesor może spać, gdy patrzysz na ekran MEK-a, ale nie wtedy, gdy mamy nasłuchiwać.
        val needed = enabled(this) && !Page.visible
        if (needed && wake == null) wake = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "MEK:nasluch").apply { setReferenceCounted(false); acquire() }
        if (!needed) { wake?.release(); wake = null }
        if (Page.status() != shown) getSystemService(NotificationManager::class.java).notify(ID, notification())
    }

    private fun notification(): Notification {
        shown = Page.status()
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 1, Intent(this, ListenService::class.java).setAction(STOP), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, Notifier.QUIET).setSmallIcon(R.drawable.ic_status).setContentTitle("MEK").setContentText(shown)
            .setGroup("nasluch").setOngoing(true).setOnlyAlertOnce(true).setCategory(Notification.CATEGORY_SERVICE).setContentIntent(open)
            .addAction(Notification.Action.Builder(null, "Wyłącz powiadomienia", stop).build()).build()
    }

    override fun onDestroy() {
        wake?.release(); wake = null
        if (instance === this) instance = null
        if (enabled(this)) Journal.add(this, "usługa zatrzymana przez Androida")
        super.onDestroy()
    }

    companion object {
        private const val ID = 1
        private const val STOP = "com.mek.app.STOP"
        const val CHECK = "com.mek.app.CHECK"
        private var instance: ListenService? = null

        fun enabled(context: Context) = context.getSharedPreferences("mek", MODE_PRIVATE).getBoolean("listen", false)

        fun enable(context: Context, on: Boolean) {
            context.getSharedPreferences("mek", MODE_PRIVATE).edit().putBoolean("listen", on).putLong("beat", 0L).apply()
            Journal.add(context, "powiadomienia ${if (on) "włączone" else "wyłączone"}")
            if (on) start(context, null) else {
                check(context)
                context.stopService(Intent(context, ListenService::class.java))
                Page.ready(context, false)
            }
            Page.listenChanged()
        }

        fun sync() { instance?.refresh() }

        fun start(context: Context, why: String?) {
            if (!enabled(context)) return
            check(context)
            if (instance != null) { Page.ready(context, true); return }
            why?.let { Journal.add(context, "wznawiam nasłuch, $it") }
            runCatching { context.startForegroundService(Intent(context, ListenService::class.java)) }.onFailure {
                Journal.add(context, "Android nie pozwolił wznowić nasłuchu")
                Page.ready(context, false); Page.notifier.stopped()
            }
        }

        /** Co kwadrans, także gdy telefon odpoczywa, sprawdza, czy usługa jeszcze żyje. */
        private fun check(context: Context) {
            val alarms = context.getSystemService(AlarmManager::class.java)
            val intent = PendingIntent.getBroadcast(context, 2, Intent(context, StartReceiver::class.java).setAction(CHECK), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            if (enabled(context)) runCatching { alarms.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, SystemClock.elapsedRealtime() + 15 * 60_000L, intent) }
            else alarms.cancel(intent)
        }
    }
}

/** Wznawia nasłuch po uruchomieniu telefonu, po aktualizacji MEK-a i po zatrzymaniu przez Androida. */
class StartReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val why = when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED -> "telefon uruchomiony"
            Intent.ACTION_MY_PACKAGE_REPLACED -> "aktualizacja MEK-a"
            ListenService.CHECK -> "po zatrzymaniu"
            else -> return
        }
        ListenService.start(context.applicationContext, why)
    }
}

/** Przyciski z powiadomień: Odpowiedz, Przeczytane, Wycisz, Odrzuć. */
class ActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getStringExtra("id") ?: return
        val path = intent.getStringExtra("path") ?: return
        val name = intent.getStringExtra("name") ?: return
        if (!Site.isChat(path) || !Site.sameChat(path, "/messages/t/$id")) return
        Page.ready(context, true)
        when (intent.action) {
            Notifier.REPLY -> Page.notifier.reply(id, path, name, android.app.RemoteInput.getResultsFromIntent(intent)?.getCharSequence(Notifier.TEXT)?.toString().orEmpty().trim().take(2000))
            Notifier.READ -> Page.notifier.markRead(id, path, name)
            Notifier.MUTE -> Page.notifier.mute(id)
            Notifier.DECLINE -> Page.notifier.decline(id)
        }
    }
}
