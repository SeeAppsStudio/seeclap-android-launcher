package studio.seeapps.home

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout

internal class Notice(val title: String, val text: String? = null, val change: Double? = null) {
    private val at = SystemClock.elapsedRealtime()

    val stale get() = change != null && SystemClock.elapsedRealtime() - at > 60_000L

    companion object {
        fun of(context: Context, q: Quote): Notice {
            val change = q.change ?: 0.0
            return Notice(LiveText.name(q), context.getString(R.string.live_day, (if (change < 0) "−" else "+") + LiveText.percent(change)) + " · " + LiveText.price(q), change = change)
        }
    }
}

private class NoticeView(context: Context, notice: Notice) : GlassView(context, 56f) {
    init {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = Ui.px(112)
            setPadding(Ui.px(20), Ui.px(14), Ui.px(44), Ui.px(14))
        }
        val column = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val long = notice.text == null
        column.addView(context.label(if (long) 26 else 29, if (long) Ui.medium else Ui.semibold, Ui.ink(), -0.005f, if (long) 4 else 1).apply {
            text = notice.title
            maxWidth = Ui.px(620)
            if (long) setLineSpacing(Ui.pxf(4), 1f)
        }, LinearLayout.LayoutParams(-2, -2))
        notice.text?.let { t ->
            column.addView(context.label(24, Ui.medium, Ui.ink(0.72f), lines = 2).apply { text = t; maxWidth = Ui.px(620) },
                LinearLayout.LayoutParams(-2, -2).apply { topMargin = Ui.px(7) })
        }
        row.addView(Badge(context, notice.change), LinearLayout.LayoutParams(Ui.px(72), Ui.px(72)))
        row.addView(column, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = Ui.px(20) })
        addView(row)
        contentDescription = listOfNotNull(notice.title, notice.text).joinToString(". ")

        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
    }

    private class Badge(context: Context, private val change: Double?) : View(context) {
        private val draw = LiveDraw()
        private val ink = LiveInk().apply { set(0f, 0f) }
        private val disc = Paint(Paint.ANTI_ALIAS_FLAG)
        private val icon = IconDrawable("info")

        override fun onDraw(canvas: Canvas) {
            val cx = width / 2f
            val cy = height / 2f
            val color = change?.let { ink.trend(it) } ?: ink.main
            disc.color = color
            disc.alpha = 36
            canvas.drawCircle(cx, cy, cx, disc)
            if (change != null) {
                val s = width * 0.34f
                draw.arrow(canvas, change >= 0, cx - s / 2, cy, s, color)
            } else {
                val r = (width * 0.24f).toInt()
                icon.color = color
                icon.setBounds(cx.toInt() - r, cy.toInt() - r, cx.toInt() + r, cy.toInt() + r)
                icon.draw(canvas)
            }
        }
    }
}

internal class Notices(
    private val context: Context,
    private val attach: (View) -> Unit,
    private val detach: (View) -> Unit,
    private val onVisible: (Boolean) -> Unit = {},
) {
    private val queue = ArrayDeque<Notice>()
    private var showing: View? = null
    private val end = Runnable { leave() }

    var active = true
        set(v) {
            field = v
            if (v) next() else drop()
        }

    fun show(notice: Notice) {

        queue.removeAll { it.title == notice.title && it.text == notice.text }
        queue += notice
        while (queue.size > 4) queue.removeFirst()
        next()
    }

    private fun next() {
        if (!active || showing != null) return
        queue.removeAll { it.stale }
        val notice = queue.removeFirstOrNull() ?: return onVisible(false)
        val view = NoticeView(context, notice)

        val stage = FrameLayout(context).apply {
            clipChildren = false
            clipToPadding = false
            setPadding(Ui.px(50), Ui.px(52), Ui.px(50), Ui.px(60))
            addView(view, FrameLayout.LayoutParams(-2, -2))
        }

        stage.setOnTouchListener { _, _ -> leave(); true }
        if (runCatching { attach(stage) }.isFailure) return
        showing = stage
        onVisible(true)
        view.alpha = 0f
        view.translationY = -Ui.pxf(70)
        view.scaleX = 0.94f
        view.scaleY = 0.94f
        val length = notice.title.length + (notice.text?.length ?: 0)

        view.postOnAnimation {
            view.postOnAnimation {
                if (showing === stage) {
                    view.glide(alpha = 1f, ty = 0f, scale = 1f, duration = 460)
                    Bg.main.postDelayed(end, (3500L + 45L * length).coerceIn(4500L, 9000L))
                }
            }
        }
    }

    private fun leave() {
        val stage = showing as? ViewGroup ?: return
        stage.getChildAt(0).glide(alpha = 0f, ty = -50f, scale = 0.96f, duration = 260) {
            if (showing === stage) { drop(); next() }
        }
    }

    private fun drop() {
        Bg.main.removeCallbacks(end)
        val stage = showing ?: return
        showing = null
        runCatching { detach(stage) }
        if (queue.isEmpty()) onVisible(false)
    }
}
