package studio.seeapps.home

import android.annotation.SuppressLint
import android.app.ActivityManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper

class HomeWatchService : Service() {
    private val handler = Handler(Looper.getMainLooper())

    private var homeButton = true
    private var watch: LiveWatch? = null

    private val open = Runnable { bringHome() }

    private val again = Runnable { if (!homeInFront()) bringHome() }

    private val homeKey = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {

            if (!homeButton || intent.getStringExtra("reason") != "homekey") return
            handler.removeCallbacks(open)
            handler.removeCallbacks(again)
            handler.post(open)
            handler.postDelayed(again, HomeWatch.RETRY_MS)
        }
    }

    private fun bringHome() {
        if (!HomeWatch.allowed(this)) {
            stopSelf()
            return
        }

        runCatching {
            startActivity(Intent(this, HomeActivity::class.java).addCategory(Intent.CATEGORY_HOME)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED or Intent.FLAG_ACTIVITY_NO_ANIMATION))
        }
    }

    private fun homeInFront(): Boolean = runCatching {
        getSystemService(ActivityManager::class.java)?.runningAppProcesses?.any {
            it.processName == packageName && it.importance == ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND
        } == true
    }.getOrDefault(false)

    @SuppressLint("UnspecifiedRegisterReceiverFlag")
    override fun onCreate() {
        super.onCreate()
        foreground()
        val filter = IntentFilter(Intent.ACTION_CLOSE_SYSTEM_DIALOGS)

        if (Build.VERSION.SDK_INT >= 33) registerReceiver(homeKey, filter, Context.RECEIVER_NOT_EXPORTED)
        else registerReceiver(homeKey, filter)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val (home, alerts) = HomeWatch.read(this, intent)
        homeButton = home
        foreground()

        if (watch?.config != alerts) {
            watch?.stop()
            watch = alerts?.let { LiveWatch(this, it) }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(homeKey) }
        watch?.stop()
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun foreground() {
        val title = getString(if (homeButton) R.string.home_button else R.string.live_title)
        val builder = if (Build.VERSION.SDK_INT >= 26) {
            getSystemService(NotificationManager::class.java)
                ?.createNotificationChannel(NotificationChannel(CHANNEL, title, NotificationManager.IMPORTANCE_MIN))
            Notification.Builder(this, CHANNEL)
        } else {
            @Suppress("DEPRECATION") Notification.Builder(this).setPriority(Notification.PRIORITY_MIN)
        }
        val notification = builder.setSmallIcon(R.mipmap.ic_launcher).setContentTitle(title).setOngoing(true).build()
        if (Build.VERSION.SDK_INT >= 34) startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(NOTIFICATION_ID, notification)
    }

    private companion object {
        const val CHANNEL = "home_button"
        const val NOTIFICATION_ID = 1
    }
}

class HomeWatchStarter : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED || intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) HomeWatch.sync(context)
    }
}
