package studio.seeapps.home

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.Typeface
import android.icu.text.MeasureFormat
import android.icu.util.Measure
import android.icu.util.MeasureUnit
import android.os.Build
import android.text.TextPaint
import android.text.TextUtils
import android.view.View
import java.text.NumberFormat
import java.util.Currency
import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min

internal object LiveText {

    private fun digits(v: Double, coin: Boolean) = when {
        v >= 1000 -> 0
        coin && v >= 1 -> 2
        v >= 100 -> 2
        v >= 10 -> 3
        v >= 1 -> 4
        v > 0 -> (3 - floor(log10(v)).toInt()).coerceIn(4, 10)
        else -> 2
    }

    fun money(v: Double, currency: String, coin: Boolean): String = NumberFormat.getCurrencyInstance().run {
        runCatching { this.currency = Currency.getInstance(currency) }
        maximumFractionDigits = digits(v, coin)
        minimumFractionDigits = maximumFractionDigits
        format(v)
    }

    fun number(v: Double): String = NumberFormat.getInstance().run {
        maximumFractionDigits = digits(v, false)
        minimumFractionDigits = maximumFractionDigits
        format(v)
    }

    fun percent(v: Double): String = NumberFormat.getPercentInstance().run {
        maximumFractionDigits = if (abs(v) >= 10) 1 else 2
        minimumFractionDigits = maximumFractionDigits
        format(abs(v) / 100)
    }

    fun price(q: Quote): String = money(q.price, q.currency, q.unit == null).let {
        if (q.unit == null || q.metal) it else "${one(q.unit)} = $it"
    }

    private fun one(currency: String): String = NumberFormat.getCurrencyInstance().run {
        this.currency = Currency.getInstance(currency)
        maximumFractionDigits = 0
        format(1)
    }

    fun name(q: Quote): String = if (q.unit == null) LiveFormats.COINS.firstOrNull { it.first == q.id }?.third ?: q.code else currencyName(q.id)

    fun currencyName(code: String): String = runCatching { Currency.getInstance(code).getDisplayName(Locale.getDefault()) }.getOrDefault(code)
        .replaceFirstChar { it.titlecase(Locale.getDefault()) }

    fun period(coins: Boolean): String = measure(if (coins) 24 else 30, if (coins) MeasureUnit.HOUR else MeasureUnit.DAY)

    fun ounce(): String = measure(1, MeasureUnit.OUNCE_TROY)

    private fun measure(n: Int, unit: MeasureUnit) = MeasureFormat.getInstance(Locale.getDefault(), MeasureFormat.FormatWidth.WIDE).format(Measure(n, unit))

    fun spoken(q: Quote) = "${name(q)}, ${price(q)}" + (q.change?.let { ", " + (if (it < 0) "−" else "+") + percent(it) } ?: "")
}

internal class LiveInk {
    var main = Color.WHITE
        private set
    var soft = Color.WHITE
        private set
    var up = UP_NIGHT
        private set
    var down = DOWN_NIGHT
        private set

    fun set(tone: Float, focus: Float) {
        main = mix(mix(Ui.ink(), Color.WHITE, tone), Ui.INK, focus)
        soft = mix(mix(Ui.ink(0.62f), Ui.white(0.74f), tone), Color.argb(158, 10, 10, 10), focus)
        up = mix(mix(if (Ui.isDay) UP_DAY else UP_NIGHT, UP_NIGHT, tone), UP_DAY, focus)
        down = mix(mix(if (Ui.isDay) DOWN_DAY else DOWN_NIGHT, DOWN_NIGHT, tone), DOWN_DAY, focus)
    }

    fun trend(change: Double?) = if (change == null || abs(change) < 0.005) soft else if (change > 0) up else down

    private companion object {
        val UP_NIGHT = 0xFF3DDC84.toInt()
        val DOWN_NIGHT = 0xFFFF6B61.toInt()
        val UP_DAY = 0xFF15803D.toInt()
        val DOWN_DAY = 0xFFC62828.toInt()
    }
}

internal class LiveDraw {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val spark = Path()
    private var sparkOf: FloatArray? = null
    private var sparkW = 0f
    private var sparkH = 0f

    fun font(face: Typeface, size: Float) { text.typeface = face; text.textSize = Ui.pxf(size) }
    fun width(s: String) = text.measureText(s)

    fun text(canvas: Canvas, s: String, x: Float, cy: Float, color: Int, maxWidth: Float = Float.MAX_VALUE, align: Paint.Align = Paint.Align.LEFT) {
        text.color = color
        text.textAlign = align
        val shown = if (maxWidth == Float.MAX_VALUE || width(s) <= maxWidth) s else TextUtils.ellipsize(s, text, maxWidth, TextUtils.TruncateAt.END).toString()
        canvas.drawText(shown, x, cy + text.textSize * 0.356f, text)
    }

    fun curve(canvas: Canvas, points: FloatArray, x: Float, y: Float, w: Float, h: Float, color: Int, stroke: Float, fill: Boolean) {
        if (points.size < 2) return
        if (sparkOf !== points || sparkW != w || sparkH != h) {
            sparkOf = points
            sparkW = w
            sparkH = h
            var low = Float.MAX_VALUE
            var high = -Float.MAX_VALUE
            for (v in points) { low = min(low, v); high = max(high, v) }
            val span = high - low
            spark.reset()
            points.forEachIndexed { i, v ->
                val px = w * i / (points.size - 1)
                val py = if (span <= 0f) h / 2 else h * (1 - (v - low) / span)
                if (i == 0) spark.moveTo(px, py) else spark.lineTo(px, py)
            }
        }
        canvas.save()
        canvas.translate(x, y)
        if (fill) {
            path.set(spark)
            path.lineTo(w, h + stroke * 4)
            path.lineTo(0f, h + stroke * 4)
            path.close()
            p.style = Paint.Style.FILL
            p.color = Color.WHITE
            p.shader = LinearGradient(0f, 0f, 0f, h + stroke * 4, color and 0x00FFFFFF or 0x47000000, color and 0x00FFFFFF, Shader.TileMode.CLAMP)
            canvas.drawPath(path, p)
            p.shader = null
        }
        p.style = Paint.Style.STROKE
        p.strokeWidth = stroke
        p.strokeCap = Paint.Cap.ROUND
        p.strokeJoin = Paint.Join.ROUND
        p.color = color
        canvas.drawPath(spark, p)
        p.style = Paint.Style.FILL
        canvas.restore()
    }

    fun arrow(canvas: Canvas, up: Boolean, x: Float, cy: Float, size: Float, color: Int) {
        val h = size * 0.82f
        val base = if (up) cy + h / 2 else cy - h / 2
        val tip = if (up) cy - h / 2 else cy + h / 2
        path.reset()
        path.moveTo(x, base)
        path.lineTo(x + size, base)
        path.lineTo(x + size / 2, tip)
        path.close()
        p.style = Paint.Style.FILL
        p.color = color
        canvas.drawPath(path, p)
    }
}

internal class LiveCapsule(private val act: HomeActivity) : GlassView(act, 28f, role = Role.TABS) {
    private val prefs = Prefs.get(act)
    private val draw = LiveDraw()
    private val ink = LiveInk()
    private val icon = IconDrawable("live")
    private val focus = FocusFraction(this) {}
    private var items: List<Quote> = emptyList()
    private var index = 0
    private val shown get() = items.getOrNull(index)
    private var designWidth = 0f
    private var sizing: ValueAnimator? = null

    private var content = 1f
    private var turning: ValueAnimator? = null

    var selectedTab = false
        set(v) { if (field != v) { field = v; invalidate() } }
    var tone = 0f
        set(v) { if (field != v) { field = v; invalidate() } }
    val turns get() = isShown && items.size > 1

    init {
        isFocusable = true
        isClickable = true
        update()
    }

    fun update() {
        visibility = if (prefs.liveOnHome && prefs.liveCount > 0) View.VISIBLE else View.GONE
        val before = shown?.id
        items = (Live.freshCoins() + Live.freshRates()).take(8)
        index = max(0, items.indexOfFirst { it.id == before })
        settle()
    }

    fun next() {
        if (items.size < 2) return
        turning?.cancel()
        val to = (index + 1) % items.size
        val ms = Ui.ms(500)
        if (ms == 0L) { index = to; settle(); return }
        turning = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = ms
            var turned = false
            addUpdateListener {
                val t = it.animatedValue as Float
                if (t >= 0.3f && !turned) { turned = true; index = to % max(1, items.size); settle() }
                content = if (t < 0.3f) 1 - t / 0.3f else (t - 0.3f) / 0.7f
                invalidate()
            }
            start()
        }
    }

    private fun settle() {
        contentDescription = act.getString(R.string.live_title) + (shown?.let { ". " + LiveText.spoken(it) } ?: "")
        val wanted = 2 * PAD + (items.maxOfOrNull { layout(null, it, 0f, 0f) } ?: neutral(null, 0f, 0f))
        invalidate()
        if (wanted == designWidth) return
        sizing?.cancel()
        val ms = if (isLaidOut && isShown && designWidth > 0) Ui.ms(260) else 0
        if (ms == 0L) { designWidth = wanted; requestLayout(); return }
        sizing = ValueAnimator.ofFloat(designWidth, wanted).apply {
            duration = ms
            interpolator = Ui.ease
            addUpdateListener { designWidth = it.animatedValue as Float; requestLayout() }
            start()
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) = setMeasuredDimension(Ui.px(designWidth), Ui.px(HEIGHT))

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val f = focus.value
        val r = height / 2f
        val fill = mix(if (selectedTab) mix(Ui.ink(0.16f), Ui.white(0.22f), tone) else Color.TRANSPARENT, Color.WHITE, f)
        if (Color.alpha(fill) > 0) { white.color = fill; canvas.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), r, r, white) }
        ink.set(tone, f)
        val quote = shown
        val w = if (quote == null) neutral(null, 0f, 0f) else layout(null, quote, 0f, 0f)
        val x = (width / Ui.unit - w) / 2
        val layer = if (content < 1f) canvas.saveLayerAlpha(0f, 0f, width.toFloat(), height.toFloat(), (255 * content).toInt()) else -1
        if (quote == null) neutral(canvas, x, height / 2f) else layout(canvas, quote, x, height / 2f)
        if (layer >= 0) canvas.restoreToCount(layer)
    }

    private val white = Paint(Paint.ANTI_ALIAS_FLAG)

    private fun layout(canvas: Canvas?, q: Quote, x: Float, cy: Float): Float {
        var at = x
        fun words(s: String, face: Typeface, size: Float, color: Int) {
            draw.font(face, size)
            canvas?.let { draw.text(it, s, Ui.pxf(at), cy, color) }
            at += draw.width(s) / Ui.unit
        }
        words(if (q.metal) LiveText.name(q) else q.code, Ui.bold, 25f, ink.main); at += 14
        if (q.points.size > 1) {
            canvas?.let { draw.curve(it, q.points, Ui.pxf(at), cy - Ui.pxf(10), Ui.pxf(54), Ui.pxf(20), ink.trend(q.change), Ui.pxf(2.4f), fill = false) }
            at += 54 + 14
        }
        words(if (q.unit == null || q.metal) LiveText.price(q) else LiveText.number(q.price), Ui.semibold, 25f, ink.main)
        q.change?.let { change ->
            val color = ink.trend(change)
            at += 14
            canvas?.let { draw.arrow(it, change >= 0, Ui.pxf(at), cy, Ui.pxf(13), color) }
            at += 19
            words(LiveText.percent(change), Ui.semibold, 22f, color)
        }
        return at - x
    }

    private fun neutral(canvas: Canvas?, x: Float, cy: Float): Float {
        draw.font(Ui.semibold, 24f)
        val name = act.getString(R.string.live_title)
        canvas?.let {
            icon.color = ink.main
            val s = Ui.px(28)
            icon.setBounds(Ui.px(x), (cy - s / 2f).toInt(), Ui.px(x) + s, (cy - s / 2f).toInt() + s)
            icon.draw(it)
            draw.text(it, name, Ui.pxf(x + 40), cy, ink.main)
        }
        return 40 + draw.width(name) / Ui.unit
    }

    override fun onFocusChanged(gainFocus: Boolean, direction: Int, previouslyFocusedRect: Rect?) {
        super.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
        focus.to(if (gainFocus) 1f else 0f)
    }

    private companion object {
        const val HEIGHT = 56
        const val PAD = 22f
    }
}

internal class LiveCard(context: Context) : View(context), ThemeAware {
    companion object {
        const val W = 414
        const val H = 232
        private const val PAD = 28f
        private const val RADIUS = 38f
    }

    var quote: Quote? = null
        set(v) { field = v; describe(); invalidate() }

    private val draw = LiveDraw()
    private val ink = LiveInk()
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shape = Path()
    private val focus = FocusFraction(this) {}
    private val plus = IconDrawable("plus")

    init {
        isFocusable = true
        isClickable = true
        if (!Ui.light) {
            outlineProvider = squircleOutline { Ui.pxf(RADIUS) }
            if (Build.VERSION.SDK_INT >= 28) outlineSpotShadowColor = Ui.black(0.7f)
        }
    }

    private fun describe() {
        contentDescription = quote?.let(LiveText::spoken) ?: context.getString(R.string.live_choose)
    }

    override fun applyColors() = invalidate()

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) = setMeasuredDimension(Ui.px(W), Ui.px(H))

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        Squircle.into(shape, 0f, 0f, w.toFloat(), h.toFloat(), Ui.pxf(RADIUS))
    }

    override fun onDraw(canvas: Canvas) {
        val f = focus.value
        fill.color = mix(Ui.white(if (Ui.isDay) 0.4f else 0.09f), Color.WHITE, f)
        canvas.drawPath(shape, fill)
        ink.set(0f, f)
        quote?.let { drawQuote(canvas, it) } ?: drawMore(canvas)
    }

    private fun drawMore(canvas: Canvas) {
        plus.color = ink.main
        val s = Ui.px(44)
        plus.setBounds((width - s) / 2, Ui.px(62), (width + s) / 2, Ui.px(62) + s)
        plus.draw(canvas)
        draw.font(Ui.semibold, 26f)
        draw.text(canvas, context.getString(R.string.live_choose), width / 2f, Ui.pxf(152), ink.main, width - 2 * Ui.pxf(PAD), Paint.Align.CENTER)
    }

    private fun drawQuote(canvas: Canvas, q: Quote) {
        val left = Ui.pxf(PAD)
        val right = width - left
        var end = right
        q.change?.let { change ->
            val s = LiveText.percent(change)
            draw.font(Ui.semibold, 23f)
            draw.text(canvas, s, right, Ui.pxf(42), ink.trend(change), align = Paint.Align.RIGHT)
            end -= draw.width(s) + Ui.pxf(20)
            draw.arrow(canvas, change >= 0, end, Ui.pxf(42), Ui.pxf(14), ink.trend(change))
            end -= Ui.pxf(16)
        }
        draw.font(Ui.semibold, 26f)
        draw.text(canvas, if (q.metal) "${LiveText.name(q)} · ${LiveText.ounce()}" else LiveText.name(q), left, Ui.pxf(42), ink.soft, end - left)
        val price = LiveText.price(q)

        var size = 40f
        draw.font(Ui.bold, size)
        while (draw.width(price) > right - left && size > 26f) { size -= 2f; draw.font(Ui.bold, size) }
        draw.text(canvas, price, left, Ui.pxf(95), ink.main, right - left)
        draw.curve(canvas, q.points, left, Ui.pxf(140), right - left, Ui.pxf(56), ink.trend(q.change), Ui.pxf(3), fill = !Ui.light)
    }

    override fun onFocusChanged(gainFocus: Boolean, direction: Int, previouslyFocusedRect: Rect?) {
        super.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
        val scale = if (gainFocus) 1.05f else 1f
        animate().scaleX(scale).scaleY(scale).translationZ(if (gainFocus && !Ui.light) Ui.pxf(24) else 0f)
            .setInterpolator(Ui.ease).setDuration(Ui.ms(240)).start()
        focus.to(if (gainFocus) 1f else 0f)
    }
}
