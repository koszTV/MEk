package com.mek.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Person
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.drawable.Icon
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.Executors

/** Powiadomienia o wiadomościach: jedno na czat, bez powtórek. Treść zostaje na telefonie. */
internal class Notifier(private val context: Context) {
    private class Line(var text: String, val time: Long, val mine: Boolean, val app: Boolean = false) // app: mówi MEK, a nie znajomy
    private class Chat(val id: String, var path: String, var name: String) { val lines = ArrayList<Line>(); var face: Bitmap? = null; var faceUrl = "" }

    private val manager = context.getSystemService(NotificationManager::class.java)
    private val chats = LinkedHashMap<String, Chat>()
    private val last = context.getSharedPreferences("mek_seen", Context.MODE_PRIVATE) // tylko skróty, żeby po restarcie nie powtarzać
    private val loader = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    init {
        manager.createNotificationChannel(NotificationChannel(NEWS, "Wiadomości", NotificationManager.IMPORTANCE_HIGH).apply { description = "Nowe wiadomości z Messengera" })
        manager.createNotificationChannel(NotificationChannel(QUIET, "Nasłuch w tle", NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) })
        manager.createNotificationChannel(NotificationChannel(CALLS, "Połączenia", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Dzwonek, gdy ktoś dzwoni na Messengerze"
            setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE), AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
            enableVibration(true); vibrationPattern = longArrayOf(0, 900, 700)
        })
        manager.deleteNotificationChannel("mek_trial")
    }

    /** True, gdy pokazano nowe powiadomienie. */
    fun news(data: JSONObject): Boolean {
        val id = data.optString("id"); val path = data.optString("path")
        val name = data.optString("name").trim().take(100); val text = data.optString("text").trim().take(500).ifEmpty { "Nowa wiadomość" }
        if (!Site.isChat(path) || !Site.sameChat(path, "/messages/t/$id") || name.isEmpty()) return false
        if (data.optBoolean("call")) { ring(id, path, name, data.optString("face")); return true } // wyciszenie dotyczy tylko wiadomości
        if (muted(id)) return false
        val mark = digest("$id\n$text")
        if (last.getString(id, null) == mark && !data.optBoolean("again")) return false
        val edit = last.edit()
        if (last.all.size > 150) edit.clear()
        edit.putString(id, mark).apply()
        val chat = chat(id, path, name)
        add(chat, text, false)
        post(chat, false)
        face(chat, data.optString("face")) { if (showing(id)) post(chat, true) }
        return true
    }

    private fun chat(id: String, path: String, name: String): Chat {
        val chat = chats.remove(id) ?: Chat(id, path, name)
        chats[id] = chat // najświeższy na końcu
        while (chats.size > 40) chats.remove(chats.keys.first())
        chat.path = path; chat.name = name
        return chat
    }

    private fun add(chat: Chat, text: String, mine: Boolean, app: Boolean = false) = Line(text, System.currentTimeMillis(), mine, app).also {
        chat.lines.add(it)
        while (chat.lines.size > 6) chat.lines.removeAt(0)
    }

    private fun face(chat: Chat, url: String, then: () -> Unit) {
        if (mayLoad(url) && url != chat.faceUrl) loader.execute {
            val face = load(url) ?: return@execute
            main.post { chat.face = face; chat.faceUrl = url; then() }
        }
    }

    // ---- przyciski ----

    private fun extras(intent: Intent, chat: Chat) = intent.setData(Uri.fromParts("mek-chat", chat.id, null)).putExtra("id", chat.id).putExtra("path", chat.path).putExtra("name", chat.name)

    private fun action(what: String, label: String, chat: Chat, input: RemoteInput? = null): Notification.Action {
        // Android dopisuje do tego zamiaru wpisany tekst, dlatego tylko „Odpowiedz” może być zmieniany.
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or if (input != null && Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else if (input != null) 0 else PendingIntent.FLAG_IMMUTABLE
        val intent = PendingIntent.getBroadcast(context, 0, extras(Intent(context, ActionReceiver::class.java).setAction(what), chat), flags)
        return Notification.Action.Builder(Icon.createWithResource(context, R.drawable.ic_status), label, intent).apply {
            if (input != null) { addRemoteInput(input); setAllowGeneratedReplies(true) }
            if (Build.VERSION.SDK_INT >= 28) setSemanticAction(when (what) {
                REPLY -> Notification.Action.SEMANTIC_ACTION_REPLY; READ -> Notification.Action.SEMANTIC_ACTION_MARK_AS_READ
                MUTE -> Notification.Action.SEMANTIC_ACTION_MUTE; else -> Notification.Action.SEMANTIC_ACTION_NONE
            })
        }.build()
    }

    /** Wysyła tylko to, co wpisałeś, do czatu o tym identyfikatorze. Nigdy nie próbuje drugi raz sam, żeby nie wysłać podwójnie. */
    fun reply(id: String, path: String, name: String, text: String) {
        if (text.isEmpty()) return
        val chat = chat(id, path, name)
        val line = add(chat, "⏳ $text", true)
        post(chat, true)
        Page.act("reply", id, path, name, text) { ok, why ->
            Journal.add(context, "odpowiedź z powiadomienia: ${if (ok) "wysłana" else "niewysłana ($why)"}")
            line.text = if (ok) text else (if (why == "niepewne") "⚠ Bez potwierdzenia, sprawdź czat: " else "⚠ Nie wysłano: ") + text
            if (!ok) add(chat, reason(why), false, true)
            // Udana odpowiedź zwykle od razu usuwa powiadomienie, bo czat staje się przeczytany.
            if (!ok || showing(id)) post(chat, ok)
        }
    }

    private fun reason(why: String) = when (why.substringBefore(':')) {
        "szkic" -> "W tym czacie masz zaczętą inną wiadomość. Otwórz go i dokończ."
        "czat" -> "Nie udało się pewnie otworzyć tego czatu."
        "zablokowane" -> "Messenger czeka na PIN albo hasło."
        "niepewne" -> "Strona nie potwierdziła wysłania."
        "pole" -> "Nie udało się wpisać tekstu. Dotknij, aby otworzyć czat."
        "czas", "strona" -> "Strona nie odpowiedziała. Dotknij, aby otworzyć czat."
        else -> "Coś poszło nie tak. Dotknij, aby otworzyć czat."
    }

    fun markRead(id: String, path: String, name: String) {
        read(id)
        Page.act("read", id, path, name, "") { ok, why -> Journal.add(context, "przeczytane z powiadomienia: ${if (ok) "tak" else "nie ($why)"}") }
    }

    private val mutes = context.getSharedPreferences("mek_mute", Context.MODE_PRIVATE)
    private fun muted(id: String) = mutes.getLong(id, 0L) > System.currentTimeMillis()
    fun mutedCount() = mutes.all.values.count { (it as? Long ?: 0L) > System.currentTimeMillis() }
    fun unmuteAll() = mutes.edit().clear().apply()

    /** Wycisza wiadomości z czatu w MEK-u, nie na Facebooku. Połączenia dalej dzwonią. */
    fun mute(id: String) {
        val edit = mutes.edit()
        mutes.all.forEach { (key, until) -> if ((until as? Long ?: 0L) < System.currentTimeMillis()) edit.remove(key) }
        edit.putLong(id, System.currentTimeMillis() + 8 * 3_600_000L).apply()
        read(id); hush(id, false)
        Journal.add(context, "czat wyciszony na 8 godzin")
        Toast.makeText(context, "Wiadomości z tego czatu wyciszone na 8 godzin. Połączenia dalej dzwonią.", Toast.LENGTH_LONG).show()
    }

    // ---- połączenia ----

    /** Okno MEK-a może otworzyć każda aplikacja, ale odebrać połączenie tylko nasze powiadomienie. */
    private val secret = java.util.UUID.randomUUID().toString()
    fun mayAnswer(key: String?) = key == secret

    private var ringing: Chat? = null
    class Caller(val id: String, val name: String, val face: Bitmap)
    /** Kto właśnie dzwoni. Null: nikt. */
    fun caller() = ringing?.let { Caller(it.id, it.name, it.face ?: initials(it.name)) }
    fun answerIntent() = ringing?.let { callIntent(it, true) }
    var onRing: (() -> Unit)? = null
    private val ringOut = Runnable { ringing?.let { hush(it.id, true) } }

    private fun ring(id: String, path: String, name: String, url: String) {
        val chat = chat(id, path, name)
        ringing?.let { if (it.id != id) hush(it.id, true) }
        ringing = chat
        postCall(chat)
        face(chat, url) { if (ringing === chat) postCall(chat) }
        main.removeCallbacks(ringOut); main.postDelayed(ringOut, 60_000L)
    }

    private fun callIntent(chat: Chat, answer: Boolean) = extras(Intent(context, MainActivity::class.java), chat).apply { if (answer) putExtra(ANSWER, secret) }
        .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)

    private fun postCall(chat: Chat) {
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        fun open(answer: Boolean) = PendingIntent.getActivity(context, if (answer) 2 else 1, callIntent(chat, answer), flags)
        // Przy zgaszonym albo zablokowanym ekranie Android otwiera to okno, a w trakcie używania telefonu pokazuje zwykły dymek.
        val full = PendingIntent.getActivity(context, 3, Intent(context, CallActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION), flags)
        val icon = Icon.createWithResource(context, R.drawable.ic_status)
        val note = Notification.Builder(context, CALLS).setSmallIcon(R.drawable.ic_status).setColor(0xFFFFB454.toInt()).setGroup("rozmowa")
            .setLargeIcon(chat.face ?: initials(chat.name)).setContentTitle(chat.name).setContentText("Dzwoni do Ciebie").setCategory(Notification.CATEGORY_CALL)
            .setOngoing(true).setOnlyAlertOnce(true).setContentIntent(open(false)).setFullScreenIntent(full, true).setVisibility(Notification.VISIBILITY_PUBLIC)
            .addAction(action(DECLINE, "Odrzuć", chat)).addAction(Notification.Action.Builder(icon, "Odbierz", open(true)).build()).build()
        note.flags = note.flags or Notification.FLAG_INSISTENT // dzwoni, dopóki nie odbierzesz albo strona nie zamilknie
        manager.notify(chat.id, CALL_ID, note)
        onRing?.invoke()
    }

    /** Koniec dzwonienia. [missed]: nikt nie odebrał, więc zostaje ślad. */
    fun hush(id: String, missed: Boolean) {
        val chat = ringing?.takeIf { it.id == id } ?: return
        ringing = null
        main.removeCallbacks(ringOut)
        manager.cancel(id, CALL_ID)
        onRing?.invoke()
        if (missed && !Page.visible) { add(chat, "📞 Nieodebrane połączenie", false); post(chat, true) }
    }

    /** Okno MEK-a jest na ekranie: strona sama pokazuje połączenie. */
    fun quiet() { ringing?.let { hush(it.id, false) } }

    fun decline(id: String) {
        hush(id, false)
        Page.press("decline") { if (!it) Toast.makeText(context, "Nie udało się odrzucić. Połączenie mogło się skończyć.", Toast.LENGTH_LONG).show(); Journal.add(context, "odrzucenie połączenia: ${if (it) "tak" else "nie"}") }
    }

    /** Od Androida 14 okno połączenia na blokadzie wymaga osobnej zgody. */
    fun mayFillScreen() = Build.VERSION.SDK_INT < 34 || manager.canUseFullScreenIntent()

    private fun showing(id: String) = runCatching { manager.activeNotifications.any { it.tag == id } }.getOrDefault(false)

    private fun post(chat: Chat, silent: Boolean) {
        val face = chat.face ?: initials(chat.name)
        val style = if (Build.VERSION.SDK_INT >= 28) Notification.MessagingStyle(Person.Builder().setName("Ty").build()).also { s ->
            val person = Person.Builder().setName(chat.name).setKey(chat.id).setIcon(Icon.createWithBitmap(face)).build()
            val self = Person.Builder().setName("MEK").setKey("mek").setIcon(Icon.createWithResource(context, R.drawable.ic_status)).build()
            chat.lines.forEach { s.addMessage(it.text, it.time, if (it.mine) null else if (it.app) self else person) }
        } else @Suppress("DEPRECATION") Notification.MessagingStyle("Ty").also { s -> chat.lines.forEach { s.addMessage(it.text, it.time, if (it.mine) null else if (it.app) "MEK" else chat.name) } }
        val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java)
            .setData(Uri.fromParts("mek-chat", chat.id, null)).putExtra(CHAT, chat.path).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        manager.notify(chat.id, NEWS_ID, base().setGroup("czat-${chat.id}").setLargeIcon(face).setContentTitle(chat.name).setContentText(chat.lines.last().text).setStyle(style)
            .setContentIntent(open).setAutoCancel(true).setCategory(Notification.CATEGORY_MESSAGE).setWhen(chat.lines.last().time).setShowWhen(true)
            .addAction(action(REPLY, "Odpowiedz", chat, RemoteInput.Builder(TEXT).setLabel("Odpowiedź").build()))
            .addAction(action(READ, "Przeczytane", chat)).addAction(action(MUTE, "Wycisz", chat))
            .setOnlyAlertOnce(silent).setVisibility(Notification.VISIBILITY_PRIVATE).setPublicVersion(base().setContentTitle("MEK").setContentText("Nowa wiadomość").build()).build())
    }

    private fun base() = Notification.Builder(context, NEWS).setSmallIcon(R.drawable.ic_status).setColor(0xFFFFB454.toInt())

    /** Czat przeczytany, tutaj albo na innym urządzeniu. */
    fun read(id: String) { chats.remove(id); manager.cancel(id, NEWS_ID); manager.cancel(UNKNOWN) }

    /** Coś przyszło, ale strona nie powiedziała od kogo. */
    fun unknown() = manager.notify(UNKNOWN, simple(NEWS, "MEK", "Nowa wiadomość albo powiadomienie z Facebooka"))
    fun signIn() = manager.notify(SIGN_IN, simple(NEWS, "MEK nie odbiera wiadomości", "Facebook prosi o ponowne zalogowanie."))
    fun signedIn() = manager.cancel(SIGN_IN)
    fun stopped() = manager.notify(STOPPED, simple(NEWS, "MEK nie odbiera wiadomości", "Android zatrzymał nasłuch. Dotknij, aby wznowić."))
    fun started() = manager.cancel(STOPPED)

    fun example() = manager.notify(EXAMPLE, simple(NEWS, "Próba MEK-a", "Tak będzie wyglądać i brzmieć nowa wiadomość."))

    private fun simple(channel: String, title: String, text: String) = Notification.Builder(context, channel).setSmallIcon(R.drawable.ic_status).setColor(0xFFFFB454.toInt())
        .setContentTitle(title).setContentText(text).setAutoCancel(true)
        .setContentIntent(PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE)).build()

    companion object {
        const val NEWS = "mek_messages"
        const val QUIET = "mek_listen"
        const val CHAT = "mek.chat"
        const val CALLS = "mek_calls"
        const val ANSWER = "mek.answer"
        const val TEXT = "text"
        const val REPLY = "com.mek.app.REPLY"
        const val READ = "com.mek.app.READ"
        const val MUTE = "com.mek.app.MUTE"
        const val DECLINE = "com.mek.app.DECLINE"
        const val CALL_ID = 20
        const val NEWS_ID = 10
        const val UNKNOWN = 11
        const val SIGN_IN = 12
        const val STOPPED = 13
        const val EXAMPLE = 14
        private const val SIDE = 128

        fun digest(text: String) = MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).take(12).joinToString("") { "%02x".format(it) }

        /** Zdjęcia tylko z serwerów obrazków Facebooka i tylko po https. */
        fun mayLoad(address: String) = address.length in 12..2000 && runCatching {
            val url = URL(address)
            url.protocol == "https" && url.port == -1 && url.userInfo == null && Regex("([a-z0-9-]+\\.)+fbcdn\\.net").matches(url.host)
        }.getOrDefault(false)

        /** Bez ciasteczek i bez danych o Tobie. */
        private fun load(address: String): Bitmap? = runCatching {
            val link = (URL(address).openConnection() as HttpURLConnection).apply { connectTimeout = 8000; readTimeout = 8000; instanceFollowRedirects = false; useCaches = false }
            try { if (link.responseCode != 200) null else link.inputStream.use { round(Pack.readBounded(it, 400_000)) } } finally { link.disconnect() }
        }.getOrNull()

        fun round(bytes: ByteArray): Bitmap? {
            val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, size)
            if (size.outWidth !in 1..2048 || size.outHeight !in 1..2048) return null
            val raw = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
            val out = Bitmap.createBitmap(SIDE, SIDE, Bitmap.Config.ARGB_8888)
            val scale = SIDE.toFloat() / minOf(raw.width, raw.height)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            paint.shader = BitmapShader(raw, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                setLocalMatrix(Matrix().apply { setScale(scale, scale); postTranslate((SIDE - raw.width * scale) / 2, (SIDE - raw.height * scale) / 2) })
            }
            Canvas(out).drawCircle(SIDE / 2f, SIDE / 2f, SIDE / 2f, paint)
            return out
        }

        private fun initials(name: String): Bitmap {
            val out = Bitmap.createBitmap(SIDE, SIDE, Bitmap.Config.ARGB_8888)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF3A4152.toInt() }
            Canvas(out).apply {
                drawCircle(SIDE / 2f, SIDE / 2f, SIDE / 2f, paint)
                paint.color = Color.WHITE; paint.textSize = 52f; paint.textAlign = Paint.Align.CENTER
                drawText(name.split(' ').filter { it.isNotEmpty() && it[0].isLetterOrDigit() }.take(2).joinToString("") { it.take(1).uppercase() }.ifEmpty { "M" }, SIDE / 2f, 82f, paint)
            }
            return out
        }
    }
}
