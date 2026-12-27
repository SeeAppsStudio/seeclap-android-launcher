package studio.seeapps.home

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings

object HomeWatch {

    const val RETRY_MS = 350L

    private const val SERVICE = "studio.seeapps.home.HomeWatchService"

    val available get() = !BuildConfig.A11Y_GUARD

    fun allowed(context: Context) = Settings.canDrawOverlays(context)

    fun wanted(context: Context): Boolean {
        if (!available || !allowed(context) || !Prefs.get(context).guardOn) return false
        val home = HomeButton.defaultHome(context)
        return home != null && home != context.packageName && home != "android"
    }

    data class Alerts(val coins: List<String>, val currency: String)

    internal fun alerts(context: Context): Alerts? {
        val prefs = Prefs.get(context)
        if (!available || !allowed(context) || prefs.liveAlerts != Prefs.ALERTS_ALWAYS) return null
        return Alerts(prefs.liveCoins, prefs.liveCurrency).takeIf { it.coins.isNotEmpty() }
    }

    private const val EXTRA_HOME = "home"
    private const val EXTRA_COINS = "coins"
    private const val EXTRA_CURRENCY = "currency"

    internal fun read(context: Context, intent: Intent?): Pair<Boolean, Alerts?> {
        if (intent?.hasExtra(EXTRA_HOME) != true) return wanted(context) to alerts(context)
        val currency = intent.getStringExtra(EXTRA_CURRENCY)
        return intent.getBooleanExtra(EXTRA_HOME, true) to currency?.let {
            Alerts(intent.getStringArrayExtra(EXTRA_COINS).orEmpty().toList(), it)
        }
    }

    fun sync(context: Context) {
        if (!available) return
        val intent = Intent().setClassName(context, SERVICE)
        runCatching {
            val home = wanted(context)
            val alerts = alerts(context)
            intent.putExtra(EXTRA_HOME, home)
            alerts?.let {
                intent.putExtra(EXTRA_COINS, it.coins.toTypedArray()).putExtra(EXTRA_CURRENCY, it.currency)
            }
            if (home || alerts != null) {
                if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(intent) else context.startService(intent)
            } else {
                context.stopService(intent)
            }
        }
    }

    fun openPermission(context: Context): Boolean =
        HomeButton.systemPage(context, Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + context.packageName))) ||
            HomeButton.systemPage(context, Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION))
}
