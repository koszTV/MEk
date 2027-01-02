package com.mek.app

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.MutableContextWrapper
import android.graphics.Bitmap
import android.net.ConnectivityManager
import android.net.Network
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.webkit.ConsoleMessage
import android.webkit.CookieManager
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import org.json.JSONObject
import java.util.UUID

/**
 * WebView zamraża stronę kilka minut po zejściu okna z ekranu, także gdy działa usługa. Z [awake] strona dalej pracuje,
 * a o tym, że nikt nie patrzy, dowiaduje się ze skryptu ukryty.js. Dlatego włączamy to dopiero, gdy skrypt już jest.
 */
internal class PageView(context: Context) : WebView(MutableContextWrapper(context)) {
    var awake = false
    override fun onWindowVisibilityChanged(visibility: Int) =
        super.onWindowVisibilityChanged(if (awake) View.VISIBLE else visibility)
}

/**
 * Jedna strona rozmów na całą aplikację. Okno ją tylko pokazuje: po zamknięciu okna strona może dalej nasłuchiwać,
 * a po otwarciu wraca ta sama, już wczytana. Wszystko dzieje się w głównym wątku.
 */
@SuppressLint("StaticFieldLeak") // trzyma kontekst aplikacji, a okno tylko od attach do detach
internal object Page {
    /** To, co umie tylko widoczne okno. */
    interface Screen {
        val activity: Activity
        fun place(view: WebView)
        fun address(secure: Boolean, host: String)
        fun bar(visible: Boolean)
        fun menu()
        fun files(callback: ValueCallback<Array<Uri>>, params: WebChromeClient.FileChooserParams): Boolean
        fun record(request: PermissionRequest)
        fun recordCanceled(request: PermissionRequest)
        fun say(text: String)
        /** Pyta, gdzie zapisać plik. Odpowiedź trafia do [Downloads.saveTo]. */
        fun where(name: String, mime: String): Boolean
        /** Okno rozmowy głosowej lub wideo nad listą. Null: rozmowa skończona. */
        fun call(view: WebView?)
        /** True, gdy okno rozmowy zasłania listę. */
        fun callInFront(): Boolean
    }

    private lateinit var app: Context
    val context: Context get() = app
    fun tell(text: String) { screen?.say(text) }
    fun askWhere(name: String, mime: String) = screen?.where(name, mime) ?: false
    lateinit var store: PackStore private set
    lateinit var pack: Pack
    lateinit var notifier: Notifier private set
    var view: PageView? = null; private set
    private var screen: Screen? = null
    var visible = false; private set
    private var away = false
    var kind = ""; private set
    private val token = UUID.randomUUID().toString() // inny przy każdym uruchomieniu
    private val handler = Handler(Looper.getMainLooper())
    private var titles = TitleWatch()
    private var counter = CounterWatch()
    private var answered = 0L
    private var newsAt = 0L
    private var call: PageView? = null
    private var inCall = false
    private var over = false // strona pokazuje „Zakończono połączenie”
    val talking get() = inCall && !over
    val callPage: WebView? get() = call
    private var goneAt = 0L
    private var startedAt = 0L
    private var failures = 0
    private var broken: String? = null // adres, który się nie wczytał
    private var brokenAt = -10_000L
    private var tryingAt = 0L // trwa łączenie, 0: nie
    var patience = 30_000L // tyle czekamy na odpowiedź, przy kolejnych próbach dłużej
    private var deaf = 0
    private var awayAt = 0L
    private var worst = 0L
    private var wanted: String? = null
    private val prefs get() = app.getSharedPreferences("mek", Context.MODE_PRIVATE)

    var layout: Boolean
        get() = prefs.getBoolean("layout", true)
        set(value) = prefs.edit().putBoolean("layout", value).apply()

    /** Rozmowy w osobnym oknie, jak w zwykłej przeglądarce. Wyłączenie wraca do zachowania z 0.3. */
    var callWindow: Boolean
        get() = prefs.getBoolean("callWindow", true)
        set(value) { prefs.edit().putBoolean("callWindow", value).apply(); view?.settings?.setSupportMultipleWindows(value) }

    fun note(text: String) = Journal.add(app, (if (visible) "" else "[w tle] ") + text)

    /** Przygotowuje aplikację, a przy [load] także stronę. Bezpieczne do wielokrotnego wołania. */
    fun ready(context: Context, load: Boolean) {
        if (!::app.isInitialized) {
            app = context.applicationContext
            store = PackStore(app)
            pack = store.active()
            notifier = Notifier(app)
            watchNetwork()
            val engine = WebView.getCurrentWebViewPackage()?.versionName ?: "nieznany"
            Journal.add(app, "start MEK-a, Android ${android.os.Build.VERSION.RELEASE}, WebView $engine, zalogowanie z poprzedniego razu: ${if (signedIn()) "jest" else "brak"}")
        }
        if (load && view == null) open()
    }

    private fun open() {
        view?.let { (it.parent as? ViewGroup)?.removeView(it); it.destroy() }
        val fresh = PageView(app)
        view = fresh
        titles = TitleWatch(); counter = CounterWatch(); kind = ""
        answered = SystemClock.elapsedRealtime()
        configure(fresh)
        val owner = screen
        if (owner != null) { (fresh.context as MutableContextWrapper).baseContext = owner.activity; owner.place(fresh) }
        else {
            // Bez okna strona i tak musi mieć rozmiar telefonu. Na szerokiej Facebook sam otwiera ostatni czat.
            val m = app.resources.displayMetrics
            val w = minOf(m.widthPixels, m.heightPixels); val h = maxOf(m.widthPixels, m.heightPixels)
            fresh.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
            fresh.layout(0, 0, w, h)
        }
        attempt(Site.START)
        handler.removeCallbacks(tick); handler.postDelayed(tick, TICK)
    }

    fun attach(owner: Screen) {
        screen?.let { detach(it, true) }
        screen = owner
        ready(owner.activity, false)
        val page = view ?: return open()
        (page.parent as? ViewGroup)?.removeView(page)
        (page.context as MutableContextWrapper).baseContext = owner.activity
        owner.place(page)
        call?.let { (it.context as MutableContextWrapper).baseContext = owner.activity; if (inCall) owner.call(it) }
        show(page.url)
        syncBar()
    }

    /** Okno znika. Strona zostaje, jeśli ma nasłuchiwać. */
    fun detach(owner: Screen, keep: Boolean) {
        if (screen !== owner) return
        screen = null
        call?.let { (it.parent as? ViewGroup)?.removeView(it); (it.context as MutableContextWrapper).baseContext = app }
        val page = view ?: return
        (page.parent as? ViewGroup)?.removeView(page)
        (page.context as MutableContextWrapper).baseContext = app
        if (!keep) close()
    }

    fun close() {
        handler.removeCallbacksAndMessages(null)
        broken = null; deaf = 0; tryingAt = 0L
        endCall()
        job?.let { job = null; it.done(false, "strona") }
        view?.destroy()
        view = null
    }

    fun seen(now: Boolean) {
        if (now == visible) return
        if (now) {
            visible = true
            if (away) note("wrócił na ekran")
            if (away && ListenService.enabled(app)) {
                val t = SystemClock.elapsedRealtime()
                note("nasłuch w tle: ${(t - awayAt) / 60_000L} min, najdłuższa cisza strony ${maxOf(worst, t - maxOf(answered, awayAt)) / 1000L} s")
            }
            notifier.quiet(); hide(false); openWanted(); retrySoon()
        }
        else { CookieManager.getInstance().flush(); note("zszedł z ekranu"); visible = false; away = true; awayAt = SystemClock.elapsedRealtime(); worst = 0L; hide(true) }
        ListenService.sync()
    }

    private fun hide(gone: Boolean) {
        // Bez nasłuchu nic nie udajemy: WebView sam mówi stronie, że jest niewidoczna.
        view?.evaluateJavascript("window.__mekHidden?.(${gone && ListenService.enabled(app)})", null)
    }

    /** Po włączeniu albo wyłączeniu nasłuchu strona musi wczytać się z innym zestawem skryptów. */
    fun listenChanged() { view?.awake = false; view?.reload() }

    // ---- wczytywanie strony ----

    @SuppressLint("SetJavaScriptEnabled")
    private fun configure(page: PageView) {
        CookieManager.getInstance().apply { setAcceptCookie(true); setAcceptThirdPartyCookies(page, true) }
        page.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false)
        page.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            mediaPlaybackRequiresUserGesture = false
            setSupportZoom(true); builtInZoomControls = true; displayZoomControls = false
            useWideViewPort = false
            loadWithOverviewMode = false
            javaScriptCanOpenWindowsAutomatically = true // przycisk Odbierz naciska skrypt, a rozmowa otwiera okno
            setSupportMultipleWindows(callWindow)
            userAgentString = Site.desktopAgent(WebSettings.getDefaultUserAgent(app))
        }
        page.setDownloadListener { url, agent, disposition, mime, _ -> if (visible && page === view) Downloads.start(page, url, agent, disposition, mime) }
        page.webViewClient = Client()
        page.webChromeClient = Chrome()
    }

    private fun file(page: WebView, uri: Uri) = Downloads.start(page, uri.toString(), page.settings.userAgentString, null, null)

    private class Client : WebViewClient() {
        override fun shouldOverrideUrlLoading(from: WebView, request: WebResourceRequest): Boolean {
            val uri = request.url
            // Plik otwarty na miejscu strony zabrałby całą listę rozmów, więc go zapisujemy.
            if (request.isForMainFrame && request.hasGesture() && from === view && visible && mayAddOn() && Site.isFile(uri.scheme, uri.host)) { file(from, uri); return true }
            if (!request.isForMainFrame || Site.isOwn(uri.scheme, uri.host)) return false
            val window = screen?.takeIf { visible } ?: return true // w tle niczego nie otwieramy
            if (uri.scheme == "https" || uri.scheme == "http") {
                note("link otwarty w przeglądarce")
                runCatching { window.activity.startActivity(Intent(Intent.ACTION_VIEW, uri).addCategory(Intent.CATEGORY_BROWSABLE)) }
            } else {
                note("strona chciała otworzyć inną aplikację (${uri.scheme.orEmpty().take(20)})")
                // Przy połączeniach Facebook zawsze próbuje najpierw oficjalnej aplikacji. To nic nie psuje.
                if (!uri.scheme.orEmpty().startsWith("fb") && uri.scheme != "intent") window.say("Strona odsyła do innej aplikacji. Zapisałem to w dzienniku.")
            }
            return true
        }

        override fun onPageStarted(from: WebView, url: String?, favicon: Bitmap?) {
            if (from !== view) return
            view?.awake = false
            startedAt = SystemClock.elapsedRealtime()
            answeredBack()
            // Zgłoszenie błędu i start strony z błędem mogą przyjść w dowolnej kolejności.
            if (startedAt - brokenAt > 1000L) mended()
            screen?.bar(true)
            moved(url)
            syncBar()
        }

        override fun onPageCommitVisible(from: WebView, url: String?) { if (from === view) addOns() }
        override fun onPageFinished(from: WebView, url: String?) {
            if (from !== view) return
            if (broken == null) failures = 0
            addOns()
            syncBar()
            if (mayAddOn()) openWanted()
        }

        // Facebook przechodzi między rozmowami bez ładowania strony od nowa.
        override fun doUpdateVisitedHistory(from: WebView, url: String?, isReload: Boolean) {
            if (from !== view) return
            moved(url)
            addOns()
        }

        override fun onReceivedError(from: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (from !== view || !request.isForMainFrame) return
            note("strona nie wczytała się: błąd ${error.errorCode}")
            failed(request.url.toString())
        }

        override fun onReceivedHttpError(from: WebView, request: WebResourceRequest, response: WebResourceResponse) {
            if (request.isForMainFrame) note("Facebook odpowiedział kodem ${response.statusCode}")
        }

        override fun onRenderProcessGone(from: WebView, detail: RenderProcessGoneDetail): Boolean {
            if (from !== view) return true
            note("strona padła" + if (detail.didCrash()) " (awaria)" else " (Android zabrał pamięć)")
            val again = SystemClock.elapsedRealtime() - goneAt < 60_000L && goneAt > 0L
            goneAt = SystemClock.elapsedRealtime()
            close()
            // Druga awaria w ciągu minuty: odczekaj, żeby nie kręcić się w kółko.
            handler.postDelayed({ if (view == null && (screen != null || ListenService.enabled(app))) open() }, if (again) 60_000L else 300L)
            return true
        }
    }

    private class Chrome : WebChromeClient() {
        override fun onConsoleMessage(message: ConsoleMessage): Boolean {
            val start = "mek:$token:"
            if (!message.message().startsWith(start)) return super.onConsoleMessage(message)
            heard(message.message().removePrefix(start))
            return true
        }

        override fun onReceivedTitle(from: WebView, title: String?) {
            if (from !== view) return
            titles.changed(title, SystemClock.elapsedRealtime())?.let { note(it) }
            val more = counter.rose(title, SystemClock.elapsedRealtime())
            // Zaraz po wczytaniu licznik dopiero się ustala, więc wtedy nic nie znaczy.
            if (more && !visible && ListenService.enabled(app) && SystemClock.elapsedRealtime() - startedAt > 60_000L) doubleCheck()
        }

        override fun onCreateWindow(from: WebView, isDialog: Boolean, isUserGesture: Boolean, result: Message): Boolean {
            if (from !== view || !visible) return false
            return newWindow(result)
        }

        /** Bez tego WebView rysuje na filmach szare kółko, które Messenger bierze za ich miniaturę. */
        override fun getDefaultVideoPoster(): Bitmap = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)

        override fun onCloseWindow(window: WebView) { if (window === call) endCall() }

        override fun onShowFileChooser(from: WebView, callback: ValueCallback<Array<Uri>>, params: FileChooserParams) =
            screen?.files(callback, params) ?: false

        override fun onPermissionRequest(request: PermissionRequest) { screen?.takeIf { visible }?.record(request) ?: request.deny() }
        override fun onPermissionRequestCanceled(request: PermissionRequest) { screen?.recordCanceled(request) }
    }

    /** Licznik w tytule urósł. Jeśli skrypt nie rozpoznał od kogo, i tak daj znać, że coś przyszło. */
    private fun doubleCheck() {
        val since = SystemClock.elapsedRealtime()
        handler.postDelayed({
            if (visible || newsAt >= since - 10_000L) return@postDelayed
            note("licznik urósł, ale nie rozpoznałem czatu")
            notifier.unknown()
        }, 7_000L)
    }

    // ---- brak połączenia ----

    private fun failed(url: String) {
        broken = url
        brokenAt = SystemClock.elapsedRealtime()
        answeredBack()
        handler.removeCallbacks(retry)
        if (visible || ListenService.enabled(app)) handler.postDelayed(retry, minOf(300L, 10L shl minOf(failures++, 5)) * 1000L)
        show(url)
        ListenService.sync()
    }

    private fun mended() {
        if (broken == null) return
        broken = null
        handler.removeCallbacks(retry)
        ListenService.sync()
    }

    private val retry = Runnable {
        val url = broken ?: return@Runnable
        if (!visible && !ListenService.enabled(app)) return@Runnable // spróbujemy po powrocie na ekran
        val uri = Uri.parse(url)
        attempt(if (Site.isOwn(uri.scheme, uri.host) && uri.port == -1) url else Site.START)
    }

    /** Łączy się i pilnuje czasu. Bez tego martwe połączenie wisi kilka minut, a na ekranie nic się nie dzieje. */
    fun attempt(url: String) {
        val page = view ?: return
        handler.removeCallbacks(retry); handler.removeCallbacks(tooLong)
        tryingAt = SystemClock.elapsedRealtime()
        brokenAt = -10_000L // od teraz liczy się tylko błąd tej próby, a nie poprzedniej
        handler.postDelayed(tooLong, patience * minOf(3, failures + 1))
        page.loadUrl(url)
        asked = url
        show(url)
    }

    private var asked = Site.START
    private fun answeredBack() { tryingAt = 0L; handler.removeCallbacks(tooLong) }

    private val tooLong = Runnable {
        if (tryingAt == 0L) return@Runnable
        note("Facebook nie odpowiada od ${(SystemClock.elapsedRealtime() - tryingAt) / 1000L} s" + if (vpn()) " (VPN włączony)" else "")
        view?.stopLoading()
        failed(asked)
    }

    val offline get() = broken != null || tryingAt != 0L

    /** „Odśwież stronę” z menu. Przy braku połączenia próbuje od razu, ale nie przerywa próby, która dopiero ruszyła. */
    fun refresh() {
        if (view == null) return
        if (broken == null && tryingAt == 0L) { view?.reload(); return }
        screen?.say("Łączę z Facebookiem…")
        if (tryingAt != 0L && SystemClock.elapsedRealtime() - tryingAt < 8_000L) return
        failures = 0
        attempt(Site.START)
    }

    private fun vpn() = runCatching {
        val net = app.getSystemService(ConnectivityManager::class.java)
        net.getNetworkCapabilities(net.activeNetwork)?.hasTransport(android.net.NetworkCapabilities.TRANSPORT_VPN) == true
    }.getOrDefault(false)

    /** Wrócił internet albo okno: nie czekaj na kolejną próbę. */
    private fun retrySoon() { if (broken != null || tryingAt != 0L && SystemClock.elapsedRealtime() - tryingAt > 3_000L) { if (broken == null) broken = asked; failures = 0; handler.removeCallbacks(retry); handler.postDelayed(retry, 1500L) } }

    private fun watchNetwork() = runCatching {
        app.getSystemService(ConnectivityManager::class.java).registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) { handler.post { retrySoon() } }
        })
    }

    private fun moved(url: String?) {
        show(url)
        val uri = url?.let(Uri::parse)
        val next = Site.kind(uri?.host, uri?.path)
        if (next == kind) return
        kind = next
        note("$next (zalogowanie: ${if (signedIn()) "jest" else "brak"})")
        if (next == "logowanie" || next == "weryfikacja Facebooka") { if (!visible && ListenService.enabled(app)) notifier.signIn() } else if (signedIn()) notifier.signedIn()
        ListenService.sync()
    }

    private fun show(url: String?) {
        val uri = url?.let(Uri::parse)
        if (tryingAt != 0L) screen?.address(false, "Łączę z Facebookiem…")
        else if (broken != null) screen?.address(false, if (vpn()) "Brak połączenia (masz VPN), próbuję" else "Brak połączenia, próbuję ponownie")
        else screen?.address(uri?.scheme == "https", uri?.host.orEmpty())
    }

    /** Sprawdza tylko, czy ciasteczko zalogowania istnieje. Jego treść nigdzie nie trafia. */
    fun signedIn() = CookieManager.getInstance().getCookie("https://www.facebook.com").orEmpty()
        .split(';').any { it.trim().startsWith("c_user=") }

    // ---- dodatki ----

    fun mayAddOn(): Boolean {
        val uri = view?.url?.let(Uri::parse) ?: return false
        return Site.mayAddOn(uri.scheme, uri.host, uri.port, uri.path, signedIn())
    }

    /** Skrypty same pilnują, żeby nie uruchomić się dwa razy. Adres sprawdza MEK i jeszcze raz sama strona. */
    private fun addOns() {
        val page = view ?: return
        if (!mayAddOn()) return
        val listen = ListenService.enabled(app)
        page.evaluateJavascript(Downloads.KEEP, null)
        for (script in pack.scripts) {
            if (script.whenRun == "messages" && layout || script.whenRun == "listen" && listen) page.evaluateJavascript(guarded(script.code), null)
        }
        if (listen) page.evaluateJavascript("window.__mekHidden?.(${!visible}) === true") { if (page === view) page.awake = it == "true" }
    }

    private fun guarded(code: String) = "(() => { if (location.origin !== 'https://www.facebook.com' || !/^\\/messages(\\/|$)/.test(location.pathname)) return;\n" +
        code.replace("__MEK_TOKEN__", token).replace("__MEK_SINCE__", since().toString()) + "\n})()"

    /** Od kiedy szukać zaległych wiadomości. Gdy okno jest otwarte, nie ma czego nadrabiać. */
    private fun since(): Long {
        val last = prefs.getLong("beat", 0L)
        return if (visible || last <= 0L || System.currentTimeMillis() - last !in 0..12 * 3_600_000L) 0L else last
    }

    private val barCheck = Runnable {
        val page = view
        if (page == null || !mayAddOn()) screen?.bar(true)
        else page.evaluateJavascript("window.__mekLayout?.status().said") { screen?.bar(it != "\"ready\"") }
    }

    /** Zdarzenia wczytywania i wiadomości ze strony nie mają stałej kolejności, więc na koniec pytamy o stan wprost. */
    private fun syncBar() { handler.removeCallbacks(barCheck); handler.postDelayed(barCheck, 1200L) }

    /** Jedyne, co dodatek może powiedzieć aplikacji. */
    private fun heard(message: String) {
        val word = message.substringBefore(' ')
        when (word) {
            "menu" -> if (mayAddOn()) screen?.menu()
            "ready" -> if (mayAddOn()) screen?.bar(false)
            "off", "nomenu", "error", "undone-list", "undone-chat", "undone-new" -> {
                screen?.bar(true)
                if (word != "off") note("układ: " + when (word) {
                    "nomenu" -> "brak miejsca na przycisk menu"
                    "error" -> "błąd, wyłączony na tym ekranie"
                    "undone-list" -> "wycofany na liście"
                    "undone-new" -> "wycofany na ekranie nowej wiadomości"
                    else -> "wycofany w czacie"
                })
            }
            "done" -> {
                val data = runCatching { JSONObject(message.substringAfter(' ')) }.getOrNull() ?: return
                val now = job?.takeIf { it.key == data.optString("job") } ?: return
                finish(now, data.optBoolean("ok"), data.optString("why"))
            }
            "hush" -> runCatching { JSONObject(message.substringAfter(' ')) }.getOrNull()?.let { notifier.hush(it.optString("id"), true) }
            "news", "read" -> {
                val data = runCatching { JSONObject(message.substringAfter(' ')) }.getOrNull() ?: return
                if (!mayAddOn() || !ListenService.enabled(app)) return
                if (word == "read") return notifier.read(data.optString("id"))
                newsAt = SystemClock.elapsedRealtime()
                if (visible) return // właśnie patrzysz na rozmowy
                if (notifier.news(data)) note(if (data.optBoolean("call")) "powiadomienie o połączeniu" else "powiadomienie o nowej wiadomości")
            }
        }
    }

    // ---- okno rozmowy ----

    private fun newWindow(result: Message): Boolean {
        endCall()
        val window = PageView(app)
        screen?.let { (window.context as MutableContextWrapper).baseContext = it.activity }
        call = window
        configure(window)
        window.awake = true
        window.settings.setSupportMultipleWindows(false)
        window.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(from: WebView, request: WebResourceRequest) = request.isForMainFrame && route(from, request.url)
            override fun onPageStarted(from: WebView, url: String?, favicon: Bitmap?) { url?.let { route(from, Uri.parse(it)) } }
            override fun onRenderProcessGone(from: WebView, detail: RenderProcessGoneDetail): Boolean { if (from === call) endCall(); return true }
        }
        (result.obj as WebView.WebViewTransport).webView = window
        result.sendToTarget()
        return true
    }

    /** Nowe okno zostaje tylko dla rozmowy. Inne strony Facebooka wracają do głównego okna, a obce idą do przeglądarki. */
    private fun route(from: WebView, uri: Uri): Boolean {
        if (from !== call || uri.scheme == "about") return false
        if (Site.isOwn(uri.scheme, uri.host) && Site.isCall(uri.path)) {
            if (!inCall) { inCall = true; over = false; handler.removeCallbacks(callCheck); handler.postDelayed(callCheck, 2500L); note("okno rozmowy otwarte"); from.keepScreenOn = true; screen?.call(from); ListenService.sync() }
            return false
        }
        val stay = inCall && Site.isOwn(uri.scheme, uri.host)
        if (stay) return false // rozmowa sama przechodzi na kolejne strony, np. po zakończeniu
        val window = screen
        if (Site.isFile(uri.scheme, uri.host)) view?.let { file(it, uri) }
        else if (Site.isOwn(uri.scheme, uri.host)) view?.loadUrl(uri.toString())
        else if (uri.scheme == "https" || uri.scheme == "http") {
            note("link otwarty w przeglądarce")
            runCatching { window?.activity?.startActivity(Intent(Intent.ACTION_VIEW, uri).addCategory(Intent.CATEGORY_BROWSABLE)) }
        } else { note("strona chciała otworzyć inną aplikację (${uri.scheme.orEmpty().take(20)})"); if (inCall) return true }
        handler.post { if (from === call) endCall() }
        return true
    }

    /** Pyta okno rozmowy, czy już się skończyła. Zakończona rozmowa nie trzyma mikrofonu ani zielonego paska. */
    private val callCheck = object : Runnable {
        override fun run() {
            val window = call ?: return
            handler.postDelayed(this, 2500L)
            val uri = Uri.parse(window.url.orEmpty())
            if (!Site.isOwn(uri.scheme, uri.host) || !Site.isCall(uri.path)) return
            window.evaluateJavascript(Site.CALL_OVER) { if (window === call) ended(it == "true") }
        }
    }

    private fun ended(now: Boolean) {
        if (now != over) {
            over = now
            if (now) note("rozmowa zakończona")
            call?.keepScreenOn = !now
            ListenService.sync()
        }
        // Gdy patrzysz na okno, zostaje „Połącz ponownie”. Gdy nie, nie ma czego trzymać.
        if (over && (!visible || screen?.callInFront() != true)) endCall()
    }

    fun endCall() {
        val window = call ?: return
        val was = inCall
        call = null; inCall = false; over = false
        handler.removeCallbacks(callCheck)
        screen?.call(null)
        (window.parent as? ViewGroup)?.removeView(window)
        window.stopLoading()
        window.destroy()
        if (was) { note("okno rozmowy zamknięte"); ListenService.sync() }
    }

    /** Odbierz albo Odrzuć: naciska przycisk, który strona pokazuje przy połączeniu. */
    fun press(what: String, done: (Boolean) -> Unit) {
        val page = view ?: return done(false)
        if (!mayAddOn() || what != "answer" && what != "decline") return done(false)
        page.evaluateJavascript("window.__mekAct?.$what() === true") { done(it == "true") }
    }

    /** Strona potrzebuje chwili, zanim po powrocie na ekran pokaże okno połączenia. */
    fun answer() {
        val until = SystemClock.elapsedRealtime() + 12_000L
        fun attempt() {
            if (inCall) return
            if (SystemClock.elapsedRealtime() > until) { note("odebranie z powiadomienia: nie widać przycisku"); screen?.say("Nie widzę przycisku odbierania. Połączenie mogło się skończyć."); return }
            if (!visible) { handler.postDelayed({ attempt() }, 300L); return }
            press("answer") { if (it) note("odebranie z powiadomienia") else handler.postDelayed({ attempt() }, 500L) }
        }
        attempt()
    }

    // ---- polecenia z powiadomień ----

    private class Job(val what: String, val id: String, val path: String, val name: String, val text: String, val done: (Boolean, String) -> Unit) {
        val key = UUID.randomUUID().toString()
        val since = SystemClock.elapsedRealtime()
    }
    private val jobs = ArrayDeque<Job>()
    private var job: Job? = null

    /** Jedno polecenie naraz, po kolei. Każde kończy się dokładnie jedną odpowiedzią. */
    fun act(what: String, id: String, path: String, name: String, text: String, done: (Boolean, String) -> Unit) {
        jobs.add(Job(what, id, path, name, text, done)); nextJob()
    }

    private fun nextJob() {
        if (job != null) return
        val next = jobs.firstOrNull() ?: return
        // Po restarcie strona może się jeszcze wczytywać.
        if (view == null || !mayAddOn() || broken != null) {
            if (SystemClock.elapsedRealtime() - next.since > 40_000L) { jobs.removeFirst(); next.done(false, "strona"); nextJob() }
            else handler.postDelayed({ nextJob() }, 1500L)
            return
        }
        jobs.removeFirst(); job = next
        val args = listOfNotNull(next.key, next.id, next.path.takeIf { next.what == "reply" }, next.name.takeIf { next.what == "reply" }, next.text.takeIf { next.what == "reply" })
        view?.evaluateJavascript("window.__mekAct ? window.__mekAct.${if (next.what == "reply") "reply" else "read"}(${args.joinToString(",") { JSONObject.quote(it) }}) === true : false") {
            if (it != "true") finish(next, false, "strona")
        }
        // Po wysłaniu do strony nie wiemy, na czym stanęło, więc brak odpowiedzi to „niepewne”, a nie „nie wysłano”.
        handler.postDelayed({ finish(next, false, "niepewne") }, 35_000L)
    }

    private fun finish(which: Job, ok: Boolean, why: String) {
        if (job !== which) return
        job = null
        which.done(ok, why)
        handler.postDelayed({ nextJob() }, 600L)
    }

    // ---- nasłuch ----

    /** Co 15 s sprawdza, czy strona żyje. Przerwy trafiają do dziennika, a milcząca strona jest wymieniana. */
    private val tick = object : Runnable {
        override fun run() {
            val page = view ?: return
            handler.postDelayed(this, TICK)
            if (visible || !ListenService.enabled(app)) { answered = SystemClock.elapsedRealtime(); return }
            val silent = SystemClock.elapsedRealtime() - answered
            if (silent > SILENT) { note("strona nie odpowiada od ${silent / 60_000L} min, wczytuję od nowa"); return open() }
            page.evaluateJavascript("window.__mekNews ? window.__mekNews.scan() : 1") {
                if (page !== view || it.isNullOrEmpty() || it == "null") return@evaluateJavascript
                val now = SystemClock.elapsedRealtime()
                worst = maxOf(worst, now - answered)
                if (now - answered > 90_000L) note("przerwa ${(now - answered) / 60_000L} min: Android uśpił MEK-a")
                answered = now
                // Strona żyje, ale skrypt powiadomień w niej nie działa, np. po błędzie serwera. Po 5 minutach wczytaj od nowa.
                deaf = if (it == "1" && broken == null && signedIn()) deaf + 1 else 0
                if (deaf >= 20) { deaf = 0; note("strona nie nasłuchuje, wczytuję od nowa"); return@evaluateJavascript open() }
                if ((it.toDoubleOrNull() ?: 0.0) > 1e12 && System.currentTimeMillis() - prefs.getLong("beat", 0L) > 45_000L)
                    prefs.edit().putLong("beat", System.currentTimeMillis()).apply()
            }
        }
    }

    fun status(): String = when {
        view == null -> "Łączenie"
        broken != null -> "Brak połączenia z Facebookiem, próbuję ponownie"
        kind == "logowanie" || kind == "weryfikacja Facebooka" -> "Zaloguj się w MEK-u, żeby dostawać powiadomienia"
        else -> "Nasłuchuje nowych wiadomości"
    }

    /** Czat z powiadomienia. Tylko sprawdzony adres z identyfikatorem, nigdy nazwa. */
    fun openChat(path: String) { if (Site.isChat(path)) { wanted = path; openWanted() } }

    private fun openWanted() {
        val path = wanted ?: return
        val page = view ?: return
        if (!visible || !mayAddOn()) return
        wanted = null
        page.evaluateJavascript("window.__mekNews?.open(${JSONObject.quote(path)}) === true") {
            if (it != "true") return@evaluateJavascript page.loadUrl("https://www.facebook.com$path")
            handler.postDelayed({
                if (page === view && visible && !Site.sameChat(page.url?.let(Uri::parse)?.path, path)) page.loadUrl("https://www.facebook.com$path")
            }, 2500L)
        }
    }

    private const val TICK = 15_000L
    private const val SILENT = 4 * 60_000L
}
