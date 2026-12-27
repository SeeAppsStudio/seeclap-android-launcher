package studio.seeapps.home

import android.animation.ValueAnimator
import android.text.format.DateUtils
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import kotlin.math.max

internal class LivePage(private val act: HomeActivity) : FrameLayout(act), Page {
    override val view: View get() = this
    private val prefs = Prefs.get(act)
    private val content = FrameLayout(act)
    private val rows = ArrayList<List<LiveCard>>()
    private val cards get() = rows.flatten()

    private var shape = ""
    private val updated = act.themeLabel(24, Ui.medium, 0.6f).apply { gravity = Gravity.END }
    private val credits = act.themeLabel(22, Ui.medium, 0.5f, lines = 4).apply { setLineSpacing(Ui.pxf(6), 1f) }
    private val waiting = act.themeLabel(28, Ui.medium, 0.7f, lines = 3).apply { setLineSpacing(Ui.pxf(8), 1f) }
    private val tops = HashMap<LiveCard, Int>()
    private var last: String? = null
    private var scroll = 0f
    private var slide: ValueAnimator? = null

    private class Section(val title: String, val items: List<Quote?>, val period: String? = null, val note: String? = null)

    init {
        clipChildren = false
        content.clipChildren = false
        addView(content, LayoutParams(-1, -1))
        fill()
    }

    private fun s(id: Int) = act.getString(id)

    private fun sections(): List<Section> {
        val out = ArrayList<Section>()
        fun add(title: Int, items: List<Quote>, period: String) { if (items.isNotEmpty()) out += Section(s(title), items, period) }
        fun silent(title: Int) { out += Section(s(title), emptyList(), note = s(R.string.live_silent)) }
        if (Live.coinsSilent) silent(R.string.live_coins)
        add(R.string.live_coins, Live.coins, LiveText.period(coins = true))
        if (Live.ratesSilent) silent(R.string.live_rates)
        add(R.string.live_rates, Live.rates, LiveText.period(coins = false))

        val end = if (out.lastOrNull()?.note == null) out.removeLastOrNull() else null
        out += Section(end?.title.orEmpty(), end?.items.orEmpty() + null, end?.period)
        return out
    }

    fun fill() {
        val sections = sections()
        val key = sections.joinToString("|") { sec -> sec.title + sec.note + sec.items.joinToString { it?.id ?: "+" } }
        if (key == shape) sections.flatMap { it.items }.zip(cards).forEach { (quote, card) -> card.quote = quote }
        else build(sections, key)
        val at = max(Live.coinsAt, Live.ratesAt)
        updated.text = if (at == 0L) "" else act.getString(R.string.live_updated,
            DateUtils.formatDateTime(act, at, DateUtils.FORMAT_SHOW_TIME or if (DateUtils.isToday(at)) 0 else DateUtils.FORMAT_SHOW_DATE))
        credits.text = creditLines(act).joinToString(" · ")
    }

    private fun build(sections: List<Section>, key: String) {
        shape = key
        val hadFocus = hasFocus()
        val focused = (findFocus() as? LiveCard)?.quote?.id
        if (hadFocus) act.holdFocus()
        content.removeAllViews()
        rows.clear()
        tops.clear()
        content.place(act.themeLabel(64, Ui.bold, spacing = -0.03f).apply { text = s(R.string.live_title) }, X0, Ui.TITLE_TOP)

        content.place(updated, 1130, Ui.TITLE_TOP + 41, 700, -2)
        var y = 282
        if (sections.all { it.note == null && it.items.all { item -> item == null } }) {
            waiting.text = s(if (prefs.liveCount == 0) R.string.live_empty else R.string.live_waiting)
            content.place(waiting, X0, y, 1200, -2)
            y += 96
        }
        for (section in sections) {
            if (section.title.isNotEmpty()) {
                content.place(LinearLayout(act).apply {
                    addView(act.themeLabel(30, Ui.semibold, 0.85f).apply { text = section.title })
                    (section.note ?: section.period)?.let {
                        addView(act.themeLabel(30, Ui.medium, if (section.note == null) 0.45f else 0.65f).apply { text = it; setPadding(Ui.px(16), 0, 0, 0) })
                    }
                }, X0, y)
                y += 54
            }
            section.items.chunked(COLUMNS).forEach { line ->
                rows += line.mapIndexed { i, quote ->
                    LiveCard(act).also { card ->
                        card.quote = quote
                        card.setOnClickListener { open(card.quote) }
                        card.setOnFocusChangeListener { _, has -> if (has) onFocus(card) }
                        content.place(card, X0 + i * (LiveCard.W + GAP), y, LiveCard.W, LiveCard.H)
                        tops[card] = y
                    }
                }
                y += LiveCard.H + GAP
            }
            y += 24
        }
        content.place(credits, X0, y + 10, 1740, -2)
        content.layoutParams = (content.layoutParams as LayoutParams).apply { height = Ui.px(y + 220) }
        if (hadFocus) (cards.firstOrNull { it.quote != null && it.quote?.id == focused } ?: cards.first()).requestFocus()
    }

    private fun onFocus(card: LiveCard) {
        last = card.quote?.id
        val top = tops[card] ?: return
        var to = scroll
        if (rows.first().contains(card)) to = 0f
        else {
            val room = if (rows.last().contains(card)) 170 else 70
            if (top + LiveCard.H + room - to > 1080) to = (top + LiveCard.H + room - 1080).toFloat()
            if (top - to < 130) to = max(0f, (top - 130).toFloat())
        }
        if (to != scroll) {
            scroll = to
            slide?.cancel()
            slide = ValueAnimator.ofFloat(content.translationY, -Ui.pxf(to)).apply {
                duration = Ui.ms(380)
                interpolator = Ui.ease
                addUpdateListener { content.translationY = it.animatedValue as Float }
                start()
            }
        }
        act.top.fade(scroll == 0f)
    }

    private fun open(quote: Quote?) = if (quote == null) act.openLiveSettings() else quoteSheet(quote).show()

    private fun choose(sheet: Sheet) = sheet.row("favorites", s(R.string.live_choose), chevron = true) { sheet.close(); act.openLiveSettings() }

    private fun quoteSheet(q: Quote): Sheet {
        val low = q.points.minOrNull()
        val high = q.points.maxOrNull()

        val range = if (q.unit == null || low == null || high == null) null
        else act.getString(R.string.live_range, LiveText.money(low.toDouble(), q.currency, false), LiveText.money(high.toDouble(), q.currency, false))
        val sheet = Sheet(act, "${LiveText.name(q)} · ${LiveText.price(q)}",
            range ?: q.change?.let { act.getString(R.string.live_day, (if (it < 0) "−" else "+") + LiveText.percent(it)) })

        choose(sheet)
        sheet.row("minus", s(R.string.live_unfollow)) {
            sheet.close()
            if (q.unit == null) prefs.liveCoins = prefs.liveCoins - q.id else prefs.liveRates = prefs.liveRates - q.id
            act.onLiveChoice()
        }
        return sheet
    }

    override fun entry(): View? = cards.firstOrNull { it.quote != null && it.quote?.id == last } ?: cards.firstOrNull()

    override fun route(focused: View, direction: Int): View? {
        val r = rows.indexOfFirst { focused in it }
        if (r < 0) return null
        val i = rows[r].indexOf(focused)
        return when (direction) {
            View.FOCUS_LEFT -> rows[r].getOrNull(i - 1) ?: focused
            View.FOCUS_RIGHT -> rows[r].getOrNull(i + 1) ?: focused
            View.FOCUS_UP -> rows.getOrNull(r - 1)?.let { it.getOrNull(i) ?: it.last() } ?: act.top.tab(HomeActivity.LIVE)
            View.FOCUS_DOWN -> rows.getOrNull(r + 1)?.let { it.getOrNull(i) ?: it.last() } ?: focused
            else -> null
        }
    }

    override fun back(): Boolean {
        if (scroll == 0f) return false
        cards.firstOrNull()?.requestFocus()
        return true
    }

    override fun onShown() {
        act.back.animateTo(blur = 1f, dim = Backdrop.PAGE_DIM, bottom = 0f, left = 0f)

        slide?.cancel()
        if (scroll != 0f) last = null
        scroll = 0f
        content.translationY = 0f
        act.top.fade(true)
        fill()
    }

    companion object {
        private const val X0 = 90
        private const val COLUMNS = 4
        private const val GAP = 28

        fun creditLines(act: HomeActivity): List<String> {
            val p = Prefs.get(act)
            return listOfNotNull(
                act.getString(R.string.live_credit_coins).takeIf { p.liveCoins.isNotEmpty() },
                act.getString(R.string.live_credit_rates).takeIf { p.liveRates.isNotEmpty() },
            )
        }
    }
}
