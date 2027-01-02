package com.mek.app

/** Rozpoznawanie adresów i tytułów. Czysty kod bez Androida, sprawdzany zwykłymi testami. */
internal object Site {
    const val START = "https://www.facebook.com/messages"

    private val OWN = listOf("facebook.com", "messenger.com", "fbsbx.com", "fbcdn.net")

    /** Strony, które wolno otworzyć w oknie MEK-a. Reszta idzie do zwykłej przeglądarki. */
    fun isOwn(scheme: String?, host: String?): Boolean =
        scheme.equals("https", true) && host != null &&
            OWN.any { host.equals(it, true) || host.endsWith(".$it", true) }

    /** Serwery, na których Facebook trzyma same pliki: zdjęcia, filmy i dokumenty. */
    fun isFile(scheme: String?, host: String?): Boolean =
        isOwn(scheme, host) && listOf("fbsbx.com", "fbcdn.net").any { host!!.endsWith(".$it", true) }

    /** Skąd wolno pobrać plik. Ciasteczka idą tylko tam, więc każde przekierowanie sprawdzamy od nowa. */
    fun mayFetch(scheme: String?, host: String?, port: Int): Boolean = isOwn(scheme, host) && (port == -1 || port == 443)

    /** Nazwa bez znaków, których nie przyjmie telefon ani komputer. */
    fun fileName(name: String, extension: String, date: String): String {
        val base = name.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), " ").replace(Regex("\\s+"), " ").trim(' ', '.').takeLast(120).ifEmpty { "Messenger $date" }
        return if (extension.isEmpty() || Regex(".+\\.[A-Za-z0-9]{1,8}").matches(base) && name.isNotEmpty()) base else "$base.$extension"
    }

    /** Mikrofon i kamerę dostaje tylko sama strona rozmów. */
    fun mayRecord(scheme: String?, host: String?, port: Int): Boolean =
        scheme.equals("https", true) && (port == -1 || port == 443) &&
            host != null && host.lowercase() in setOf("www.facebook.com", "facebook.com", "m.facebook.com")

    /** Rodzaj strony do dziennika. Nigdy cały adres, bo zawiera numer rozmowy. */
    fun kind(host: String?, path: String?): String {
        val p = path.orEmpty().lowercase()
        fun under(name: String) = p == "/$name" || p.startsWith("/$name/") || p.startsWith("/$name.php")
        return when {
            host == null -> "pusta strona"
            !isOwn("https", host) -> "obca strona"
            under("checkpoint") || under("two_step_verification") || under("two_factor") || under("auth_platform") ->
                "weryfikacja Facebooka"
            under("login") || under("recover") -> "logowanie"
            p.startsWith("/messages/e2ee/") -> "czat szyfrowany"
            p.startsWith("/messages/t/") -> "czat"
            under("messages") -> "lista rozmów"
            p.startsWith("/groupcall") -> "okno rozmowy głosowej lub wideo"
            else -> "inna strona Facebooka"
        }
    }

    /** Dodatki działają tylko na stronie rozmów i tylko po zalogowaniu. */
    fun mayAddOn(scheme: String?, host: String?, port: Int, path: String?, signedIn: Boolean): Boolean =
        signedIn && scheme.equals("https", true) && (port == -1 || port == 443) && host.equals("www.facebook.com", true) &&
            (path == "/messages" || path.orEmpty().startsWith("/messages/"))

    private val CHAT = Regex("/messages/(?:e2ee/)?t/(\\d{1,25})/?")

    /** Okno rozmowy głosowej lub wideo. */
    fun isCall(path: String?) = path != null && (path == "/groupcall" || path.startsWith("/groupcall/"))

    fun isChat(path: String?) = path != null && CHAT.matches(path)

    /** Ten sam identyfikator, także gdy jeden adres jest szyfrowany, a drugi nie. */
    fun sameChat(a: String?, b: String?): Boolean {
        val x = a?.let(CHAT::matchEntire)?.groupValues?.get(1) ?: return false
        return x == b?.let(CHAT::matchEntire)?.groupValues?.get(1)
    }

    /** Pyta stronę rozmowy, czy widać na niej „Zakończono połączenie”. Zwraca tylko tak albo nie. */
    const val CALL_OVER = """(() => { const t = (document.body?.innerText || "").split("\n").map(s => s.trim());
        return t.some(s => /^(zakończono (połączenie|rozmowę)|call ended)\.?${'$'}/i.test(s)) && t.some(s => /^(połącz ponownie|zamknij|call again|close)${'$'}/i.test(s)); })()"""

    /** Licznik nieprzeczytanych z tytułu, np. „(2) Messenger” → 2. Brak licznika → 0. */
    fun unread(title: String?): Int =
        Regex("^\\s*\\((\\d{1,4})\\+?\\)").find(title.orEmpty())?.groupValues?.get(1)?.toIntOrNull() ?: 0

    /** Dokładnie to, co wysyła Chrome na Androidzie po zaznaczeniu „Wersja na komputer”. */
    fun desktopAgent(webViewAgent: String): String {
        val major = Regex("Chrome/(\\d+)").find(webViewAgent)?.groupValues?.get(1) ?: "140"
        return "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/$major.0.0.0 Safari/537.36"
    }
}

/** Mówi, czy licznik w tytule naprawdę urósł. Facebook mruga tytułem („(1) Messenger” i „Ktoś wysłał wiadomość”), a to nie są nowe wiadomości. */
internal class CounterWatch(private val calmMs: Long = 8_000L) {
    private var top = 0
    private var zeroAt = -1L

    fun rose(title: String?, now: Long): Boolean {
        val count = Site.unread(title)
        if (count == 0) { if (zeroAt < 0) zeroAt = now; return false }
        if (zeroAt >= 0 && now - zeroAt > calmMs) top = 0
        zeroAt = -1L
        val more = count > top
        top = count
        return more
    }
}

/** Decyduje, które zmiany tytułu zapisać. Treść tytułu nie jest nigdzie zapisywana. */
internal class TitleWatch(private val quietMs: Long = 60_000L) {
    private var title: String? = null
    private var unread = 0
    private var lastOther = -1L

    /** Wpis do dziennika albo null. */
    fun changed(next: String?, now: Long): String? {
        if (next == title) return null
        title = next
        val count = Site.unread(next)
        if (count != unread) {
            unread = count
            return if (count > 0) "tytuł: nieprzeczytane $count" else "tytuł: brak nieprzeczytanych"
        }
        if (lastOther >= 0 && now - lastOther < quietMs) return null
        lastOther = now
        return "tytuł zmienił się (bez licznika)"
    }
}
