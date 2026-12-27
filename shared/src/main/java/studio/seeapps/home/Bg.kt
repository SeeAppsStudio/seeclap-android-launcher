package studio.seeapps.home

import android.os.Handler
import android.os.Looper
import java.util.concurrent.Executors

object Bg {
    private val pool = Executors.newFixedThreadPool(2) { r ->
        Thread(r, "home-bg").apply { priority = Thread.NORM_PRIORITY - 1; isDaemon = true }
    }

    private val slowPool = Executors.newCachedThreadPool { r ->
        Thread(r, "home-slow").apply { priority = Thread.NORM_PRIORITY - 1; isDaemon = true }
    }
    val main = Handler(Looper.getMainLooper())
    fun run(task: () -> Unit) = pool.execute { runCatching(task) }
    fun <T> load(task: () -> T, done: (T) -> Unit) = pool.execute {
        val value = runCatching(task).getOrNull() ?: return@execute
        main.post { done(value) }
    }

    fun slow(task: () -> Unit) = slowPool.execute { runCatching(task) }
}
