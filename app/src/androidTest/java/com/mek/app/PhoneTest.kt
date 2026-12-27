package com.mek.app

import android.app.Activity
import android.app.Instrumentation
import android.content.ContentValues
import android.content.Intent
import android.content.IntentFilter
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.provider.MediaStore
import android.util.Log
import android.view.View
import android.webkit.CookieManager
import android.webkit.WebView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.json.JSONArray
import org.json.JSONObject
import java.security.KeyPairGenerator
import java.security.Signature
import java.util.Base64
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Prawdziwy WebView na emulatorze. Skrypty wstrzykuje tylko test, nigdy sama aplikacja. */
@RunWith(AndroidJUnit4::class)
class PhoneTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext
    private lateinit var activity: MainActivity
    private val page get() = MainActivity::class.java.getDeclaredField("webView").apply { isAccessible = true }.get(activity) as WebView

    private fun log(text: String) { Log.i("MekTest", text) }
    private fun shell(command: String) = ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand(command)).use { String(it.readBytes()) }
    private fun picture(name: String) { shell("screencap -p /data/local/tmp/mek-$name.png") }
    private fun js(code: String): String? {
        val latch = CountDownLatch(1); var value: String? = null
        instrumentation.runOnMainSync { page.evaluateJavascript(code) { value = it; latch.countDown() } }
        return if (latch.await(20, TimeUnit.SECONDS)) value else null
    }
    private fun until(seconds: Int, what: String, ok: () -> Boolean) {
        val end = SystemClock.elapsedRealtime() + seconds * 1000L
        while (SystemClock.elapsedRealtime() < end) { if (ok()) return; SystemClock.sleep(250L) }
        picture("timeout"); fail("Nie doczekałem się: $what; pasek ${barState()}, układ ${js("JSON.stringify(window.__mekLayout?.status() || null)")}, okno ${js("innerWidth + 'x' + innerHeight")}\n" + Journal.read(app).joinToString("\n"))
    }
    private fun journal(part: String) = Journal.read(app).any { part in it }
    private fun open() {
        activity = instrumentation.startActivitySync(Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
    }
    /** Własna strona testu pod adresem Facebooka, żeby sprawdzić MEK-a bez konta. */
    private fun fake(body: String) {
        instrumentation.runOnMainSync {
            page.stopLoading()
            page.loadDataWithBaseURL("https://www.facebook.com/messages/t/1", "<title>Messenger</title><body>$body", "text/html", "utf-8", null)
        }
        until(30, "strona testowa") { js("document.body && !!document.getElementById('mek')") == "true" }
    }

    private fun barState(): Int {
        val bar = MainActivity::class.java.getDeclaredField("bar").apply { isAccessible = true }.get(activity) as View
        var state = 0; instrumentation.runOnMainSync { state = bar.visibility }; return state
    }
    private fun cookie(value: String) {
        val latch = CountDownLatch(1)
        instrumentation.runOnMainSync { CookieManager.getInstance().setCookie("https://www.facebook.com", value) { latch.countDown() } }
        assertTrue(latch.await(10, TimeUnit.SECONDS))
    }
    private fun show(file: String, address: String) {
        val html = instrumentation.context.assets.open(file).bufferedReader().use { it.readText() }
        instrumentation.runOnMainSync { page.stopLoading(); page.loadDataWithBaseURL(address, html, "text/html", "utf-8", address) }
        until(30, file) { js("location.href === '$address' && !!document.getElementById('app')") == "true" }
    }

    /** Układ w prawdziwej aplikacji i WebView, na udawanej stronie rozmów. */
    @Test fun layoutOnThePhone() {
        open()
        // Najpierw niech prawdziwa strona skończy: ona sama kasuje udawane zalogowanie.
        until(60, "prawdziwa strona") { js("document.readyState === 'complete' && location.pathname.startsWith('/login')") == "true" }
        instrumentation.runOnMainSync { page.settings.blockNetworkLoads = true }
        show("czat.html", "https://www.facebook.com/pusta")
        SystemClock.sleep(3000L)
        cookie("c_user=0; Domain=.facebook.com; Path=/; Secure; Max-Age=86400")
        show("lista.html", "https://www.facebook.com/messages/")
        until(20, "układ listy") { js("window.__mekLayout?.status().said") == "\"ready\"" && barState() == View.GONE }
        SystemClock.sleep(800L); clearSystemDialog(); picture("lista")
        assertEquals("true", js("document.querySelector('.card').getBoundingClientRect().width >= innerWidth - 1"))
        val at = js("(() => { const r = document.getElementById('mek-menu').getBoundingClientRect(); return (r.left + r.width / 2) * devicePixelRatio + ' ' + (r.top + r.height / 2) * devicePixelRatio })()")!!.trim('"').split(' ').map { it.toFloat().toInt() }
        val corner = IntArray(2); instrumentation.runOnMainSync { page.getLocationOnScreen(corner) }
        shell("input tap ${corner[0] + at[0]} ${corner[1] + at[1]}")
        until(15, "menu") { !instrumentation.uiAutomation.rootInActiveWindow?.findAccessibilityNodeInfosByText("Raport układu").isNullOrEmpty() }
        SystemClock.sleep(800L); picture("menu")
        shell("input keyevent KEYCODE_BACK")

        show("czat.html", "https://www.facebook.com/messages/e2ee/t/100000/")
        until(20, "układ czatu") { js("window.__mekLayout?.status().state") == "\"chat\"" && barState() == View.GONE }
        tapPage(0.95f)
        until(30, "klawiatura w czacie") { js("innerHeight")!!.toInt() < 600 }
        shell("input text proba")
        until(20, "tekst w czacie") { js("document.querySelector('[role=textbox]').innerText.trim()") == "\"proba\"" }
        SystemClock.sleep(800L); picture("czat")
        assertEquals("true", js("document.querySelector('[role=textbox]').getBoundingClientRect().bottom <= innerHeight + 1"))
        log("układ: " + js("JSON.stringify(window.__mekLayout.status())"))

        // Bez zalogowania ten sam adres nie dostaje dodatków, a pasek z adresem wraca.
        cookie("c_user=; Domain=.facebook.com; Path=/; Secure; Max-Age=0")
        show("lista.html", "https://www.facebook.com/messages/")
        SystemClock.sleep(3500L)
        assertEquals("\"undefined\"", js("typeof window.__mekLayout"))
        assertEquals(View.VISIBLE, barState())
        instrumentation.runOnMainSync { activity.finish() }
    }

    /** Aktualizacja skryptów: pobranie, zgoda, zapis, powrót. Serwer i klucz podstawia test. */
    @Test fun signedScriptUpdate() {
        val keys = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        val apk = app.packageManager.getPackageInfo(app.packageName, 0).longVersionCode
        fun envelope(serial: Long, forApk: Long, code: String): ByteArray {
            val item = JSONObject().put("file", "layout.js").put("name", "Układ").put("version", "9").put("when", "messages").put("changes", "test").put("code", code)
            val data = JSONObject().put("format", 1).put("serial", serial).put("apk", forApk).put("minApk", forApk).put("scripts", JSONArray().put(item)).toString().toByteArray()
            val sig = Signature.getInstance("SHA256withRSA").run { initSign(keys.private); update(Pack.PURPOSE.toByteArray()); update(data); sign() }
            val b = Base64.getEncoder()
            return JSONObject().put("data", b.encodeToString(data)).put("sig", b.encodeToString(sig)).toString().toByteArray()
        }
        var served: ByteArray? = null
        val store = PackStore(app, listOf(keys.public)) { served }
        store.restore()
        assertEquals(listOf("layout.js", "raport.js"), store.active().scripts.map { it.file })
        assertNull("brak paczki na serwerze", store.check())
        served = envelope(10, apk, "/* nowy */")
        val found = store.check()!!
        assertEquals("samo sprawdzenie nic nie zmienia", store.bundled.scripts[0].code, store.active().scripts[0].code)
        store.install(found.second)
        assertEquals("/* nowy */", store.active().scripts[0].code)
        served = envelope(9, apk, "/* starszy */"); assertNull(store.check())
        served = envelope(11, apk - 1, "/* dla starego */"); assertNull(store.check())
        served = envelope(11, apk + 1, "/* dla nowszego */")
        assertTrue(runCatching { store.check() }.isFailure)
        // Paczka podpisana innym kluczem nie wejdzie ani z serwera, ani z dysku.
        val stranger = PackStore(app) { found.second }
        assertTrue(runCatching { stranger.check() }.isFailure)
        assertTrue(runCatching { stranger.install(found.second) }.isFailure)
        assertEquals(store.bundled.scripts[0].code, stranger.active().scripts[0].code)
        store.restore()
        assertEquals(store.bundled.scripts[0].code, store.active().scripts[0].code)
    }

    /** Okno „Pixel Launcher isn't responding” należy do przeciążonego emulatora, nie do MEK-a. */
    private fun clearSystemDialog() {
        val window = instrumentation.uiAutomation.rootInActiveWindow ?: return
        if (window.packageName == app.packageName || window.findAccessibilityNodeInfosByText("isn't responding").isNullOrEmpty()) return
        if (!window.findAccessibilityNodeInfosByText("MEK").isNullOrEmpty()) return // to byłby prawdziwy błąd
        log("zamykam okno błędu emulatora")
        var node = window.findAccessibilityNodeInfosByText("Close app").firstOrNull()
        while (node != null && !node.isClickable) node = node.parent
        node?.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK)
        SystemClock.sleep(1500L)
    }
    private fun tapPage(height: Float) {
        clearSystemDialog()
        val at = IntArray(2)
        SystemClock.sleep(1000L)
        instrumentation.runOnMainSync { page.getLocationOnScreen(at) }
        shell("input tap ${at[0] + page.width / 2} ${at[1] + (page.height * height).toInt()}")
    }

    /** Raport z prawdziwego Facebooka. Bez konta widać tylko, czy strona w ogóle odpowiada. */
    @Test fun realSite() {
        shell("rm -f /data/local/tmp/mek-*.png")
        open()
        val end = SystemClock.elapsedRealtime() + 60_000L
        while (SystemClock.elapsedRealtime() < end && js("document.readyState === 'complete' && document.body.innerText.length > 40") != "true") SystemClock.sleep(500L)
        SystemClock.sleep(6000L)
        log("facebook: " + js("JSON.stringify({host: location.host, path: location.pathname, szerokosc: innerWidth, haslo: !!document.querySelector('[type=password]')})"))
        picture("logowanie")
        assertEquals("dodatki na stronie logowania", "\"undefined\"", js("typeof window.__mekLayout"))
        assertEquals(View.VISIBLE, barState())
        instrumentation.runOnMainSync { activity.finish() }
        Journal.read(app).forEach { log("dziennik: $it") }
        assertTrue(journal("start MEK-a"))
    }

    @Test fun titleInBackgroundIsNoted() {
        open()
        fake("<p id=mek>test</p>")
        instrumentation.runOnMainSync { BackgroundTrialService.start(activity) }
        until(15, "usługa") { BackgroundTrialService.running }
        js("setTimeout(() => document.title = '(3) Messenger', 20000)")
        shell("input keyevent KEYCODE_HOME")
        until(20, "zejście z ekranu") { journal("zszedł z ekranu") }
        until(60, "sygnał z tytułu") { journal("[w tle] tytuł: nieprzeczytane 3") }
        instrumentation.runOnMainSync { BackgroundTrialService.stop(activity) }
        until(15, "koniec usługi") { !BackgroundTrialService.running }
        assertTrue(journal("próba w tle: koniec"))
        instrumentation.runOnMainSync { activity.finish() }
    }

    @Test fun pageGetsMicrophoneAndCamera() {
        for (name in listOf("CAMERA", "RECORD_AUDIO")) instrumentation.uiAutomation.grantRuntimePermission(app.packageName, "android.permission.$name")
        open()
        fake("<p id=mek>test</p>")
        js("window.__r = ''; navigator.mediaDevices.getUserMedia({audio: true, video: true}).then(s => { __r = 'ok ' + s.getTracks().map(t => t.kind).sort(); s.getTracks().forEach(t => t.stop()) }, e => __r = e.name)")
        until(40, "mikrofon i kamera") { js("__r").orEmpty().length > 2 }
        log("mikrofon i kamera: " + js("__r"))
        assertEquals("\"ok audio,video\"", js("__r"))
        assertTrue(journal("zgoda na:"))
        instrumentation.runOnMainSync { activity.finish() }
    }

    @Test fun pageHasNoBridgeAndAsksForAFile() {
        open()
        fake("<input id=mek type=file accept='image/*' style='position:fixed;inset:0;width:100%;height:100%'>")
        assertEquals("\"undefined\"", js("typeof window.MEK"))
        tapPage(0.5f)
        until(20, "okno wyboru pliku") { !shell("dumpsys activity activities").lines().first { "ResumedActivity" in it }.contains(app.packageName) }
        SystemClock.sleep(3000L)
        picture("wybor-pliku")
        shell("input keyevent KEYCODE_BACK")
        until(20, "powrót z wyboru") { journal("wybór pliku: anulowany") }
        instrumentation.runOnMainSync { activity.finish() }
    }

    /** Wybrane zdjęcie ma dotrzeć do strony w całości. Okno wyboru zastępuje test. */
    @Test fun pickedPhotoReachesThePage() {
        val bytes = ByteArray(200_000) { (it % 251).toByte() }
        val uri = app.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "mek-test.jpg"); put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
        })!!
        app.contentResolver.openOutputStream(uri)!!.use { it.write(bytes) }
        val filter = IntentFilter(Intent.ACTION_GET_CONTENT).apply { addCategory(Intent.CATEGORY_OPENABLE); addDataType("image/*") }
        val monitor = instrumentation.addMonitor(filter, Instrumentation.ActivityResult(Activity.RESULT_OK, Intent().setData(uri)), true)
        try {
            open()
            fake("<input id=mek type=file accept='image/*' style='position:fixed;left:0;top:0;width:100%;height:100%'>")
            js("window.__f = ''; mek.onchange = async () => { const b = new Uint8Array(await mek.files[0].arrayBuffer()); __f = b.length + ' ' + b[250] + ' ' + b[199999] }")
            tapPage(0.5f)
            until(20, "zdjęcie na stronie") { js("__f").orEmpty().length > 2 }
            log("zdjęcie: " + js("__f"))
            assertEquals("\"200000 250 ${199999 % 251}\"", js("__f"))
        } finally {
            instrumentation.removeMonitor(monitor)
            app.contentResolver.delete(uri, null, null)
        }
        instrumentation.runOnMainSync { activity.finish() }
    }

    /** Pole pisania na dole ma zostać nad klawiaturą, a wpisany tekst ma być cały. */
    @Test fun keyboardDoesNotCoverTheField() {
        open()
        fake("<input id=mek style='position:fixed;left:0;bottom:0;width:100%;height:60px;font-size:20px'>")
        val before = js("innerHeight")!!.toInt()
        tapPage(0.97f)
        until(30, "klawiatura") { js("innerHeight")!!.toInt() < before - 100 }
        shell("input text proba123")
        until(20, "tekst") { js("mek.value") == "\"proba123\"" }
        picture("klawiatura")
        log("klawiatura: wysokość $before -> " + js("innerHeight"))
        instrumentation.runOnMainSync { activity.finish() }
    }

    @Test fun menuOpens() {
        open()
        fake("<p id=mek>test</p>")
        fun call(name: String) = instrumentation.runOnMainSync { MainActivity::class.java.getDeclaredMethod(name).apply { isAccessible = true }.invoke(activity) }
        call("showMenu"); SystemClock.sleep(1500L); picture("menu2")
        shell("input keyevent KEYCODE_BACK"); SystemClock.sleep(800L)
        instrumentation.runOnMainSync { activity.finish() }
    }

    /** Dwie części: między nimi skrypt zabija aplikację. */
    @Test fun loginSurvives1() {
        open()
        fake("<p id=mek>test</p>")
        js("localStorage.setItem('mek-test', 'zostaje')")
        val latch = CountDownLatch(1)
        instrumentation.runOnMainSync {
            CookieManager.getInstance().setCookie("https://www.facebook.com", "c_user=0; Domain=.facebook.com; Path=/; Secure; Max-Age=86400") { latch.countDown() }
        }
        assertTrue(latch.await(10, TimeUnit.SECONDS))
        SystemClock.sleep(3000L)
        shell("input keyevent KEYCODE_HOME")
        until(20, "zejście z ekranu") { journal("zszedł z ekranu") }
        SystemClock.sleep(3000L)
    }

    @Test fun loginSurvives2() {
        Journal.clear(app)
        open()
        assertTrue(Journal.read(app).joinToString("\n"), journal("zalogowanie z poprzedniego razu: jest"))
        fake("<p id=mek>test</p>")
        assertEquals("\"zostaje\"", js("localStorage.getItem('mek-test')"))
        instrumentation.runOnMainSync { CookieManager.getInstance().removeAllCookies(null); activity.finish() }
    }
}
