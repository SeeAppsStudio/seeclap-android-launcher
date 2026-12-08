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

    fun sync(context: Context) {
        if (!available) return
        val intent = Intent().setClassName(context, SERVICE)
        runCatching {
            if (wanted(context)) {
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
