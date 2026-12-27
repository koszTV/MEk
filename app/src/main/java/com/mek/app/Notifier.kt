package com.mek.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Person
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
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.Executors

/** Powiadomienia o wiadomościach: jedno na czat, bez powtórek. Treść zostaje na telefonie. */
internal class Notifier(private val context: Context) {
    private class Chat(val id: String, var path: String, var name: String) { val lines = ArrayList<Pair<String, Long>>(); var face: Bitmap? = null; var faceUrl = "" }

    private val manager = context.getSystemService(NotificationManager::class.java)
    private val chats = LinkedHashMap<String, Chat>()
    private val last = context.getSharedPreferences("mek_seen", Context.MODE_PRIVATE) // tylko skróty, żeby po restarcie nie powtarzać
    private val loader = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    init {
        manager.createNotificationChannel(NotificationChannel(NEWS, "Wiadomości", NotificationManager.IMPORTANCE_HIGH).apply { description = "Nowe wiadomości z Messengera" })
        manager.createNotificationChannel(NotificationChannel(QUIET, "Nasłuch w tle", NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) })
        manager.deleteNotificationChannel("mek_trial")
    }

    /** True, gdy pokazano nowe powiadomienie. */
    fun news(data: JSONObject): Boolean {
        val id = data.optString("id"); val path = data.optString("path")
        val name = data.optString("name").trim().take(100); val text = data.optString("text").trim().take(500).ifEmpty { "Nowa wiadomość" }
        if (!Site.isChat(path) || !Site.sameChat(path, "/messages/t/$id") || name.isEmpty()) return false
        val mark = digest("$id\n$text")
        if (last.getString(id, null) == mark && !data.optBoolean("again")) return false
        val edit = last.edit()
        if (last.all.size > 150) edit.clear()
        edit.putString(id, mark).apply()
        val chat = chats.remove(id) ?: Chat(id, path, name)
        chats[id] = chat // najświeższy na końcu
        while (chats.size > 40) chats.remove(chats.keys.first())
        chat.path = path; chat.name = name
        chat.lines.add(text to System.currentTimeMillis())
        while (chat.lines.size > 6) chat.lines.removeAt(0)
        post(chat, false)
        val url = data.optString("face")
        if (mayLoad(url) && url != chat.faceUrl) loader.execute {
            val face = load(url) ?: return@execute
            main.post { chat.face = face; chat.faceUrl = url; if (showing(id)) post(chat, true) }
        }
        return true
    }

    private fun showing(id: String) = runCatching { manager.activeNotifications.any { it.tag == id } }.getOrDefault(false)

    private fun post(chat: Chat, silent: Boolean) {
        val face = chat.face ?: initials(chat.name)
        val style = if (Build.VERSION.SDK_INT >= 28) Notification.MessagingStyle(Person.Builder().setName("Ty").build()).also { s ->
            val person = Person.Builder().setName(chat.name).setKey(chat.id).setIcon(Icon.createWithBitmap(face)).build()
            chat.lines.forEach { (text, time) -> s.addMessage(text, time, person) }
        } else @Suppress("DEPRECATION") Notification.MessagingStyle("Ty").also { s -> chat.lines.forEach { (text, time) -> s.addMessage(text, time, chat.name) } }
        val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java)
            .setData(Uri.fromParts("mek-chat", chat.id, null)).putExtra(CHAT, chat.path).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        manager.notify(chat.id, NEWS_ID, base().setGroup("czat-${chat.id}").setLargeIcon(face).setContentTitle(chat.name).setContentText(chat.lines.last().first).setStyle(style)
            .setContentIntent(open).setAutoCancel(true).setCategory(Notification.CATEGORY_MESSAGE).setWhen(chat.lines.last().second).setShowWhen(true)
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
