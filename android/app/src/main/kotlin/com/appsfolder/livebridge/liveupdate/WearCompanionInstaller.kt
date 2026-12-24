package com.kakao.taxi.liveupdate

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.wear.remote.interactions.RemoteActivityHelper
import io.github.muntashirakon.adb.AbsAdbConnectionManager
import java.io.File
import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.cert.Certificate
import java.util.Date
import java.util.concurrent.Executors
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.jce.provider.BouncyCastleProvider
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder

/**
 * Round 490: companion install without a PC.
 *
 * Mainstream path (non-technical users): the wear module ships in the
 * same Play Store listing as the phone app, so Play offers/installs it
 * on the watch like any normal Wear OS app. [openPlayStoreOnWatch]
 * opens that listing on the watch itself — one tap to install, no
 * pairing code, no Developer options.
 *
 * Sideload fallback (GitHub build): Wireless ADB pairing inside the
 * app via libadb-android (Apache-2.0/GPL-3.0 dual license), installing
 * the wear APK embedded in this app's assets at build time. No
 * Shizuku, no Accessibility, no root either way.
 */
object WearCompanionInstaller {

    /** Open the Play Store listing on the watch for one-tap install. */
    fun openPlayStoreOnWatch(context: Context, onResult: (Boolean) -> Unit) {
        val helper = RemoteActivityHelper(context)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            data = Uri.parse("market://details?id=${context.packageName}")
            addCategory(Intent.CATEGORY_BROWSABLE)
        }
        val future = helper.startRemoteActivity(intent)
        future.addListener(
            { onResult(runCatching { future.get() }.isSuccess) },
            { it.run() }
        )
    }

    data class InstallResult(val ok: Boolean, val message: String)

    /**
     * Pair + connect + install the embedded companion APK over
     * Wireless ADB. Runs on a background thread; [onStage] reports
     * human-readable progress ("pairing", "connecting", "installing",
     * "done" or an error message).
     */
    fun installViaWirelessAdb(
        context: Context,
        host: String,
        pairingPort: Int,
        pairingCode: String,
        connectPort: Int,
        onStage: (String) -> Unit,
        onDone: (InstallResult) -> Unit
    ) {
        Executors.newSingleThreadExecutor().execute {
            val result = runCatching {
                val apk = extractEmbeddedApk(context)
                val manager = AdbManager.get(context)
                if (pairingCode.isNotBlank() && pairingPort > 0) {
                    onStage("pairing")
                    check(manager.pair(host, pairingPort, pairingCode)) {
                        "pairing failed"
                    }
                }
                onStage("connecting")
                check(manager.connect(host, connectPort)) { "connect failed" }
                try {
                    onStage("installing")
                    val output = streamInstall(manager, apk)
                    check(output.contains("Success")) { output.trim() }
                } finally {
                    runCatching { manager.disconnect() }
                }
                onStage("done")
                InstallResult(true, "Success")
            }.getOrElse { e ->
                InstallResult(false, e.message ?: e.javaClass.simpleName)
            }
            onDone(result)
        }
    }

    private fun extractEmbeddedApk(context: Context): File {
        val out = File(context.cacheDir, "wear-companion.apk")
        context.assets.open("wear/companion.apk").use { input ->
            out.outputStream().use { input.copyTo(it) }
        }
        return out
    }

    /** `cmd package install -S` streaming, same as `adb install`. */
    private fun streamInstall(manager: AdbManager, apk: File): String {
        val stream = manager.openStream(
            "exec:cmd package install -r -t -S ${apk.length()}"
        )
        stream.openOutputStream().use { out ->
            apk.inputStream().use { it.copyTo(out) }
            out.flush()
        }
        return stream.openInputStream().bufferedReader().readText()
    }

    private class AdbManager private constructor(context: Context) :
        AbsAdbConnectionManager() {

        private val keyStoreFile = File(context.filesDir, "adbkey.p12")
        private val privateKey: PrivateKey
        private val certificate: Certificate

        init {
            setApi(Build.VERSION.SDK_INT)
            val password = "livebridge".toCharArray()
            val ks = KeyStore.getInstance("PKCS12")
            if (keyStoreFile.exists()) {
                keyStoreFile.inputStream().use { ks.load(it, password) }
                privateKey = ks.getKey("adb", password) as PrivateKey
                certificate = ks.getCertificate("adb")
            } else {
                val generator = KeyPairGenerator.getInstance("RSA")
                generator.initialize(2048, SecureRandom())
                val pair = generator.generateKeyPair()
                privateKey = pair.private
                certificate = selfSigned(pair)
                ks.load(null, password)
                ks.setKeyEntry(
                    "adb", privateKey, password, arrayOf(certificate)
                )
                keyStoreFile.outputStream().use { ks.store(it, password) }
            }
        }

        private fun selfSigned(pair: java.security.KeyPair): Certificate {
            val now = System.currentTimeMillis()
            val name = X500Name("CN=LiveBridge")
            val builder = JcaX509v3CertificateBuilder(
                name,
                BigInteger.valueOf(now),
                Date(now - 86_400_000),
                Date(now + 10L * 365 * 86_400_000),
                name,
                pair.public
            )
            val signer = JcaContentSignerBuilder("SHA256withRSA")
                .setProvider(BouncyCastleProvider())
                .build(pair.private)
            return JcaX509CertificateConverter()
                .setProvider(BouncyCastleProvider())
                .getCertificate(builder.build(signer))
        }

        override fun getPrivateKey(): PrivateKey = privateKey
        override fun getCertificate(): Certificate = certificate
        override fun getDeviceName(): String = "LiveBridge"

        companion object {
            @Volatile private var instance: AdbManager? = null
            fun get(context: Context): AdbManager =
                instance ?: synchronized(this) {
                    instance ?: AdbManager(context.applicationContext)
                        .also { instance = it }
                }
        }
    }
}
