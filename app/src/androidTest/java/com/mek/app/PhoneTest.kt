package com.mek.app

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.Activity
import android.app.Instrumentation
import android.app.Notification
import android.app.NotificationManager
import android.app.RemoteInput
import android.content.ContentValues
import android.content.Intent
import android.content.IntentFilter
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.provider.MediaStore
import android.util.Log
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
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
    private val page: WebView get() { var v: WebView? = null; instrumentation.runOnMainSync { v = Page.view }; return v!! }

    private fun log(text: String) { Log.i("MekTest", text) }
    private fun shell(command: String) = ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand(command)).use { String(it.readBytes()) }
    private fun picture(name: String) { shell("screencap -p /data/local/tmp/mek-$name.png") }
    private fun js(code: String): String? {
        val latch = CountDownLatch(1); var value: String? = null
        instrumentation.runOnMainSync { Page.view!!.evaluateJavascript(code) { value = it; latch.countDown() } }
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
            Page.view!!.stopLoading()
            Page.view!!.loadDataWithBaseURL("https://www.facebook.com/messages/t/1", "<title>Messenger</title><body>$body", "text/html", "utf-8", null)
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
        instrumentation.runOnMainSync { Page.view!!.stopLoading(); Page.view!!.loadDataWithBaseURL(address, html, "text/html", "utf-8", address) }
        until(30, file) { js("location.href === '$address' && !!document.getElementById('app')") == "true" }
    }

    /** Układ w prawdziwej aplikacji i WebView, na udawanej stronie rozmów. */
    @Test fun layoutOnThePhone() {
        open()
        // Najpierw niech prawdziwa strona skończy: ona sama kasuje udawane zalogowanie.
        until(60, "prawdziwa strona") { js("document.readyState === 'complete' && location.pathname.startsWith('/login')") == "true" }
        instrumentation.runOnMainSync { Page.view!!.settings.blockNetworkLoads = true }
        show("czat.html", "https://www.facebook.com/pusta")
        SystemClock.sleep(3000L)
        cookie("c_user=0; Domain=.facebook.com; Path=/; Secure; Max-Age=86400")
        show("lista.html", "https://www.facebook.com/messages/")
        until(20, "układ listy") { js("window.__mekLayout?.status().said") == "\"ready\"" && barState() == View.GONE }
        SystemClock.sleep(800L); clearSystemDialog(); picture("lista")
        assertEquals("true", js("document.querySelector('.card').getBoundingClientRect().width >= innerWidth - 1"))
        val at = js("(() => { const r = document.getElementById('mek-menu').getBoundingClientRect(); return (r.left + r.width / 2) * devicePixelRatio + ' ' + (r.top + r.height / 2) * devicePixelRatio })()")!!.trim('"').split(' ').map { it.toFloat().toInt() }
        val corner = IntArray(2); instrumentation.runOnMainSync { Page.view!!.getLocationOnScreen(corner) }
        clearSystemDialog()
        shell("input tap ${corner[0] + at[0]} ${corner[1] + at[1]}")
        until(15, "menu") { find("Raport układu") != null }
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
        assertEquals(listOf("layout.js", "ukryty.js", "powiadomienia.js", "akcje.js", "raport.js"), store.active().scripts.map { it.file })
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

    /** Zawartość wszystkich okien na ekranie, także paska powiadomień i okien systemu. */
    private fun screens(): List<AccessibilityNodeInfo> = instrumentation.uiAutomation.run {
        serviceInfo?.let { if (it.flags and AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS == 0) { it.flags = it.flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS; serviceInfo = it; SystemClock.sleep(500L) } }
        windows.mapNotNull { it.root }
    }
    private fun find(text: String) = screens().flatMap { it.findAccessibilityNodeInfosByText(text).orEmpty() }.firstOrNull { it.isVisibleToUser }

    /** Okno „Pixel Launcher isn't responding” należy do przeciążonego emulatora, nie do MEK-a. */
    private fun clearSystemDialog() {
        val text = find("isn't responding") ?: return
        if ("MEK" in text.text.toString()) return // to byłby prawdziwy błąd
        log("zamykam okno błędu emulatora")
        var node: AccessibilityNodeInfo? = find("Close app")
        while (node != null && !node.isClickable) node = node.parent
        node?.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        SystemClock.sleep(1500L)
    }
    private fun tapPage(height: Float) {
        clearSystemDialog()
        val at = IntArray(2)
        SystemClock.sleep(1000L)
        instrumentation.runOnMainSync { Page.view!!.getLocationOnScreen(at) }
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

    private fun main(block: () -> Unit) = instrumentation.runOnMainSync(block)
    private fun shown(id: String) = app.getSystemService(NotificationManager::class.java).activeNotifications.firstOrNull { it.tag == id }?.notification
    private fun title(n: Notification?) = n?.extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString()
    private fun lines(n: Notification?) = n?.extras?.getParcelableArray(Notification.EXTRA_MESSAGES)?.map { (it as android.os.Bundle).getCharSequence("text").toString() }
    private fun rows(vararg list: String) { js("setRows([" + list.joinToString(",") + "])") }
    private val zofia = "{id:100000,name:'Zofia Testowa',text:'Cześć',age:'5 min'}"
    private val klub = "{id:100001,name:'Klub Wędkarski',text:'Bartek: jadę',age:'2 godz.',plain:true}"

    /** Cała droga: włączone powiadomienia, okno zwinięte na 5 minut, wiadomość, dotknięcie, zamknięte okno, awaria strony. */
    @Test fun notificationsWhileAway() {
        try { away() } finally { shell("cmd statusbar collapse"); app.getSharedPreferences("mek", 0).edit().putBoolean("listen", false).commit() }
    }

    /** Przyciski w powiadomieniach i połączenia, od prawdziwego powiadomienia do strony. */
    @Test fun buttonsInNotifications() {
        try { buttons() } finally { app.getSharedPreferences("mek_mute", 0).edit().clear().commit(); app.getSharedPreferences("mek", 0).edit().putBoolean("listen", false).commit() }
    }

    private fun note(id: String, kind: Int) = app.getSystemService(NotificationManager::class.java).activeNotifications.firstOrNull { it.tag == id && it.id == kind }?.notification
    private fun away(text: String, id: String = "100000", name: String = "Zofia Testowa") = "{id:$id,name:'$name',text:'$text',age:'teraz',unread:true}"

    private fun buttons() {
        for (name in listOf("CAMERA", "RECORD_AUDIO")) instrumentation.uiAutomation.grantRuntimePermission(app.packageName, "android.permission.$name")
        listening()
        shell("input keyevent KEYCODE_HOME")
        until(20, "zejście z ekranu") { var v = true; main { v = Page.visible }; !v }
        SystemClock.sleep(1500L)

        // Odpowiedz: dokładnie jedna wiadomość, do właściwego czatu.
        rows(away("Będziesz?"), klub)
        until(15, "powiadomienie") { note("100000", Notifier.NEWS_ID) != null }
        val answer = note("100000", Notifier.NEWS_ID)!!.actions
        assertEquals(listOf("Odpowiedz", "Przeczytane", "Wycisz"), answer.map { it.title.toString() })
        val typed = Intent()
        RemoteInput.addResultsToIntent(answer[0].remoteInputs, typed, android.os.Bundle().apply { putCharSequence(Notifier.TEXT, "Będę o 18, zażółć") })
        answer[0].actionIntent.send(app, 0, typed)
        until(30, "wysłana odpowiedź") { js("sent.length") != "0" }
        SystemClock.sleep(4000L)
        assertEquals("\"100000|Będę o 18, zażółć\"", js("sent.map(s => s.join('|')).join(';')"))
        assertTrue(Journal.read(app).joinToString("\n"), journal("odpowiedź z powiadomienia: wysłana"))
        assertEquals("strona dalej wie, że nikt nie patrzy", "\"hidden\"", js("document.visibilityState"))

        // Przeczytane.
        rows(zofia, "{id:100001,name:'Klub Wędkarski',text:'Ola: hej',age:'teraz',unread:true,plain:true}")
        until(15, "drugie powiadomienie") { note("100001", Notifier.NEWS_ID) != null }
        note("100001", Notifier.NEWS_ID)!!.actions[1].actionIntent.send()
        until(20, "przeczytane na stronie") { js("data.some(c => c.unread)") == "false" }
        assertNull(note("100001", Notifier.NEWS_ID))

        // Wycisz: tylko w MEK-u, tylko ten czat.
        rows(away("Jeszcze jedno"), klub)
        until(15, "powiadomienie do wyciszenia") { note("100000", Notifier.NEWS_ID) != null }
        note("100000", Notifier.NEWS_ID)!!.actions[2].actionIntent.send()
        until(10, "zniknięcie po wyciszeniu") { note("100000", Notifier.NEWS_ID) == null }
        rows(away("Halo?"), klub); SystemClock.sleep(5000L)
        assertNull("wyciszony czat", note("100000", Notifier.NEWS_ID))

        // Facebook mruga tytułem, dopóki wiadomość czeka. To nie są nowe wiadomości, więc telefon ma milczeć.
        js("document.title = 'Messenger'"); SystemClock.sleep(9000L)
        rows(zofia, "{id:100001,name:'Klub Wędkarski',text:'Ola: czekam',age:'teraz',unread:true,plain:true}")
        until(15, "nieprzeczytana wiadomość") { note("100001", Notifier.NEWS_ID) != null }
        js("window.blink = setInterval(() => { document.title = document.title === '(1) Messenger' ? 'Klub Wędkarski wysłał wiadomość' : '(1) Messenger'; }, 1000)")
        SystemClock.sleep(75_000L)
        assertFalse("mrugający tytuł nie wibruje\n" + Journal.read(app).joinToString("\n"), journal("licznik urósł"))
        assertNull(app.getSystemService(NotificationManager::class.java).activeNotifications.firstOrNull { it.id == Notifier.UNKNOWN })
        js("clearInterval(blink), document.title = 'Messenger'")

        // Wyciszone są tylko wiadomości: ktoś z wyciszonego czatu dalej może się dodzwonić.
        rows(zofia, klub)
        js("ring('Zofia Testowa')")
        until(15, "dzwonek z wyciszonego czatu") { note("100000", Notifier.CALL_ID) != null }
        js("hang()")
        until(15, "koniec dzwonka z wyciszonego czatu") { note("100000", Notifier.CALL_ID) == null }
        SystemClock.sleep(9000L)

        // Połączenie: dzwonek, Odrzuć.
        rows(zofia, klub)
        js("ring('Klub Wędkarski')")
        until(15, "dzwonek") { note("100001", Notifier.CALL_ID) != null }
        val call = note("100001", Notifier.CALL_ID)!!
        assertEquals(Notifier.CALLS, call.channelId); assertEquals(listOf("Odrzuć", "Odbierz"), call.actions.map { it.title.toString() })
        assertNotNull("okno na zablokowany ekran", call.fullScreenIntent)
        assertTrue("dzwoni ciągle", call.flags and Notification.FLAG_INSISTENT != 0)
        SystemClock.sleep(1500L); picture("dzwonek")
        call.actions[0].actionIntent.send()
        until(10, "odrzucone na stronie") { js("calls.join()") == "\"nie\"" }
        until(5, "cisza po odrzuceniu") { note("100001", Notifier.CALL_ID) == null }
        SystemClock.sleep(9000L)

        // Nikt nie odebrał: zostaje ślad.
        js("ring('Klub Wędkarski')"); until(15, "drugi dzwonek") { note("100001", Notifier.CALL_ID) != null }
        js("hang()")
        until(15, "nieodebrane") { note("100001", Notifier.CALL_ID) == null && lines(note("100001", Notifier.NEWS_ID))?.last() == "📞 Nieodebrane połączenie" }
        SystemClock.sleep(9000L)

        // Odbierz: okno wraca na ekran, a skrypt naciska „Zaakceptuj”.
        js("window.marker = 'lista'; ring('Klub Wędkarski')"); until(15, "trzeci dzwonek") { note("100001", Notifier.CALL_ID) != null }
        shell("am start -n ${app.packageName}/com.mek.app.MainActivity --es ${Notifier.ANSWER} obce-haslo")
        until(20, "okno na ekranie") { var v = false; main { v = Page.visible }; v }
        SystemClock.sleep(3000L)
        assertEquals("obca aplikacja nie odbierze połączenia", "\"nie\"", js("calls.join()"))
        main { Page.answer() }
        until(15, "odebrane na stronie") { js("calls.join()") == "\"nie,tak\"" }

        // Rozmowa w osobnym oknie, a lista zostaje pod spodem.
        js("window.open('https://www.facebook.com/groupcall/ROOM:1/')")
        until(30, "okno rozmowy") { var t = false; main { t = Page.talking }; t }
        SystemClock.sleep(3000L); picture("rozmowa")
        assertEquals("\"lista\"", js("window.marker"))
        assertTrue(find("‹ Lista rozmów") != null)
        fun callShows(text: String) {
            main { Page.callPage!!.loadDataWithBaseURL("https://www.facebook.com/groupcall/ROOM:1/", "<body style='background:#000;color:#fff'>$text</body>", "text/html", "utf-8", "https://www.facebook.com/groupcall/ROOM:1/") }
        }
        // Koniec rozmowy, gdy patrzysz na okno: zostaje „Połącz ponownie”, ale rozmowa już nie trwa.
        callShows("<p>W pełni szyfrowane</p>"); SystemClock.sleep(6000L)
        main { assertTrue("rozmowa trwa", Page.talking) }
        callShows("<p>Zakończono połączenie</p><p>Połącz ponownie</p><p>Zamknij</p>")
        until(15, "koniec rozmowy zauważony") { var t = true; main { t = Page.talking }; !t }
        assertTrue("okno zostaje", find("‹ Lista rozmów") != null)
        callShows("<p>Dzwonienie…</p>"); until(15, "ponowne połączenie") { var t = false; main { t = Page.talking }; t }
        // Koniec rozmowy, gdy przeglądasz listę: okno i zielony pasek znikają same.
        val back = android.graphics.Rect(); find("‹ Lista rozmów")!!.getBoundsInScreen(back)
        shell("input tap ${back.left + 60} ${back.centerY()}")
        until(10, "zielony pasek") { find("🟢 Trwa rozmowa. Dotknij, aby wrócić") != null }
        callShows("<p>Zakończono połączenie</p><p>Połącz ponownie</p><p>Zamknij</p>")
        until(15, "pasek znika sam") { find("🟢 Trwa rozmowa. Dotknij, aby wrócić") == null }
        until(10, "zamknięte okno rozmowy") { find("‹ Lista rozmów") == null }
        assertEquals("\"lista\"", js("window.marker"))
        assertTrue(journal("okno rozmowy zamknięte"))
        Journal.read(app).takeLast(30).forEach { log("dziennik: $it") }
        main { ListenService.enable(app, false); activity.finish() }
        cookie("c_user=; Domain=.facebook.com; Path=/; Secure; Max-Age=0")
    }

    private fun listening() {
        instrumentation.uiAutomation.grantRuntimePermission(app.packageName, "android.permission.POST_NOTIFICATIONS")
        app.getSharedPreferences("mek_seen", 0).edit().clear().commit()
        open()
        until(60, "prawdziwa strona") { js("document.readyState === 'complete' && location.pathname.startsWith('/login')") == "true" }
        main { ListenService.enable(activity, true) }
        SystemClock.sleep(8000L)
        main { Page.view!!.settings.blockNetworkLoads = true }
        show("czat.html", "https://www.facebook.com/pusta")
        SystemClock.sleep(3000L)
        cookie("c_user=0; Domain=.facebook.com; Path=/; Secure; Max-Age=86400")
        show("nowe.html", "https://www.facebook.com/messages/")
        rows(zofia, klub)
        until(20, "skrypt powiadomień") { js("!!window.__mekNews && window.__mekNews.scan() > 1e12") == "true" }
    }

    private fun away() {
        listening()
        js("window.marker = 'ta sama strona'")

        // Przy otwartym oknie nic nie dzwoni.
        rows("{id:100000,name:'Zofia Testowa',text:'Widzę to na ekranie',age:'teraz',unread:true}", klub)
        SystemClock.sleep(4000L); assertNull(shown("100000"))
        rows(zofia, klub); SystemClock.sleep(1500L)

        shell("input keyevent KEYCODE_HOME")
        until(20, "zejście z ekranu") { var v = true; main { v = Page.visible }; !v }
        SystemClock.sleep(1500L)
        var worst = 0L
        repeat(10) {
            SystemClock.sleep(30_000L)
            val beat = app.getSharedPreferences("mek", 0).getLong("beat", 0L)
            worst = maxOf(worst, (System.currentTimeMillis() - beat) / 1000)
            assertEquals("strona ma wiedzieć, że nikt nie patrzy", "\"hidden\"", js("document.visibilityState"))
        }
        log("5 minut w tle, najdłuższa cisza strony: ${worst}s")
        assertTrue("strona stanęła: $worst", worst < 90)
        rows("{id:100001,name:'Klub Wędkarski',text:'Bartek: już jestem',age:'teraz',unread:true,plain:true}", zofia)
        until(15, "powiadomienie") { shown("100001") != null }
        assertEquals("Klub Wędkarski", title(shown("100001"))); assertEquals(listOf("Bartek: już jestem"), lines(shown("100001")))
        rows("{id:100001,name:'Klub Wędkarski',text:'Bartek: już jestem',age:'1 min',unread:true,plain:true}", zofia)
        SystemClock.sleep(20_000L)
        assertEquals("jedna wiadomość, jedno powiadomienie", 1, lines(shown("100001"))!!.size)
        rows("{id:100001,name:'Klub Wędkarski',text:'Ola: czekamy',age:'teraz',unread:true,plain:true}", "{id:100000,name:'Zofia Testowa',text:'Hej',age:'teraz',unread:true}")
        until(15, "drugi czat") { shown("100000") != null && lines(shown("100001"))!!.size == 2 }
        shell("cmd statusbar expand-notifications"); SystemClock.sleep(2500L); picture("powiadomienia"); shell("cmd statusbar collapse"); SystemClock.sleep(1000L)
        // Przeczytane gdzie indziej znika.
        rows("{id:100001,name:'Klub Wędkarski',text:'Ola: czekamy',age:'teraz',unread:true,plain:true}", "{id:100000,name:'Zofia Testowa',text:'Hej',age:'1 min'}")
        until(15, "zniknięcie po przeczytaniu") { shown("100000") == null }

        // Dotknięcie otwiera dokładnie ten czat, w tej samej wczytanej stronie.
        shell("cmd statusbar expand-notifications"); SystemClock.sleep(2500L)
        picture("przed-dotknieciem")
        // Zostało tylko powiadomienie Klubu, więc jest na samej górze paska.
        val size = app.resources.displayMetrics
        shell("input tap ${size.widthPixels * 2 / 5} ${(android.graphics.Point().also { @Suppress("DEPRECATION") activity.windowManager.defaultDisplay.getRealSize(it) }.y * 0.342f).toInt()}")
        until(20, "okno po dotknięciu") { var v = false; main { v = Page.visible }; v }
        until(6, "właściwy czat") { js("window.opened || ''") == "\"/messages/t/100001/\"" }
        assertEquals("\"visible\"", js("document.visibilityState"))
        SystemClock.sleep(4000L)
        show("nowe.html", "https://www.facebook.com/messages/"); rows(zofia, klub)
        until(20, "skrypt po powrocie") { js("!!window.__mekNews && window.__mekNews.scan() > 1e12") == "true" }
        js("window.marker = 'ta sama strona'")

        // Zamknięte okno: strona zostaje i dalej słucha.
        main { activity.finish() }
        until(20, "zamknięcie okna") { var v = true; main { v = Page.visible }; !v }
        SystemClock.sleep(45_000L)
        rows("{id:100000,name:'Zofia Testowa',text:'Jesteś?',age:'teraz',unread:true}", klub)
        until(15, "powiadomienie po zamknięciu okna") { lines(shown("100000"))?.last() == "Jesteś?" }
        open()
        assertEquals("\"ta sama strona\"", js("window.marker"))
        until(10, "okno znów widoczne") { js("document.visibilityState") == "\"visible\"" }

        // Awaria strony w tle: sama się podnosi, a MEK działa dalej.
        main { activity.finish() }; SystemClock.sleep(3000L)
        var old: WebView? = null; main { old = Page.view; old!!.loadUrl("chrome://crash") }
        until(30, "nowa strona po awarii") { var ok = false; main { ok = Page.view != null && Page.view !== old }; ok }
        assertTrue(journal("strona padła"))
        main { ListenService.enable(app, false) }
        until(20, "koniec nasłuchu") { app.getSystemService(NotificationManager::class.java).activeNotifications.none { it.notification.channelId == Notifier.QUIET } }
        cookie("c_user=; Domain=.facebook.com; Path=/; Secure; Max-Age=0")
        Journal.read(app).takeLast(30).forEach { log("dziennik: $it") }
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

    /** Plik, który istnieje tylko w pamięci strony, ma dojść w całości, choć strona od razu go zwalnia. Okno wyboru miejsca zastępuje test. */
    @Test fun savedFileArrivesWhole() {
        val uri = app.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, "mek-test.bin"); put(MediaStore.Downloads.MIME_TYPE, "application/octet-stream")
        })!!
        val filter = IntentFilter(Intent.ACTION_CREATE_DOCUMENT).apply { addCategory(Intent.CATEGORY_OPENABLE); addDataType("*/*") }
        val monitor = instrumentation.addMonitor(filter, Instrumentation.ActivityResult(Activity.RESULT_OK, Intent().setData(uri)), true)
        try {
            Journal.clear(app)
            open()
            fake("<a id=mek download='plan.bin' style='position:fixed;left:0;top:0;width:100%;height:100%'>plik</a>")
            js(Downloads.KEEP)
            js("(() => { const b = new Uint8Array(1000000); for (let i = 0; i < b.length; i++) b[i] = i % 251; const u = URL.createObjectURL(new Blob([b], { type: 'application/pdf' })); mek.href = u; mek.addEventListener('click', () => setTimeout(() => URL.revokeObjectURL(u), 0)); })()")
            tapPage(0.5f)
            until(40, "zapisany plik") { journal("plik zapisany") }
            val saved = app.contentResolver.openInputStream(uri)!!.use { it.readBytes() }
            assertEquals(1_000_000, saved.size)
            assertTrue("zawartość bez zmian", saved.indices.all { saved[it] == (it % 251).toByte() })
        } finally {
            instrumentation.removeMonitor(monitor)
            app.contentResolver.delete(uri, null, null)
        }
        main { activity.finish() }
    }

    /** Na zablokowanym ekranie widać, kto dzwoni, ale nie widać rozmów. */
    @Test fun callOnLockedScreen() {
        instrumentation.uiAutomation.grantRuntimePermission(app.packageName, "android.permission.POST_NOTIFICATIONS")
        shell("appops set ${app.packageName} USE_FULL_SCREEN_INTENT allow")
        fun top() = shell("dumpsys activity activities").lines().filter { "ResumedActivity" in it }.joinToString()
        open()
        try {
            shell("input keyevent KEYCODE_HOME")
            until(20, "zejście z ekranu") { var v = true; main { v = Page.visible }; !v }
            shell("input keyevent KEYCODE_SLEEP"); SystemClock.sleep(4000L)
            main { Page.notifier.news(JSONObject().put("id", "100001").put("path", "/messages/t/100001/").put("name", "Klub Wędkarski").put("call", true)) }
            until(20, "okno połączenia") { "CallActivity" in top() }
            until(10, "kto dzwoni") { find("Klub Wędkarski") != null && find("Odbierz") != null && find("Odrzuć") != null }
            SystemClock.sleep(1000L); picture("polaczenie-blokada")
            main { assertFalse("rozmów nie widać", Page.visible) }
            main { Page.notifier.hush("100001", false) }
            until(15, "okno znika po połączeniu") { "CallActivity" !in top() }
            assertNull(note("100001", Notifier.CALL_ID))
        } finally {
            main { Page.notifier.hush("100001", false) }
            shell("input keyevent KEYCODE_WAKEUP"); shell("wm dismiss-keyguard"); SystemClock.sleep(1500L)
        }
        main { activity.finish() }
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

    /** Bez internetu MEK mówi o tym wprost, a po jego powrocie sam wczytuje stronę. */
    @Test fun comesBackAfterNoInternet() {
        try {
            shell("cmd connectivity airplane-mode enable"); SystemClock.sleep(6000L)
            open()
            until(60, "komunikat o braku połączenia") { find("Brak połączenia, próbuję ponownie") != null }
            picture("bez-internetu")
            main { assertEquals("Brak połączenia z Facebookiem, próbuję ponownie", Page.status()) }
            assertTrue(journal("strona nie wczytała się"))
        } finally { shell("cmd connectivity airplane-mode disable") }
        until(120, "strona po powrocie internetu") { js("location.host + ' ' + (document.readyState === 'complete')") == "\"www.facebook.com true\"" }
        until(10, "zwykły adres") { find("Brak połączenia, próbuję ponownie") == null && find("www.facebook.com") != null }

        // Serwer milczy (zamknięty port): MEK mówi, że się łączy, nie czeka bez końca i sam wraca na zwykły adres.
        Journal.clear(app)
        main { Page.patience = 4000L; Page.attempt("https://www.facebook.com:81/messages") }
        until(10, "widać łączenie") { find("Łączę z Facebookiem…") != null || journal("strona nie wczytała się") }
        until(40, "próba przerwana") { journal("Facebook nie odpowiada od") || journal("strona nie wczytała się") }
        main { Page.patience = 30_000L; Page.refresh() }
        until(90, "strona po martwym połączeniu") { js("location.host + ' ' + location.port + ' ' + (document.readyState === 'complete')") == "\"www.facebook.com  true\"" }
        until(10, "zwykły adres po odświeżeniu") { find("www.facebook.com") != null && find("Łączę z Facebookiem…") == null }
        main { assertFalse(Page.offline) }
        Journal.read(app).takeLast(8).forEach { log("łączenie: $it") }
        main { activity.finish() }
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
        main { Page.view!!.settings.blockNetworkLoads = true } // prawdziwy Facebook kasuje udawane ciasteczko
        fake("<p id=mek>test</p>")
        js("localStorage.setItem('mek-test', 'zostaje')")
        val latch = CountDownLatch(1)
        instrumentation.runOnMainSync {
            CookieManager.getInstance().setCookie("https://www.facebook.com", "c_user=0; Domain=.facebook.com; Path=/; Secure; Max-Age=86400") { latch.countDown() }
        }
        assertTrue(latch.await(10, TimeUnit.SECONDS))
        SystemClock.sleep(3000L)
        shell("input keyevent KEYCODE_HOME")
        until(20, "zejście z ekranu") { var v = true; main { v = Page.visible }; !v }
        SystemClock.sleep(1500L)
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
