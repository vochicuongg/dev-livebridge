package com.kakao.taxi.liveupdate

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import io.github.muntashirakon.adb.AbsAdbConnectionManager
import java.io.File
import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.cert.Certificate
import java.util.Date
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.jce.provider.BouncyCastleProvider
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder

/**
 * Round 491: companion install without a PC, easiest for
 * non-technical users. LiveBridge is not on Play Store, so the
 * default (only) path is Wireless ADB entirely inside the app:
 * the watch is auto-discovered over mDNS/NSD
 * (_adb-tls-pairing / _adb-tls-connect), the user only types the
 * 6-digit pairing code shown on the watch, and the app pairs,
 * connects and installs the wear APK embedded in its assets via
 * libadb-android (Apache-2.0/GPL-3.0). No IP/port entry, no
 * Shizuku, no Accessibility, no root. If the app is ever listed
 * on Play Store, the wear module can ship in that listing and
 * this flow becomes the fallback.
 */
object WearCompanionInstaller {

    data class InstallResult(val ok: Boolean, val message: String)

    private data class Endpoint(val host: String, val port: Int)

    /**
     * Discover the watch, pair with [pairingCode], connect and
     * install the embedded companion APK. [onStage] reports
     * progress keys ("discovering", "pairing", "connecting",
     * "installing", "done"); failures return a stable error key
     * in [InstallResult.message] for the UI to localize:
     * "watch_not_found", "pairing_failed", "connect_failed",
     * "install_failed:<detail>" or the raw exception message.
     */
    fun installViaWirelessAdb(
        context: Context,
        pairingCode: String,
        onStage: (String) -> Unit,
        onDone: (InstallResult) -> Unit
    ) {
        Executors.newSingleThreadExecutor().execute {
            val result = runCatching {
                val apk = extractEmbeddedApk(context)
                val manager = AdbManager.get(context)
                onStage("discovering")
                val pairing = discover(context, "_adb-tls-pairing._tcp", 15)
                    .firstOrNull()
                val pairedHost: String? = if (pairing != null) {
                    onStage("pairing")
                    check(
                        runCatching {
                            manager.pair(pairing.host, pairing.port, pairingCode)
                        }.getOrDefault(false)
                    ) { "pairing_failed" }
                    pairing.host
                } else {
                    // No pairing service: the watch may already be
                    // paired from an earlier install; the connect
                    // service below decides.
                    null
                }
                onStage("connecting")
                val connect = discover(context, "_adb-tls-connect._tcp", 20)
                    .let { found ->
                        found.firstOrNull { it.host == pairedHost }
                            ?: found.firstOrNull()
                    }
                    ?: throw IllegalStateException(
                        if (pairedHost == null) "watch_not_found"
                        else "connect_failed"
                    )
                check(
                    runCatching { manager.connect(connect.host, connect.port) }
                        .getOrDefault(false)
                ) { "connect_failed" }
                try {
                    onStage("installing")
                    val output = streamInstall(manager, apk)
                    // Round 509: owner evidence — Pair and the
                    // watch install succeeded, yet the sheet
                    // showed failure and the phone kept saying
                    // companion not installed. The install
                    // stream result text is not reliable proof
                    // either way; verify the package/version
                    // on the watch itself before deciding.
                    val verified = runCatching {
                        shell(
                            manager,
                            "dumpsys package com.locnall.KimGiSa " +
                                "| grep versionCode"
                        )
                    }.getOrDefault("")
                    check(
                        output.contains("Success") ||
                            verified.contains("versionCode=509")
                    ) {
                        "install_failed:" + output.trim() +
                            " verified=" + verified.trim()
                    }
                    // Round 493: a freshly installed companion sits
                    // in the stopped state — its Wearable listener
                    // never runs and no battery is ever reported,
                    // which left the Watch Now Bar stuck after a
                    // successful Pair. Launch it once over the same
                    // ADB session so it reports battery at once.
                    onStage("launching")
                    runCatching {
                        shell(
                            manager,
                            "am start -n com.locnall.KimGiSa/" +
                                "com.locnall.kimgisa.wear.MainActivity"
                        )
                    }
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

    /**
     * Browse one mDNS service type for up to [timeoutSeconds],
     * returning resolved IPv4 endpoints. A Wi-Fi multicast lock
     * is held while browsing so mDNS answers are not filtered.
     */
    private fun discover(
        context: Context,
        serviceType: String,
        timeoutSeconds: Long
    ): List<Endpoint> {
        val nsd = context.getSystemService(Context.NSD_SERVICE) as NsdManager
        val wifi = context.applicationContext
            .getSystemService(Context.WIFI_SERVICE) as WifiManager
        val lock = wifi.createMulticastLock("livebridge-adb-discovery")
        lock.setReferenceCounted(false)
        val found = ConcurrentHashMap.newKeySet<Endpoint>()
        val firstFound = CountDownLatch(1)
        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(regType: String) {}
            override fun onDiscoveryStopped(serviceType: String) {}
            override fun onStartDiscoveryFailed(
                serviceType: String,
                errorCode: Int
            ) {
                firstFound.countDown()
            }
            override fun onStopDiscoveryFailed(
                serviceType: String,
                errorCode: Int
            ) {}
            override fun onServiceLost(serviceInfo: NsdServiceInfo) {}
            override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                nsd.resolveService(
                    serviceInfo,
                    object : NsdManager.ResolveListener {
                        override fun onResolveFailed(
                            info: NsdServiceInfo,
                            errorCode: Int
                        ) {}
                        override fun onServiceResolved(info: NsdServiceInfo) {
                            val host = info.host?.hostAddress ?: return
                            if (info.port > 0) {
                                found.add(Endpoint(host, info.port))
                                firstFound.countDown()
                            }
                        }
                    }
                )
            }
        }
        return try {
            runCatching { lock.acquire() }
            nsd.discoverServices(
                serviceType,
                NsdManager.PROTOCOL_DNS_SD,
                listener
            )
            // Wait for the first answer, then a short grace period
            // so a second watch on the network can also appear.
            if (firstFound.await(timeoutSeconds, TimeUnit.SECONDS)) {
                Thread.sleep(800)
            }
            found.toList()
        } catch (e: Exception) {
            found.toList()
        } finally {
            runCatching { nsd.stopServiceDiscovery(listener) }
            runCatching { if (lock.isHeld) lock.release() }
        }
    }

    private fun extractEmbeddedApk(context: Context): File {
        val out = File(context.cacheDir, "wear-companion.apk")
        context.assets.open("wear/companion.apk").use { input ->
            out.outputStream().use { input.copyTo(it) }
        }
        return out
    }

    private fun shell(manager: AdbManager, command: String): String {
        val stream = manager.openStream("exec:$command")
        return stream.openInputStream().bufferedReader().readText()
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
