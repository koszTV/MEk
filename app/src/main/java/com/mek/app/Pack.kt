package com.mek.app

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.util.AtomicFile
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.PublicKey
import java.security.Signature
import java.security.cert.CertificateFactory
import java.util.Base64

internal class Script(val file: String, val name: String, val version: String, val whenRun: String, val changes: String, val code: String)

/**
 * Paczka dodatków. Z serwera przychodzi w podpisanej kopercie {"data": base64, "sig": base64}, podpisanej
 * tym samym kluczem co APK, więc nikt poza właścicielem klucza nie podmieni skryptów.
 */
internal class Pack(val serial: Long, val apk: Long, val minApk: Long, val scripts: List<Script>) {
    fun find(whenRun: String) = scripts.filter { it.whenRun == whenRun }

    /** Dodatki, które w [next] są nowe albo zmienione. */
    fun news(next: Pack) = next.scripts.filter { n -> scripts.none { it.file == n.file && it.code == n.code } }

    companion object {
        /** Podpis zrobiony tym kluczem do czegokolwiek innego nie zadziała jako paczka. */
        const val PURPOSE = "MEK script pack v1\n"
        private val FILE = Regex("[a-z0-9][a-z0-9._-]{0,60}\\.js")
        private const val MAX_CODE = 512 * 1024

        fun parse(list: JSONArray, serial: Long, apk: Long, minApk: Long, read: (JSONObject) -> String): Pack {
            require(list.length() in 1..64) { "Nieprawidłowa lista dodatków" }
            val scripts = (0 until list.length()).map { i ->
                val item = list.getJSONObject(i)
                val file = item.getString("file")
                require(FILE.matches(file)) { "Nieprawidłowa nazwa dodatku" }
                val code = read(item)
                require(code.isNotBlank() && code.length <= MAX_CODE) { "Nieprawidłowy rozmiar: $file" }
                Script(file, item.getString("name").take(80), item.getString("version").take(16), item.getString("when"), item.optString("changes").take(600), code)
            }
            require(scripts.map { it.file }.toSet().size == scripts.size) { "Podwójny dodatek" }
            return Pack(serial, apk, minApk, scripts)
        }

        fun open(raw: ByteArray, keys: List<PublicKey>): Pack {
            val envelope = JSONObject(String(raw, Charsets.UTF_8))
            val data = Base64.getDecoder().decode(envelope.getString("data"))
            val signature = Base64.getDecoder().decode(envelope.getString("sig"))
            require(keys.any { signedBy(it, data, signature) }) { "Nieprawidłowy podpis paczki" }
            val root = JSONObject(String(data, Charsets.UTF_8))
            require(root.getInt("format") == 1) { "Nieznany format paczki" }
            return parse(root.getJSONArray("scripts"), root.getLong("serial"), root.getLong("apk"), root.getLong("minApk")) { it.getString("code") }
        }

        private fun signedBy(key: PublicKey, data: ByteArray, signature: ByteArray) = runCatching {
            Signature.getInstance("SHA256withRSA").run {
                initVerify(key); update(PURPOSE.toByteArray()); update(data); verify(signature)
            }
        }.getOrDefault(false)

        fun readBounded(input: InputStream, limit: Int): ByteArray {
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            while (true) {
                val size = input.read(buffer)
                if (size == -1) return out.toByteArray()
                require(out.size() + size <= limit) { "Paczka jest za duża" }
                out.write(buffer, 0, size)
            }
        }
    }
}

/** Dodatki z APK albo nowsze, zatwierdzone w menu. Podpis jest sprawdzany przy każdym starcie, nie tylko po pobraniu. */
internal class PackStore(
    private val context: Context,
    private val keys: List<PublicKey> = ownKeys(context),
    private val download: () -> ByteArray? = ::fromServer
) {
    private val file = AtomicFile(File(context.noBackupFilesDir, "pack.json"))
    @Suppress("DEPRECATION")
    private val apk = context.packageManager.getPackageInfo(context.packageName, 0).let { if (Build.VERSION.SDK_INT >= 28) it.longVersionCode else it.versionCode.toLong() }

    val bundled: Pack by lazy {
        fun asset(name: String) = context.assets.open(name).use { String(Pack.readBounded(it, LIMIT), Charsets.UTF_8) }
        Pack.parse(JSONArray(asset("List.json")), 0L, apk, apk) { asset(it.getString("file")) }
    }

    fun active(): Pack {
        if (!file.baseFile.exists()) return bundled
        return try {
            // Nowy APK ma w sobie nowsze skrypty niż paczka pobrana dla poprzedniego.
            Pack.open(file.readFully(), keys).takeIf { it.apk == apk && it.minApk <= apk } ?: bundled
        } catch (e: Exception) {
            Log.w("MEK", "Nieprawidłowa zapisana paczka, używam tej z APK", e)
            bundled
        }
    }

    /** Pobiera i sprawdza, ale niczego nie zapisuje ani nie uruchamia. Null: nie ma nic nowszego. */
    fun check(): Pair<Pack, ByteArray>? {
        val raw = download() ?: return null
        val pack = Pack.open(raw, keys)
        if (pack.apk < apk) return null
        require(pack.apk == apk && pack.minApk <= apk) { "Te dodatki wymagają nowszego MEK-a. Zainstaluj nowy APK." }
        val now = active()
        return if (pack.serial > now.serial && now.news(pack).isNotEmpty()) pack to raw else null
    }

    fun install(raw: ByteArray) {
        Pack.open(raw, keys)
        val out = file.startWrite()
        try { out.write(raw); file.finishWrite(out) } catch (e: Exception) { file.failWrite(out); throw e }
    }

    fun restore() = file.delete()

    private companion object {
        const val LIMIT = 4 * 1024 * 1024
        const val ADDRESS = "https://raw.githubusercontent.com/koszTV/MEk/mek-packs/pack.json"

        fun fromServer(): ByteArray? {
            val link = (URL(ADDRESS).openConnection() as HttpURLConnection).apply {
                connectTimeout = 10_000; readTimeout = 10_000; instanceFollowRedirects = false; useCaches = false
            }
            return try {
                if (link.responseCode == 404) return null // żadnej paczki jeszcze nie wydano
                require(link.responseCode == 200) { "serwer odpowiedział błędem ${link.responseCode}" }
                link.inputStream.use { Pack.readBounded(it, LIMIT) }
            } finally { link.disconnect() }
        }

        /** Certyfikat, którym podpisany jest ten APK. Nie ma drugiego klucza do pilnowania. */
        @Suppress("DEPRECATION", "PackageManagerGetSignatures")
        fun ownKeys(context: Context): List<PublicKey> {
            val manager = context.packageManager
            val signers = if (Build.VERSION.SDK_INT >= 28)
                manager.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES).signingInfo?.apkContentsSigners
            else manager.getPackageInfo(context.packageName, PackageManager.GET_SIGNATURES).signatures
            val factory = CertificateFactory.getInstance("X.509")
            return signers.orEmpty().map { factory.generateCertificate(it.toByteArray().inputStream()).publicKey }
        }
    }
}
