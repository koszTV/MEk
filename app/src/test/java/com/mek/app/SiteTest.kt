package com.mek.app

import org.junit.Assert.*
import org.junit.Test

class SiteTest {
    @Test fun onlyFacebookOpensInside() {
        for (host in listOf("facebook.com", "www.facebook.com", "l.facebook.com", "www.messenger.com", "WWW.Facebook.com"))
            assertTrue(host, Site.isOwn("https", host))
        for (host in listOf("facebook.com.evil.pl", "evilfacebook.com", "example.com", "", null))
            assertFalse("$host", Site.isOwn("https", host))
        assertFalse(Site.isOwn("http", "www.facebook.com"))
        assertFalse(Site.isOwn("intent", "www.facebook.com"))
        assertFalse(Site.isOwn(null, null))
    }

    @Test fun onlyTheMessagesSiteMayRecord() {
        assertTrue(Site.mayRecord("https", "www.facebook.com", -1))
        assertTrue(Site.mayRecord("https", "www.facebook.com", 443))
        assertFalse(Site.mayRecord("https", "www.facebook.com", 8443))
        assertFalse(Site.mayRecord("https", "apps.facebook.com", -1))
        assertFalse(Site.mayRecord("http", "www.facebook.com", -1))
        assertFalse(Site.mayRecord("https", null, -1))
    }

    @Test fun addOnsRunOnlyInMessagesAfterSigningIn() {
        fun ok(host: String?, path: String?, signedIn: Boolean = true, scheme: String = "https", port: Int = -1) = Site.mayAddOn(scheme, host, port, path, signedIn)
        assertTrue(ok("www.facebook.com", "/messages"))
        assertTrue(ok("www.facebook.com", "/messages/e2ee/t/1/"))
        assertFalse(ok("www.facebook.com", "/messages", signedIn = false))
        for (path in listOf("/login/", "/login.php", "/checkpoint/1", "/two_step_verification/", "/", "/messagesx", null)) assertFalse("$path", ok("www.facebook.com", path))
        assertFalse(ok("m.facebook.com", "/messages"))
        assertFalse(ok("www.facebook.com.evil.pl", "/messages"))
        assertFalse(ok("www.facebook.com", "/messages", scheme = "http"))
        assertFalse(ok("www.facebook.com", "/messages", port = 8443))
    }

    @Test fun chatsAreKnownByIdentifier() {
        assertTrue(Site.isChat("/messages/t/123/")); assertTrue(Site.isChat("/messages/e2ee/t/123"))
        for (bad in listOf("/messages/", "/messages/t/", "/messages/t/abc", "/messages/t/1/../../x", "//evil.pl/messages/t/1", "/messages/t/1?x=1", "https://www.facebook.com/messages/t/1", null)) assertFalse("$bad", Site.isChat(bad))
        assertTrue(Site.sameChat("/messages/t/123/", "/messages/e2ee/t/123"))
        assertFalse(Site.sameChat("/messages/t/123/", "/messages/t/1234/"))
        assertFalse(Site.sameChat(null, null))
    }

    @Test fun onlyGroupcallIsACallWindow() {
        assertTrue(Site.isCall("/groupcall/ROOM:1/")); assertTrue(Site.isCall("/groupcall"))
        for (other in listOf("/messages/t/1", "/groupcallx", "/", null)) assertFalse("$other", Site.isCall(other))
    }

    @Test fun picturesOnlyFromFacebookServers() {
        assertTrue(Notifier.mayLoad("https://scontent-waw2-1.xx.fbcdn.net/v/t1.jpg?x=1"))
        for (bad in listOf("", "http://scontent.fbcdn.net/a", "https://fbcdn.net.evil.pl/a.jpg", "https://evil.pl/fbcdn.net", "https://a@scontent.fbcdn.net/a", "https://scontent.fbcdn.net:8443/a")) assertFalse(bad, Notifier.mayLoad(bad))
    }

    @Test fun filesOnlyFromFacebookServers() {
        assertTrue(Site.isFile("https", "scontent-waw2-1.xx.fbcdn.net")); assertTrue(Site.isFile("https", "cdn.fbsbx.com"))
        for (other in listOf("www.facebook.com", "fbcdn.net.evil.pl", "evilfbcdn.net", null)) assertFalse("$other", Site.isFile("https", other))
        assertFalse(Site.isFile("http", "cdn.fbsbx.com"))
        assertTrue(Site.mayFetch("https", "www.facebook.com", -1)); assertTrue(Site.mayFetch("https", "cdn.fbsbx.com", 443))
        assertFalse(Site.mayFetch("https", "cdn.fbsbx.com", 8443)); assertFalse(Site.mayFetch("http", "cdn.fbsbx.com", -1)); assertFalse(Site.mayFetch("https", "example.com", -1))
    }

    @Test fun namesOfSavedFiles() {
        val day = "2027-01-02 20.15.03"
        assertEquals("plan zajęć.pdf", Site.fileName("plan zajęć.pdf", "pdf", day))
        assertEquals("Messenger $day.jpg", Site.fileName("", "jpg", day))
        assertEquals("zdjęcie.jpg", Site.fileName("zdjęcie", "jpg", day))
        assertEquals("etc passwd.txt", Site.fileName("../../etc/passwd", "txt", day))
        assertEquals("a b c.bin", Site.fileName("a:b\n c", "bin", day))
        assertTrue(Site.fileName("x".repeat(500) + ".mp4", "mp4", day).let { it.length <= 120 && it.endsWith(".mp4") })
    }

    @Test fun kindsOfPages() {
        val www = "www.facebook.com"
        assertEquals("logowanie", Site.kind(www, "/login/"))
        assertEquals("logowanie", Site.kind(www, "/login.php"))
        assertEquals("weryfikacja Facebooka", Site.kind(www, "/checkpoint/123"))
        assertEquals("weryfikacja Facebooka", Site.kind(www, "/two_step_verification/authentication/"))
        assertEquals("lista rozmów", Site.kind(www, "/messages"))
        assertEquals("lista rozmów", Site.kind(www, "/messages/"))
        assertEquals("czat", Site.kind(www, "/messages/t/123/"))
        assertEquals("czat szyfrowany", Site.kind(www, "/messages/e2ee/t/123/"))
        assertEquals("inna strona Facebooka", Site.kind(www, "/loginhelp"))
        assertEquals("inna strona Facebooka", Site.kind(www, null))
        assertEquals("obca strona", Site.kind("example.com", "/messages"))
        assertEquals("pusta strona", Site.kind(null, null))
    }

    @Test fun unreadCounter() {
        assertEquals(2, Site.unread("(2) Messenger | Facebook"))
        assertEquals(20, Site.unread("(20+) Facebook"))
        assertEquals(0, Site.unread("Messenger (2)"))
        assertEquals(0, Site.unread(null))
    }

    @Test fun desktopAgentKeepsTheRealVersion() {
        val agent = Site.desktopAgent("Mozilla/5.0 (Linux; Android 14; SM-S918B; wv) AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/143.0.7499.34 Mobile Safari/537.36")
        assertTrue(agent.contains("Chrome/143.0.0.0"))
        assertFalse(agent.contains("Mobile"))
    }

    @Test fun journalNeverRepeatsTheTitle() {
        val watch = TitleWatch(1000L)
        assertEquals("tytuł zmienił się (bez licznika)", watch.changed("Messenger", 0L))
        assertNull(watch.changed("Messenger", 1L))
        assertEquals("tytuł: nieprzeczytane 1", watch.changed("(1) Messenger", 2L))
        assertNull(watch.changed("(1) Anna Kowalska pisze", 3L))
        val later = watch.changed("(1) Messenger", 5000L)
        assertEquals("tytuł zmienił się (bez licznika)", later)
        assertEquals("tytuł: nieprzeczytane 2", watch.changed("(2) Anna Kowalska", 5001L))
        assertEquals("tytuł: brak nieprzeczytanych", watch.changed("Messenger", 5002L))
    }

    @Test fun blinkingTitleIsNotANewMessage() {
        val watch = CounterWatch(8000L); var now = 0L
        assertTrue(watch.rose("(1) Messenger", now))
        repeat(50) { now += 1000; assertFalse(watch.rose("Anna wysłała wiadomość", now)); now += 1000; assertFalse(watch.rose("(1) Messenger", now)) }
        assertTrue(watch.rose("(2) Messenger", now + 500))
        assertFalse(watch.rose("(1) Messenger", now + 1000)) // jedną przeczytano
        assertFalse(watch.rose("Messenger", now + 2000))
        assertTrue(watch.rose("(1) Messenger", now + 20_000)) // wszystko było przeczytane, a to jest nowe
    }
}
