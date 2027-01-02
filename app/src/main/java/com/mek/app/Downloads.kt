package com.mek.app

import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.DocumentsContract
import android.util.Base64
import android.webkit.CookieManager
import android.webkit.MimeTypeMap
import android.webkit.URLUtil
import android.webkit.WebMessage
import android.webkit.WebMessagePort
import android.webkit.WebView
import org.json.JSONArray
import org.json.JSONObject
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.Executors

/**
 * Zapisuje pliki z czatu tam, gdzie wskażesz w oknie Androida. Jeden naraz.
 * Zwykłe pliki pobiera sam MEK. Plik z czatu szyfrowanego istnieje tylko w pamięci strony (adres blob:),
 * więc strona oddaje go w kawałkach, a na koniec sprawdzamy, czy doszedł cały.
 */
internal object Downloads {
    private class Item(val page: WebView, val url: String, val agent: String, val name: String, val mime: String, val key: String)

    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private var item: Item? = null
    private var target: Uri? = null
    private var out: OutputStream? = null
    private var port: WebMessagePort? = null
    private var size = -1L
    private var got = 0L

    private const val ORIGIN = "https://www.facebook.com"
    private const val PART = 384 * 1024
    private const val SILENT = 30_000L

    /** Strona zwalnia plik zaraz po kliknięciu, a my potrzebujemy chwili, żeby po niego sięgnąć. */
    const val KEEP = """(() => { if (window.__mekKeep) return; window.__mekKeep = true;
        const free = URL.revokeObjectURL; URL.revokeObjectURL = url => { setTimeout(() => free.call(URL, url), 60000); }; })()"""

    private const val HOLD = """((url, key) => { if (location.origin !== 'https://www.facebook.com') return '';
        const file = fetch(url).then(r => r.blob()); file.catch(() => {});
        const hear = e => { if (e.data !== key || !e.ports[0]) return; e.stopImmediatePropagation(); stop();
          const port = e.ports[0]; let at = 0;
          file.then(b => { port.onmessage = m => { if (m.data !== 'next') return; if (at >= b.size) return port.postMessage('e');
              const r = new FileReader(), part = b.slice(at, at + $PART); at += part.size;
              r.onload = () => port.postMessage('d' + r.result.slice(r.result.indexOf(',') + 1)); r.onerror = () => port.postMessage('xodczyt'); r.readAsDataURL(part); };
            port.postMessage('s' + b.size); }, e => port.postMessage('x' + e.name)); };
        const stop = () => { removeEventListener('message', hear, true); delete window[key]; };
        window[key] = stop; addEventListener('message', hear, true);
        return [...document.querySelectorAll('a[download]')].find(a => a.href === url)?.getAttribute('download') || ''; })"""

    /** Strona chce zapisać plik. Pytamy, gdzie, a pobieramy dopiero po odpowiedzi. */
    fun start(page: WebView, url: String, agent: String, disposition: String?, type: String?) {
        if (item != null) return Page.tell("Poczekaj, zapisuję poprzedni plik")
        val uri = Uri.parse(url)
        val mime = type.orEmpty().substringBefore(';').trim().lowercase().takeIf { it.contains('/') && it != "application/octet-stream" }
            ?: MimeTypeMap.getSingleton().getMimeTypeFromExtension(uri.lastPathSegment.orEmpty().substringAfterLast('.', "").lowercase()) ?: "application/octet-stream"
        val key = "__mekFile" + UUID.randomUUID().toString().replace("-", "")
        fun ask(name: String) {
            val extension = MimeTypeMap.getSingleton().getExtensionFromMimeType(mime).orEmpty()
            val next = Item(page, url, agent, Site.fileName(name, extension, SimpleDateFormat("yyyy-MM-dd HH.mm.ss", Locale.ROOT).format(Date())), mime, key)
            item = next
            Page.note("pobieranie pliku: ${uri.scheme.orEmpty().take(5)}, ${mime.substringBefore('/')}")
            if (!Page.askWhere(next.name, mime)) { release(next); item = null; Page.tell("Brak aplikacji do zapisania pliku") }
        }
        when {
            url.startsWith("blob:$ORIGIN/") -> page.evaluateJavascript("$HOLD(${JSONObject.quote(url)}, ${JSONObject.quote(key)})") { raw ->
                if (item == null) ask(runCatching { JSONArray("[$raw]").getString(0) }.getOrDefault("").takeIf { it != "null" }.orEmpty())
            }
            uri.scheme == "data" && url.length < 30_000_000 -> ask("")
            Site.mayFetch(uri.scheme, uri.host, uri.port) -> ask(URLUtil.guessFileName(url, disposition, mime))
            else -> { Page.note("pobieranie pliku: nieznany adres (${uri.scheme.orEmpty().take(10)})"); Page.tell("Tego pliku nie umiem pobrać") }
        }
    }

    /** Wybrane miejsce albo null, gdy rezygnujesz. */
    fun saveTo(place: Uri?) {
        val now = item ?: return
        if (place == null) { release(now); item = null; return Page.note("pobieranie pliku: anulowane") }
        target = place; got = 0L; size = -1L
        out = runCatching { Page.context.contentResolver.openOutputStream(place, "w") }.getOrNull() ?: return finish(now, "zapis")
        Page.tell("Zapisuję plik…")
        if (now.url.startsWith("blob:")) return fromPage(now)
        val stream = out!!
        worker.execute {
            val error = runCatching { if (now.url.startsWith("data:")) stream.write(data(now.url)) else fetch(now, stream) }.exceptionOrNull()
            main.post { finish(now, error?.let { it.message?.take(40) ?: it.javaClass.simpleName }) }
        }
    }

    private fun data(url: String): ByteArray {
        val head = url.substringBefore(','); val body = url.substringAfter(',')
        return if (head.endsWith(";base64")) Base64.decode(Uri.decode(body), Base64.DEFAULT) else Uri.decode(body).toByteArray()
    }

    private fun fetch(now: Item, stream: OutputStream) {
        var address = now.url
        repeat(6) {
            val url = URL(address)
            require(Site.mayFetch(url.protocol, url.host, url.port)) { "obcy adres" }
            val link = (url.openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false; connectTimeout = 15_000; readTimeout = 30_000; useCaches = false
                setRequestProperty("User-Agent", now.agent); setRequestProperty("Referer", "$ORIGIN/"); setRequestProperty("Accept-Encoding", "identity")
                CookieManager.getInstance().getCookie(address)?.let { cookie -> setRequestProperty("Cookie", cookie) }
            }
            try {
                val code = link.responseCode
                if (code in 300..399) { address = URL(url, requireNotNull(link.getHeaderField("Location")) { "kod $code" }).toString(); return@repeat }
                require(code == 200) { "kod $code" }
                val length = link.contentLengthLong
                val copied = link.inputStream.use { it.copyTo(stream, 64 * 1024) }
                require(length < 0 || copied == length) { "niepełny" }
                return
            } finally { link.disconnect() }
        }
        error("za dużo przekierowań")
    }

    // ---- plik z pamięci strony ----

    private val tooLong = Runnable { item?.let { finish(it, "strona milczy") } }
    private fun waitMore() { main.removeCallbacks(tooLong); main.postDelayed(tooLong, SILENT) }

    private fun fromPage(now: Item) {
        val ends = runCatching { now.page.createWebMessageChannel() }.getOrNull() ?: return finish(now, "strona")
        port = ends[0]
        ends[0].setWebMessageCallback(object : WebMessagePort.WebMessageCallback() {
            override fun onMessage(from: WebMessagePort, message: WebMessage) { if (item === now) heard(now, message.data.orEmpty()) }
        })
        waitMore()
        now.page.postWebMessage(WebMessage(now.key, arrayOf(ends[1])), Uri.parse(ORIGIN))
    }

    private fun heard(now: Item, text: String) {
        waitMore()
        when (text.firstOrNull()) {
            's' -> { size = text.drop(1).toLongOrNull() ?: return finish(now, "rozmiar"); port?.postMessage(WebMessage("next")) }
            'd' -> {
                val stream = out ?: return
                worker.execute {
                    val done = runCatching { Base64.decode(text.substring(1), Base64.DEFAULT).also { stream.write(it) }.size }
                    main.post {
                        if (item !== now) return@post
                        got += done.getOrNull() ?: return@post finish(now, "zapis")
                        port?.postMessage(WebMessage("next"))
                    }
                }
            }
            'e' -> finish(now, if (got == size) null else "niepełny")
            else -> finish(now, text.drop(1).take(40))
        }
    }

    private fun release(now: Item) { if (now.url.startsWith("blob:")) runCatching { now.page.evaluateJavascript("window.${now.key}?.()", null) } }

    /** Nieudany zapis nie zostawia uszkodzonego pliku. */
    private fun finish(now: Item, error: String?) {
        if (item !== now) return
        main.removeCallbacks(tooLong)
        runCatching { port?.close() }; port = null
        val stream = out; val place = target
        item = null; out = null; target = null
        release(now)
        worker.execute {
            val why = error ?: runCatching { stream?.close() }.exceptionOrNull()?.let { "zapis" }
            if (why != null) { runCatching { stream?.close() }; if (place != null) runCatching { DocumentsContract.deleteDocument(Page.context.contentResolver, place) } }
            main.post {
                Page.note(if (why == null) "plik zapisany" else "plik niezapisany ($why)")
                Page.tell(if (why == null) "Zapisano: ${now.name}" else "Nie udało się zapisać pliku")
            }
        }
    }
}
