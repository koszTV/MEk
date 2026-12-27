package com.mek.app

import android.content.Intent
import android.os.SystemClock
import android.util.Log
import android.webkit.CookieManager
import android.webkit.WebView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.FileInputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Prawdziwy WebView na emulatorze. Skrypty wstrzykuje tylko test, nigdy sama aplikacja. */
@RunWith(AndroidJUnit4::class)
class TrialTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext
    private lateinit var activity: MainActivity
    private val page get() = MainActivity::class.java.getDeclaredField("webView").apply { isAccessible = true }.get(activity) as WebView

    private fun log(text: String) { Log.i("MekTest", text) }
    private fun shell(command: String) = FileInputStream(instrumentation.uiAutomation.executeShellCommand(command).fileDescriptor).use { String(it.readBytes()) }
    private fun picture(name: String) { shell("screencap -p /data/local/tmp/mek-$name.png") }
    private fun js(code: String): String? {
        val latch = CountDownLatch(1); var value: String? = null
        instrumentation.runOnMainSync { page.evaluateJavascript(code) { value = it; latch.countDown() } }
        return if (latch.await(20, TimeUnit.SECONDS)) value else null
    }
    private fun until(seconds: Int, what: String, ok: () -> Boolean) {
        val end = SystemClock.elapsedRealtime() + seconds * 1000L
        while (SystemClock.elapsedRealtime() < end) { if (ok()) return; SystemClock.sleep(250L) }
        picture("timeout"); fail("Nie doczekałem się: $what\n" + Journal.read(app).joinToString("\n"))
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

    /** Raport z prawdziwego Facebooka. Bez konta widać tylko, czy strona w ogóle odpowiada. */
    @Test fun realSite() {
        shell("rm -f /data/local/tmp/mek-*.png")
        for ((desktop, wide) in listOf(true to false, true to true, false to false)) {
            app.getSharedPreferences("mek_trial", 0).edit().putBoolean("desktop", desktop).putBoolean("wide", wide).commit()
            open()
            val name = (if (desktop) "komputer" else "telefon") + (if (wide) "-cala-strona" else "")
            val end = SystemClock.elapsedRealtime() + 60_000L
            while (SystemClock.elapsedRealtime() < end && js("document.readyState === 'complete' && document.body.innerText.length > 40") != "true") SystemClock.sleep(500L)
            SystemClock.sleep(6000L)
            log("$name: " + js("JSON.stringify({host: location.host, path: location.pathname, tytul: document.title, szerokosc: innerWidth, tresc: document.documentElement.scrollWidth, login: !!document.querySelector('[name=email]'), haslo: !!document.querySelector('[type=password]'), agent: navigator.userAgent, tekst: document.body.innerText.slice(0, 300)})"))
            picture(name)
            instrumentation.runOnMainSync { activity.finish() }
            SystemClock.sleep(1500L)
        }
        app.getSharedPreferences("mek_trial", 0).edit().clear().commit()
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
        val at = IntArray(2)
        instrumentation.runOnMainSync { page.getLocationOnScreen(at) }
        SystemClock.sleep(1000L)
        shell("input tap ${at[0] + page.width / 2} ${at[1] + page.height / 2}")
        until(20, "okno wyboru pliku") { !shell("dumpsys activity activities").lines().first { "ResumedActivity" in it }.contains(app.packageName) }
        picture("wybor-pliku")
        shell("input keyevent KEYCODE_BACK")
        until(20, "powrót z wyboru") { journal("wybór pliku: anulowany") }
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
