package studio.seeapps.home

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Environment
import android.os.StatFs
import android.provider.Settings
import android.util.Base64
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.DataInputStream
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.math.BigInteger
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.interfaces.RSAPublicKey
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import javax.crypto.Cipher

object Cleaner {

    val TELEMETRY = listOf(
        "com.google.android.feedback",
        "com.android.tv.feedbackconsent",
        "com.google.android.tv.remotecontrol.logging",
        "com.google.android.apps.tv.netoscope",
        "com.google.android.federatedcompute",
        "com.google.android.ondevicepersonalization.services",
        "com.google.android.adservices.api",
        "com.google.android.ext.adservices.api",
        "com.android.printspooler",
    )

    private val PROTECTED = setOf(
        "android", "com.android.systemui", "com.android.settings", "com.android.tv.settings", "com.google.android.tv.settings",
        "com.android.vending", "com.google.android.gms", "com.google.android.gsf", "com.google.android.webview",
        "com.android.webview", "com.google.android.tungsten.setupwraith", "com.google.android.apps.mediashell",
        "com.android.packageinstaller", "com.google.android.packageinstaller", "com.android.providers.tv",
        "com.google.android.tvlauncher", HomeButton.GOOGLE_TV_HOME, "com.google.android.katniss",
        "com.google.android.tv.remote.service", "com.android.bluetooth", "com.google.android.inputmethod.latin",
        "com.google.android.leanback.ime", "com.android.tv.inputs", "com.google.android.apps.tv.launcherx.coreservices",
        SeeClap.PKG, SeeClap.PKG_AMAZON,
    )

    fun isProtected(context: Context, pkg: String) = pkg in PROTECTED || pkg == context.packageName ||
        pkg.startsWith("com.android.providers.") || pkg.startsWith("com.android.inputmethod")

    class Sized(val app: AppEntry, val bytes: Long)

    fun userApps(context: Context): List<Sized> {
        val pm = context.packageManager
        return Apps.all.filter { !it.system && !SeeClap.isSeeClap(it.pkg) }.map { app ->
            val ai = runCatching { pm.getApplicationInfo(app.pkg, 0) }.getOrNull()
            val bytes = ai?.let { info -> (listOf(info.sourceDir) + info.splitSourceDirs.orEmpty()).sumOf { File(it).length() } } ?: 0L
            Sized(app, bytes)
        }.sortedByDescending { it.bytes }
    }

    fun preinstalled(context: Context): List<AppEntry> =
        Apps.all.filter { it.system && !isProtected(context, it.pkg) }

    fun clearOwnCache(context: Context) {
        context.cacheDir.listFiles()?.forEach { it.deleteRecursively() }
        Banners.clear()
    }

    fun freeBytes(): Long = runCatching { StatFs(Environment.getDataDirectory().path).availableBytes }.getOrDefault(0L)

    class Plan(
        val caches: Boolean,
        val telemetry: Boolean,
        val faster: Boolean,
        val disable: List<String>,
    )

    class Result(val freedBytes: Long, val disabled: Int, val errors: Int)

    fun deepClean(context: Context, adb: LocalAdb, plan: Plan): Result {
        val prefs = Prefs.get(context)
        val before = freeBytes()
        var errors = 0
        var disabled = 0
        val done = prefs.disabledByUs.toMutableSet()
        val targets = (if (plan.telemetry) TELEMETRY else emptyList()) + plan.disable
        if (targets.isNotEmpty()) {
            val enabled = runCatching { adb.shell("pm list packages -e") }.getOrDefault("")
                .lineSequence().filter { it.startsWith("package:") }.map { it.removePrefix("package:").trim() }.toSet()
            if (enabled.isEmpty()) errors++
            for (pkg in targets.distinct()) {
                if (isProtected(context, pkg) || pkg !in enabled) continue
                val out = runCatching { adb.shell("pm disable-user --user 0 $pkg") }.getOrDefault("")
                if (out.trimEnd().endsWith(": disabled-user")) { disabled++; done += pkg } else errors++
            }
        }
        prefs.disabledByUs = done
        if (plan.caches && !commandSucceeded(adb, "pm trim-caches 999999999999")) errors++
        if (plan.faster) {
            for (key in listOf("window_animation_scale", "transition_animation_scale", "animator_duration_scale")) {
                if (!commandSucceeded(adb, "settings put global $key 0.5")) errors++
            }
        }
        return Result((freeBytes() - before).coerceAtLeast(0), disabled, errors)
    }

    private fun commandSucceeded(adb: LocalAdb, command: String) = runCatching {
        adb.shell("$command; echo status=$?").trimEnd().lineSequence().last() == "status=0"
    }.getOrDefault(false)

    fun openAccessibilitySettings(adb: LocalAdb): Boolean = BuildConfig.SITE && runCatching {
        adb.shell("am start -W -a ${Settings.ACTION_ACCESSIBILITY_SETTINGS}")
            .lineSequence().any { it.trim() == "Status: ok" }
    }.getOrDefault(false)

    fun restore(context: Context, adb: LocalAdb, pkgs: Collection<String>): Int {
        val prefs = Prefs.get(context)
        val left = prefs.disabledByUs.toMutableSet()
        var n = 0
        for (pkg in pkgs) {
            val out = runCatching { adb.shell("pm enable $pkg") }.getOrDefault("")
            if (out.contains("enabled")) { n++; left -= pkg }
        }
        prefs.disabledByUs = left
        return n
    }

    fun isUserApp(context: Context, pkg: String) = runCatching {
        (context.packageManager.getApplicationInfo(pkg, 0).flags and ApplicationInfo.FLAG_SYSTEM) == 0
    }.getOrDefault(false)

    fun label(context: Context, pkg: String): String = Apps.find(pkg)?.label ?: runCatching {
        val pm = context.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, PackageManager.MATCH_DISABLED_COMPONENTS)).toString()
    }.getOrDefault(pkg)
}
