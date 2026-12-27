package studio.seeapps.home

import android.content.Context
import android.graphics.PixelFormat
import android.os.Build
import android.os.PowerManager
import android.view.Gravity
import android.view.WindowManager

internal class LiveWatch(private val service: Context, val config: HomeWatch.Alerts) {
    private val windows = service.getSystemService(WindowManager::class.java)
    private val power = service.getSystemService(PowerManager::class.java)
    private val moves = SeenMoves(service, "watch")
    private val notices = Notices(service, attach = { windows.addView(it, params()) }, detach = { windows.removeViewImmediate(it) })
    private var stopped = false
    private val tick = Runnable { read() }

    init {

        Ui.init(service, night = true)
        Bg.main.post(tick)
    }

    fun stop() {
        stopped = true
        Bg.main.removeCallbacks(tick)
        notices.active = false
    }

    private fun params() = WindowManager.LayoutParams(
        WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
        if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE,

        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
        PixelFormat.TRANSLUCENT,
    ).apply { gravity = Gravity.TOP or Gravity.END }

    private fun read() {
        if (stopped) return
        if (power?.isInteractive == false) { Bg.main.postDelayed(tick, 60_000L); return }
        Bg.slow {
            val quotes = runCatching {
                LiveSource.read(LiveSource.prices(config.coins, config.currency), known = false)?.let { LiveFormats.coins(it, config.coins, config.currency) }
            }.getOrNull().orEmpty()
            Bg.main.post { if (!stopped) tell(quotes) }
        }
    }

    private fun tell(quotes: List<Quote>) {
        val now = System.currentTimeMillis()
        LiveAlerts.moved(quotes).filter { moves.first(it, now) }.take(3).forEach { notices.show(Notice.of(service, it)) }
        Bg.main.postDelayed(tick, 10 * 60_000L)
    }
}
