package com.mek.app

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.webkit.PermissionRequest
import android.webkit.ValueCallback
import android.webkit.WebChromeClient.FileChooserParams
import android.webkit.WebView
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import kotlin.concurrent.thread

/** Okno MEK-a: pokazuje stronę z [Page], menu i pytania Androida o zgody. */
internal class MainActivity : Activity(), Page.Screen {
    private lateinit var root: LinearLayout
    private lateinit var address: TextView
    private lateinit var bar: LinearLayout
    private lateinit var strip: TextView
    private lateinit var layer: LinearLayout
    private var files: ValueCallback<Array<Uri>>? = null
    private var recording: PermissionRequest? = null
    private var lastBack = 0L
    override val activity: Activity get() = this
    private val webView: WebView? get() = Page.view

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        address = TextView(this).apply {
            textSize = 13f; setPadding(dp(12), 0, dp(12), 0); gravity = Gravity.CENTER_VERTICAL
            setTextColor(0xFFC9CEDA.toInt()); setSingleLine()
        }
        val menu = TextView(this).apply {
            text = "MENU MEK"; textSize = 13f; gravity = Gravity.CENTER; setPadding(dp(14), 0, dp(14), 0)
            setTextColor(getColor(R.color.mek_accent)); setOnClickListener { showMenu() }
        }
        bar = LinearLayout(this).apply {
            addView(address, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f))
            addView(menu, LinearLayout.LayoutParams(WRAP_CONTENT, MATCH_PARENT))
        }
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(getColor(R.color.mek_bg))
            addView(bar, LinearLayout.LayoutParams(MATCH_PARENT, dp(44)))
        }
        strip = TextView(this).apply {
            text = "🟢 Trwa rozmowa. Dotknij, aby wrócić"; textSize = 13f; gravity = Gravity.CENTER; setPadding(0, dp(8), 0, dp(8))
            setBackgroundColor(0xFF1F7A45.toInt()); setTextColor(0xFFFFFFFF.toInt()); visibility = View.GONE
            setOnClickListener { showCall(true) }
        }
        root.addView(strip, 0, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        layer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setBackgroundColor(0xFF000000.toInt()); visibility = View.GONE; isClickable = true
            addView(TextView(this@MainActivity).apply {
                text = "‹ Lista rozmów"; textSize = 13f; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(14), 0, dp(14), 0)
                setBackgroundColor(getColor(R.color.mek_bg)); setTextColor(getColor(R.color.mek_accent)); setOnClickListener { if (Page.talking) showCall(false) else Page.endCall() }
            }, LinearLayout.LayoutParams(MATCH_PARENT, dp(40)))
        }
        setContentView(FrameLayout(this).apply { addView(root, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT)); addView(layer, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT)) })
        Page.attach(this)
        ListenService.start(this, null)
        chatFrom(intent)
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); setIntent(intent); chatFrom(intent) }

    private fun chatFrom(intent: Intent?) {
        intent?.getStringExtra(Notifier.ANSWER)?.let { intent.removeExtra(Notifier.ANSWER); if (Page.notifier.mayAnswer(it)) Page.answer() }
        val chat = intent?.getStringExtra(Notifier.CHAT) ?: return
        intent.removeExtra(Notifier.CHAT)
        Page.openChat(chat)
    }

    // ---- Page.Screen ----

    override fun place(view: WebView) { root.addView(view, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f)) }
    override fun address(secure: Boolean, host: String) { address.text = if (secure) "🔒 $host" else host }
    override fun bar(visible: Boolean) { bar.visibility = if (visible) View.VISIBLE else View.GONE }
    override fun menu() = showMenu()

    override fun call(view: WebView?) {
        while (layer.childCount > 1) layer.removeViewAt(1)
        if (view == null) { layer.visibility = View.GONE; strip.visibility = View.GONE; return }
        (view.parent as? ViewGroup)?.removeView(view)
        layer.addView(view, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        showCall(true)
    }

    override fun callInFront() = layer.visibility == View.VISIBLE

    /** Listę można przeglądać w trakcie rozmowy. Zielony pasek prowadzi z powrotem. */
    private fun showCall(front: Boolean) {
        layer.visibility = if (front) View.VISIBLE else View.GONE
        strip.visibility = if (front) View.GONE else View.VISIBLE
    }
    override fun say(text: String) = toast(text)

    override fun where(name: String, mime: String): Boolean = runCatching {
        startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(mime).putExtra(Intent.EXTRA_TITLE, name), SAVE)
    }.isSuccess

    override fun files(callback: ValueCallback<Array<Uri>>, params: FileChooserParams): Boolean {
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

    override fun record(request: PermissionRequest) {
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

    override fun recordCanceled(request: PermissionRequest) { if (recording === request) recording = null }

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
        if (code == NOTIFY) return listen()
        if (code != RECORD) return
        recording?.let { answer(it) }
        recording = null
    }

    @Deprecated("Bez biblioteki AndroidX")
    override fun onActivityResult(code: Int, result: Int, data: Intent?) {
        if (code == SAVE) return Downloads.saveTo(data?.data?.takeIf { result == RESULT_OK })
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

    // ---- menu ----

    private fun showMenu() {
        val listening = ListenService.enabled(this)
        val items = listOf<Pair<String, () -> Unit>>(
            (if (listening) "🔔 Powiadomienia: włączone" else "🔔 Włącz powiadomienia") to { if (listening) showNotifications() else offerNotifications() },
            "Odśwież stronę" to { Page.refresh() },
            "Wróć do rozmów" to { if (Page.offline) Page.refresh() else webView?.loadUrl(Site.START) },
            (if (Page.layout) "Wyłącz układ na telefon" else "Włącz układ na telefon") to {
                Page.layout = !Page.layout
                note("układ: ${if (Page.layout) "włączony" else "wyłączony"} w menu")
                webView?.reload()
            },
            "Sprawdź aktualizację dodatków" to { checkScripts() },
            "Raport układu" to { showReport() },
            (if (Page.callWindow) "Rozmowy: osobne okno → zmień na to samo" else "Rozmowy: to samo okno → zmień na osobne") to {
                Page.callWindow = !Page.callWindow
                note("rozmowy w ${if (Page.callWindow) "osobnym oknie" else "tym samym oknie"}")
                toast("Zadziała od następnej rozmowy")
            },
            "Dziennik" to { showText("Dziennik", Journal.read(this).reversed().joinToString("\n"), true) }
        )
        val name = packageManager.getPackageInfo(packageName, 0).versionName
        AlertDialog.Builder(this).setTitle("MEK $name · układ ${Page.pack.find("messages").firstOrNull()?.version.orEmpty()}")
            .setItems(items.map { it.first }.toTypedArray()) { _, i -> items[i].second() }
            .setNegativeButton("Zamknij", null).show()
    }

    private fun offerNotifications() {
        AlertDialog.Builder(this).setTitle("Powiadomienia")
            .setMessage("MEK będzie nasłuchiwać wiadomości także przy zgaszonym ekranie i po zamknięciu okna.\n\nKoszt: telefon nie zasypia całkiem, więc bateria schodzi szybciej. W pasku zostanie ciche powiadomienie MEK-a.\n\nAndroid zapyta o zgodę na powiadomienia i na pracę bez oszczędzania baterii. Wybierz „Zezwól”.")
            .setPositiveButton("Włącz") { _, _ ->
                if (Build.VERSION.SDK_INT >= 33 && !allowed(Manifest.permission.POST_NOTIFICATIONS)) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), NOTIFY)
                else listen()
            }.setNegativeButton("Nie teraz", null).show()
    }

    private fun listen() {
        if (Build.VERSION.SDK_INT >= 33 && !allowed(Manifest.permission.POST_NOTIFICATIONS)) return toast("Bez zgody Androida nie pokażę powiadomień")
        ListenService.enable(this, true)
        askBattery()
    }

    private fun unrestricted() = getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)

    /** Pokazuje pytanie samego Androida. Decydujesz Ty. */
    @SuppressLint("BatteryLife")
    private fun askBattery() {
        if (unrestricted()) return toast("Powiadomienia włączone")
        val mine = Uri.parse("package:$packageName")
        runCatching { startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, mine)) }
            .onFailure { runCatching { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, mine)) } }
    }

    private fun showNotifications() {
        val muted = Page.notifier.mutedCount()
        val items = listOfNotNull<Pair<String, () -> Unit>>(
            if (muted == 0) null else "Wyciszone w MEK-u: $muted → włącz z powrotem" to { Page.notifier.unmuteAll(); toast("Wyciszenia wyłączone") },
            "Pokaż próbne powiadomienie" to { Page.notifier.example() },
            if (unrestricted()) null else "Zezwól na pracę bez oszczędzania baterii" to { askBattery() },
            if (Page.notifier.mayFillScreen()) null else "Zezwól na okno połączenia na zablokowanym ekranie" to {
                startActivity(Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:$packageName")))
            },
            "Ustawienia powiadomień Androida" to { startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName)) },
            "Wyłącz powiadomienia" to { ListenService.enable(this, false); toast("Powiadomienia wyłączone") }
        )
        AlertDialog.Builder(this).setTitle(Page.status() + if (unrestricted()) "" else "\nAndroid może usypiać MEK-a")
            .setItems(items.map { it.first }.toTypedArray()) { _, i -> items[i].second() }.setNegativeButton("Zamknij", null).show()
    }

    private fun showReport() {
        val script = Page.pack.find("report").firstOrNull()
        if (script == null || !Page.mayAddOn()) return toast("Otwórz najpierw rozmowy")
        webView?.evaluateJavascript(script.code.trim()) { raw ->
            val text = runCatching { JSONArray("[$raw]").getString(0) }.getOrDefault("")
            if (!isFinishing) showText("Raport układu", if (text.isBlank() || text == "null") "Nie udało się zrobić raportu." else text, false)
        }
    }

    /** Pobranie to jeszcze nie zgoda: nowe skrypty ruszają dopiero po „Zainstaluj”. */
    private fun checkScripts() {
        toast("Sprawdzam dodatki")
        thread {
            val result = runCatching { Page.store.check() }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                val error = result.exceptionOrNull()
                val found = result.getOrNull()
                if (error != null) return@runOnUiThread toast("Nie udało się: ${error.message ?: "brak połączenia"}")
                if (found == null) return@runOnUiThread toast("Masz najnowsze dodatki")
                AlertDialog.Builder(this).setTitle("Nowe dodatki")
                    .setMessage(Page.pack.news(found.first).joinToString("\n\n") { "${it.name} ${it.version}\n${it.changes}" })
                    .setPositiveButton("Zainstaluj") { _, _ ->
                        runCatching { Page.store.install(found.second); Page.pack = Page.store.active() }
                            .onSuccess { note("dodatki zaktualizowane"); webView?.reload() }
                            .onFailure { toast("Nie udało się zapisać dodatków") }
                    }
                    .setNegativeButton("Nie teraz", null).show()
            }
        }
    }

    private fun showText(title: String, text: String, clearable: Boolean) {
        val shown = text.ifEmpty { "Pusto." }
        val dialog = AlertDialog.Builder(this).setTitle(title).setMessage(shown)
            .setPositiveButton("Kopiuj") { _, _ ->
                getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(title, shown))
                toast("Skopiowano")
            }
            .setNegativeButton("Zamknij", null)
        if (clearable) dialog.setNeutralButton("Wyczyść") { _, _ -> Journal.clear(this) }
        dialog.show()
    }

    @Deprecated("Bez biblioteki AndroidX")
    override fun onBackPressed() {
        val now = SystemClock.elapsedRealtime()
        val page = webView
        if (layer.visibility == View.VISIBLE) {
            if (!Page.talking) return Page.endCall()
            AlertDialog.Builder(this).setTitle("Trwa rozmowa").setPositiveButton("Pokaż listę") { _, _ -> showCall(false) }
                .setNegativeButton("Zamknij rozmowę") { _, _ -> Page.endCall() }.setNeutralButton("Wróć", null).show()
            return
        }
        when {
            page?.canGoBack() == true -> page.goBack()
            page != null && Page.kind.startsWith("czat") -> page.loadUrl(Site.START) // czat otwarty bez historii
            now - lastBack < 2000L -> moveTaskToBack(true)
            else -> { lastBack = now; toast("Naciśnij Wstecz ponownie, aby wyjść") }
        }
    }

    override fun onStart() { super.onStart(); Page.seen(true) }
    override fun onStop() { super.onStop(); Page.seen(false) }

    override fun onDestroy() {
        files?.onReceiveValue(null)
        recording?.deny()
        Page.detach(this, ListenService.enabled(this))
        super.onDestroy()
    }

    private fun note(text: String) = Page.note(text)
    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    private companion object {
        const val PICK = 1
        const val RECORD = 2
        const val NOTIFY = 3
        const val SAVE = 4
    }
}
