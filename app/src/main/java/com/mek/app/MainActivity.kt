package com.mek.app

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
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
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

/**
 * Mała próba: sama strona w oknie WebView. MEK nie wstrzykuje do niej żadnego skryptu
 * i nie daje jej żadnego mostu do telefonu.
 */
class MainActivity : Activity() {
    private lateinit var root: LinearLayout
    private lateinit var address: TextView
    private lateinit var webView: WebView
    private val prefs by lazy { getSharedPreferences("mek_trial", MODE_PRIVATE) }
    private val titles = TitleWatch()
    private var inBackground = false
    private var lastKind = ""
    private var files: ValueCallback<Array<Uri>>? = null
    private var recording: PermissionRequest? = null
    private var lastBack = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        address = TextView(this).apply {
            textSize = 13f; setPadding(dp(12), 0, dp(12), 0); gravity = Gravity.CENTER_VERTICAL
            setTextColor(0xFFC9CEDA.toInt()); setSingleLine()
        }
        val menu = TextView(this).apply {
            text = "MENU PRÓBY"; textSize = 13f; gravity = Gravity.CENTER; setPadding(dp(14), 0, dp(14), 0)
            setTextColor(getColor(R.color.mek_accent)); setOnClickListener { showMenu() }
        }
        val bar = LinearLayout(this).apply {
            addView(address, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f))
            addView(menu, LinearLayout.LayoutParams(WRAP_CONTENT, MATCH_PARENT))
        }
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(getColor(R.color.mek_bg))
            addView(bar, LinearLayout.LayoutParams(MATCH_PARENT, dp(44)))
        }
        setContentView(root)
        val engine = WebView.getCurrentWebViewPackage()?.versionName ?: "nieznany"
        note("start MEK-a, Android ${Build.VERSION.RELEASE}, WebView $engine, zalogowanie z poprzedniego razu: ${if (signedIn()) "jest" else "brak"}")
        openPage()
    }

    private fun openPage(url: String = Site.START) {
        if (::webView.isInitialized) { root.removeView(webView); webView.destroy() }
        webView = WebView(this)
        configure(webView)
        root.addView(webView, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        webView.loadUrl(url)
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun configure(view: WebView) {
        view.setBackgroundColor(getColor(R.color.mek_bg))
        CookieManager.getInstance().apply { setAcceptCookie(true); setAcceptThirdPartyCookies(view, true) }
        view.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            mediaPlaybackRequiresUserGesture = false // dźwięk nowej wiadomości też jest sygnałem
            setSupportZoom(true); builtInZoomControls = true; displayZoomControls = false
            useWideViewPort = wide
            loadWithOverviewMode = wide
            userAgentString = if (desktop) Site.desktopAgent(WebSettings.getDefaultUserAgent(this@MainActivity)) else null
        }
        view.setDownloadListener { _, _, _, _, _ ->
            note("pobieranie pliku (próba tego nie obsługuje)")
            toast("Pobieranie plików będzie dopiero w pełnym MEK-u")
        }
        view.webViewClient = Client()
        view.webChromeClient = Chrome()
    }

    private inner class Client : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val uri = request.url
            if (!request.isForMainFrame || Site.isOwn(uri.scheme, uri.host)) return false
            if (uri.scheme == "https" || uri.scheme == "http") {
                note("link otwarty w przeglądarce")
                runCatching { startActivity(Intent(Intent.ACTION_VIEW, uri).addCategory(Intent.CATEGORY_BROWSABLE)) }
            } else {
                note("strona chciała otworzyć inną aplikację (${uri.scheme.orEmpty().take(20)})")
                toast("Strona odsyła do innej aplikacji. Zapisałem to w dzienniku.")
            }
            return true
        }

        override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) = moved(url)

        // Facebook przechodzi między rozmowami bez ładowania strony od nowa.
        override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) = moved(url)

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (request.isForMainFrame) note("strona nie wczytała się: błąd ${error.errorCode}")
        }

        override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: WebResourceResponse) {
            if (request.isForMainFrame) note("Facebook odpowiedział kodem ${response.statusCode}")
        }

        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            note("strona padła" + if (detail.didCrash()) " (awaria)" else " (Android zabrał pamięć)")
            if (view === webView && !isFinishing && !isDestroyed) openPage()
            return true
        }
    }

    private inner class Chrome : WebChromeClient() {
        override fun onReceivedTitle(view: WebView, title: String?) {
            titles.changed(title, SystemClock.elapsedRealtime())?.let { note(it) }
        }

        override fun onShowFileChooser(view: WebView, callback: ValueCallback<Array<Uri>>, params: FileChooserParams): Boolean {
            files?.onReceiveValue(null)
            files = callback
            val types = params.acceptTypes.orEmpty().flatMap { it.split(',') }.map { it.trim() }.filter { it.contains('/') }
            val pick = Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType(types.singleOrNull() ?: "*/*")
                .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, params.mode == FileChooserParams.MODE_OPEN_MULTIPLE)
            if (types.size > 1) pick.putExtra(Intent.EXTRA_MIME_TYPES, types.toTypedArray())
            return runCatching { startActivityForResult(pick, PICK); true }.getOrElse {
                files = null
                toast("Brak aplikacji do wyboru pliku")
                false
            }
        }

        override fun onPermissionRequest(request: PermissionRequest) {
            val from = request.origin
            val wanted = needed(request)
            if (wanted.isEmpty()) return request.deny()
            if (!Site.mayRecord(from.scheme, from.host, from.port)) {
                note("odmowa dla obcej strony: ${names(request)}")
                return request.deny()
            }
            note("strona prosi o: ${names(request)}")
            val missing = wanted.filter { !allowed(it) }
            if (missing.isEmpty()) return answer(request)
            recording?.deny()
            recording = request
            requestPermissions(missing.toTypedArray(), RECORD)
        }

        override fun onPermissionRequestCanceled(request: PermissionRequest) {
            if (recording === request) recording = null
        }
    }

    private fun needed(request: PermissionRequest) = request.resources.mapNotNull {
        when (it) {
            PermissionRequest.RESOURCE_AUDIO_CAPTURE -> Manifest.permission.RECORD_AUDIO
            PermissionRequest.RESOURCE_VIDEO_CAPTURE -> Manifest.permission.CAMERA
            else -> null
        }
    }

    private fun names(request: PermissionRequest) = needed(request)
        .joinToString(" i ") { if (it == Manifest.permission.CAMERA) "kamerę" else "mikrofon" }

    private fun allowed(permission: String) = checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    private fun answer(request: PermissionRequest) {
        if (needed(request).all { allowed(it) }) {
            // Oddajemy tylko mikrofon i kamerę, nic innego, o co strona poprosiła przy okazji.
            request.grant(request.resources.filter {
                it == PermissionRequest.RESOURCE_AUDIO_CAPTURE || it == PermissionRequest.RESOURCE_VIDEO_CAPTURE
            }.toTypedArray())
            note("zgoda na: ${names(request)}")
        } else {
            request.deny()
            note("brak zgody na: ${names(request)}")
        }
    }

    override fun onRequestPermissionsResult(code: Int, permissions: Array<out String>, results: IntArray) {
        if (code != RECORD) return
        recording?.let { answer(it) }
        recording = null
    }

    @Deprecated("Wystarcza dla próby")
    override fun onActivityResult(code: Int, result: Int, data: Intent?) {
        if (code != PICK) return
        val clip = data?.clipData
        val picked = when {
            result != RESULT_OK -> emptyList()
            clip != null -> (0 until clip.itemCount).mapNotNull { clip.getItemAt(it).uri }
            else -> listOfNotNull(data?.data)
        }
        files?.onReceiveValue(picked.toTypedArray().takeIf { it.isNotEmpty() })
        files = null
        note("wybór pliku: ${if (picked.isEmpty()) "anulowany" else "przekazany stronie"}")
    }

    private fun moved(url: String?) {
        val uri = url?.let(Uri::parse)
        address.text = if (uri?.scheme == "https") "🔒 " + uri.host.orEmpty() else uri?.host.orEmpty()
        val kind = Site.kind(uri?.host, uri?.path)
        if (kind == lastKind) return
        lastKind = kind
        note("$kind (zalogowanie: ${if (signedIn()) "jest" else "brak"})")
    }

    /** Sprawdza tylko, czy ciasteczko zalogowania istnieje. Jego treść nigdzie nie trafia. */
    private fun signedIn() = CookieManager.getInstance().getCookie("https://www.facebook.com").orEmpty()
        .split(';').any { it.trim().startsWith("c_user=") }

    private var desktop: Boolean
        get() = prefs.getBoolean("desktop", true)
        set(value) = prefs.edit().putBoolean("desktop", value).apply()
    private var wide: Boolean
        get() = prefs.getBoolean("wide", false)
        set(value) = prefs.edit().putBoolean("wide", value).apply()

    private fun showMenu() {
        val trial = BackgroundTrialService.running
        val items = listOf<Pair<String, () -> Unit>>(
            "Odśwież stronę" to { webView.reload() },
            "Wróć do rozmów" to { webView.loadUrl(Site.START) },
            (if (wide) "Szerokość: cała strona → zmień na telefon" else "Szerokość: telefon → zmień na całą stronę") to {
                wide = !wide
                note("szerokość: ${if (wide) "cała strona" else "telefon"}")
                openPage()
            },
            (if (desktop) "Wersja: na komputer → zmień na telefon" else "Wersja: na telefon → zmień na komputer") to {
                desktop = !desktop
                note("wersja strony: ${if (desktop) "na komputer" else "na telefon"}")
                openPage()
            },
            (if (trial) "Zakończ próbę w tle" else "Zacznij próbę w tle (${BackgroundTrialService.MINUTES} min)") to {
                if (trial) BackgroundTrialService.stop(this) else {
                    if (Build.VERSION.SDK_INT >= 33 && !allowed(Manifest.permission.POST_NOTIFICATIONS)) {
                        requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), NOTIFY)
                    }
                    BackgroundTrialService.start(this)
                    toast("Zgaś ekran i poproś kogoś o wiadomość")
                }
            },
            "Dziennik próby" to { showJournal() }
        )
        AlertDialog.Builder(this).setTitle("Menu próby")
            .setItems(items.map { it.first }.toTypedArray()) { _, i -> items[i].second() }
            .setNegativeButton("Zamknij", null).show()
    }

    private fun showJournal() {
        val text = Journal.read(this).reversed().joinToString("\n").ifEmpty { "Pusto." }
        AlertDialog.Builder(this).setTitle("Dziennik próby").setMessage(text)
            .setPositiveButton("Kopiuj") { _, _ ->
                getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Dziennik MEK", text))
                toast("Skopiowano")
            }
            .setNeutralButton("Wyczyść") { _, _ -> Journal.clear(this) }
            .setNegativeButton("Zamknij", null).show()
    }

    @Deprecated("Wystarcza dla próby")
    override fun onBackPressed() {
        val now = SystemClock.elapsedRealtime()
        when {
            webView.canGoBack() -> webView.goBack()
            now - lastBack < 2000L -> moveTaskToBack(true)
            else -> { lastBack = now; toast("Naciśnij Wstecz ponownie, aby wyjść") }
        }
    }

    override fun onStart() {
        super.onStart()
        if (inBackground) { inBackground = false; note("wrócił na ekran") }
    }

    override fun onStop() {
        super.onStop()
        CookieManager.getInstance().flush() // zalogowanie ma przetrwać nagłe zamknięcie
        if (!isFinishing) { note("zszedł z ekranu"); inBackground = true }
    }

    override fun onDestroy() {
        files?.onReceiveValue(null)
        recording?.deny()
        webView.destroy()
        BackgroundTrialService.stop(this)
        super.onDestroy()
    }

    private fun note(text: String) = Journal.add(this, (if (inBackground) "[w tle] " else "") + text)
    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    private companion object {
        const val PICK = 1
        const val RECORD = 2
        const val NOTIFY = 3
    }
}
