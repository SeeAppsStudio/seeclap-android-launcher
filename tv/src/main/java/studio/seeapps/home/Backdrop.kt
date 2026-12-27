package studio.seeapps.home

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.util.LruCache
import android.view.View
import kotlin.math.max

class Layer(val key: String, val sharp: Bitmap, val blur: Bitmap) {
    val isAmbient = key.startsWith("wall:ambient:")
    val blurShader = BitmapShader(blur, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)

    val leftLight = lightness(0f, 0.3f, 0.45f, 0.68f)

    val meanLight = lightness(0f, 0f, 1f, 1f)

    val topLight = FloatArray(TOP_CELLS) { i -> lightness(i / TOP_CELLS.toFloat(), 0f, (i + 1f) / TOP_CELLS, 0.12f) }

    companion object { const val TOP_CELLS = 16 }

    private var rise: Bitmap? = null
    private var riseRow = 0
    private var riseKey = -1f

    fun riseFrom(from: Float, to: Float): Pair<Bitmap, Int> {
        rise?.let { if (riseKey == from) return it to riseRow }
        val w = blur.width
        val top = from.toInt().coerceIn(0, blur.height - 1)
        val rows = blur.height - top
        val px = IntArray(w * rows)
        blur.getPixels(px, 0, w, 0, top, w, rows)
        for (y in 0 until rows) {
            val f = ((top + y + 0.5f - from) / (to - from)).coerceIn(0f, 1f)
            val alpha = (255 * f * f * (3 - 2 * f)).toInt() shl 24
            for (x in y * w until (y + 1) * w) px[x] = alpha or (px[x] and 0xFFFFFF)
        }
        val band = Bitmap.createBitmap(px, w, rows, Bitmap.Config.ARGB_8888)
        rise = band
        riseRow = top
        riseKey = from
        return band to top
    }

    private fun lightness(l: Float, t: Float, r: Float, b: Float): Float {
        val x = (l * blur.width).toInt()
        val y = (t * blur.height).toInt()
        val w = max(1, (r * blur.width).toInt() - x)
        val h = max(1, (b * blur.height).toInt() - y)
        val px = IntArray(w * h)
        blur.getPixels(px, 0, w, x, y, w, h)
        var sum = 0L
        for (c in px) sum += 299 * Color.red(c) + 587 * Color.green(c) + 114 * Color.blue(c)
        return sum / (px.size * 255_000f)
    }
}

object Layers {
    private val cache = LruCache<String, Layer>(4)

    private val waiting = mutableMapOf<String, MutableList<(Layer?) -> Unit>>()

    private fun load(key: String, build: () -> Layer?, done: (Layer?) -> Unit) {
        cache.get(key)?.let { done(it); return }
        waiting[key]?.let { it.add(done); return }
        waiting[key] = mutableListOf(done)
        Bg.run {
            val layer = runCatching(build).getOrNull()
            Bg.main.post {
                if (layer != null) cache.put(key, layer)
                waiting.remove(key)?.forEach { it(layer) }
            }
        }
    }

    val ambientKey get() = "wall:ambient:${Appearance.ambientResource(Ui.isDay)}"

    fun ambient(context: Context, done: (Layer) -> Unit) {
        val key = ambientKey
        val resources = context.applicationContext.resources
        val resource = Appearance.ambientResource(Ui.isDay)
        load(key, {
            val soft = BitmapFactory.decodeResource(resources, resource)
            Layer(key, soft, soft)
        }) { layer -> if (layer != null) done(layer) }
    }

    fun image(context: Context, url: String, done: (Layer?) -> Unit) {
        val key = "img:$url"
        val app = context.applicationContext
        load(key, {
            Images.load(app, url, Images.maxWidth())?.let { sharp -> Layer(key, sharp, Blur.make(sharp)) }
        }, done)
    }
}

class Backdrop {
    companion object {

        const val APPS_DIM = 0.33f

        const val PAGE_DIM = 0.55f
        private const val PAGE_CREAM = 0.8f
    }

    var current: Layer? = null
        private set
    val showsProgram: Boolean get() = current?.key?.startsWith("img:") == true
    private var previous: Layer? = null
    private var t = 1f

    val ambientFraction: Float get() {
        val from = if (previous?.isAmbient == true) 1f - t else 0f
        return from + if (current?.isAmbient == true) t else 0f
    }

    var dim = 0f
        set(v) { if (field != v) { field = v; refresh() } }

    val creamVeil: Float get() = when {
        !Ui.isDay || dim <= APPS_DIM -> 0f
        dim <= PAGE_DIM -> (dim - APPS_DIM) / (PAGE_DIM - APPS_DIM) * PAGE_CREAM
        else -> PAGE_CREAM + (dim - PAGE_DIM) * 0.8f
    }

    val darkVeil: Float get() {
        if (dim <= 0f) return 0f
        val need = GlassView.shadeUnderWhite(blend { it.meanLight })
        val inApps = (dim / APPS_DIM).coerceAtMost(1f)
        return when {
            Ui.isDay -> need * inApps * onPicture
            dim <= APPS_DIM -> inApps * max(APPS_DIM, need)
            else -> max(dim, need)
        }
    }

    val onPicture: Float get() =
        if (Ui.isDay) (1f - ambientFraction) * (1f - (creamVeil / PAGE_CREAM).coerceAtMost(1f)) else 1f

    private inline fun blend(of: (Layer) -> Float): Float {
        val now = current?.let { of(it) } ?: 0f
        val before = previous?.let { of(it) } ?: return now
        return before + (now - before) * t
    }

    private val leftLight: Float get() = blend { it.leftLight }

    fun topLight(view: View): Float {
        val w = view.rootView.width
        if (w <= 0) return 0f
        view.getLocationInWindow(loc)
        val last = Layer.TOP_CELLS - 1
        val from = (loc[0] * Layer.TOP_CELLS / w).coerceIn(0, last)
        val to = ((loc[0] + view.width) * Layer.TOP_CELLS / w).coerceIn(from, last)
        return blend { layer ->
            var top = 0f
            for (i in from..to) top = max(top, layer.topLight[i])
            top
        }
    }

    var onTone: ((Float) -> Unit)? = null
    private var tone = -1f

    private var fader: ValueAnimator? = null
    private val watchers = LinkedHashSet<View>()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val m = Matrix()
    private val loc = IntArray(2)
    private val cover = RectF()

    fun watch(v: View) { watchers += v }
    fun unwatch(v: View) { watchers -= v }
    fun refresh() {
        watchers.forEach { it.invalidate() }
        val now = onPicture
        if (now != tone) { tone = now; onTone?.invoke(now) }
    }

    fun show(layer: Layer, fade: Boolean = true) {
        if (current?.key == layer.key) return
        fader?.cancel()
        previous = if (current == null || !fade) null else current
        current = layer
        val ms = Ui.ms(650)
        if (previous == null || ms == 0L) {
            t = 1f
            previous = null
            refresh()
            return
        }
        t = 0f
        fader = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = ms
            interpolator = Ui.decel
            addUpdateListener { t = it.animatedValue as Float; refresh() }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) { previous = null; t = 1f; refresh() }
            })
            start()
        }
    }

    fun drawSharp(canvas: Canvas, w: Int, h: Int, alpha: Float = 1f) {
        previous?.let { drawCover(canvas, it.sharp, w, h, alpha) }
        current?.let { drawCover(canvas, it.sharp, w, h, alpha * if (previous != null) t else 1f) }
    }

    fun drawBlurFull(canvas: Canvas, w: Int, h: Int, alpha: Float) {
        if (alpha <= 0f) return
        previous?.let { drawCover(canvas, it.blur, w, h, alpha) }
        current?.let { drawCover(canvas, it.blur, w, h, alpha * if (previous != null) t else 1f) }
    }

    fun drawBlurRise(canvas: Canvas, w: Int, h: Int, from: Float, to: Float, alpha: Float) {
        if (alpha <= 0f || to <= from) return
        val now = current ?: return

        if (now.isAmbient && previous?.isAmbient != false) return
        previous?.let { rise(canvas, it, w, h, from, to, alpha) }
        rise(canvas, now, w, h, from, to, alpha * if (previous != null) t else 1f)
    }

    private fun rise(canvas: Canvas, layer: Layer, w: Int, h: Int, from: Float, to: Float, alpha: Float) {
        if (alpha <= 0f) return
        val bmp = layer.blur
        val scale = max(w / bmp.width.toFloat(), h / bmp.height.toFloat())
        val left = (w - bmp.width * scale) / 2f
        val top = (h - bmp.height * scale) * 0.3f
        val (band, row) = layer.riseFrom((from - top) / scale, (to - top) / scale)
        paint.shader = null
        paint.alpha = (alpha * 255).toInt()
        cover.set(left, top + row * scale, left + bmp.width * scale, top + bmp.height * scale)
        canvas.drawBitmap(band, null, cover, paint)
    }

    var cornerShade = 0f
        set(v) { if (field != v) { field = v; refresh() } }
    private val corner = RadialGradient(0f, 0f, 1f,
        intArrayOf(Ui.black(0.8f), Ui.black(0.62f), Ui.black(0.3f), Ui.black(0f)),
        floatArrayOf(0f, 0.35f, 0.68f, 1f), Shader.TileMode.CLAMP)
    private val cornerPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    private fun cornerPaint(w: Float, h: Float, dx: Float, dy: Float): Paint {

        val need = 0.5f + 0.5f * ((leftLight - 0.12f) / 0.4f).coerceIn(0f, 1f)
        m.setScale(w * 0.72f, h * 0.86f)
        m.postTranslate(w * 0.05f - dx, h * 0.7f - dy)
        corner.setLocalMatrix(m)
        cornerPaint.shader = corner
        cornerPaint.alpha = (cornerShade * need * 255).toInt()
        return cornerPaint
    }

    fun drawCorner(canvas: Canvas, w: Int, h: Int) {
        if (cornerShade > 0f) canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), cornerPaint(w.toFloat(), h.toFloat(), 0f, 0f))
    }

    fun drawCornerBehind(canvas: Canvas, view: View, shape: Path) {
        if (cornerShade <= 0f) return
        view.getLocationInWindow(loc)
        canvas.drawPath(shape, cornerPaint(view.rootView.width.toFloat(), view.rootView.height.toFloat(), loc[0].toFloat(), loc[1].toFloat()))
    }

    private fun drawCover(canvas: Canvas, bmp: Bitmap, w: Int, h: Int, alpha: Float) {
        if (alpha <= 0f) return
        val scale = max(w / bmp.width.toFloat(), h / bmp.height.toFloat())
        val dw = bmp.width * scale
        val dh = bmp.height * scale

        val left = (w - dw) / 2f
        val top = (h - dh) * 0.3f
        paint.shader = null
        paint.alpha = (alpha * 255).toInt()
        cover.set(left, top, left + dw, top + dh)
        canvas.drawBitmap(bmp, null, cover, paint)
    }

    fun drawBehind(canvas: Canvas, view: View, shape: Path, light: Paint? = null, strength: Float = 1f) {
        val root = view.rootView ?: return
        view.getLocationInWindow(loc)
        val rw = root.width.toFloat()
        val rh = root.height.toFloat()
        if (rw <= 0f) return
        previous?.let { slice(canvas, it, rw, rh, shape, light ?: paint, if (light != null) strength * (1f - t) else 1f) }
        current?.let { slice(canvas, it, rw, rh, shape, light ?: paint, strength * if (previous != null) t else 1f) }
    }

    private fun slice(canvas: Canvas, layer: Layer, rw: Float, rh: Float, shape: Path, paint: Paint, alpha: Float) {
        if (alpha <= 0f) return
        val bmp = layer.blur
        val scale = max(rw / bmp.width, rh / bmp.height)
        val left = (rw - bmp.width * scale) / 2f
        val top = (rh - bmp.height * scale) * 0.3f
        m.setScale(scale, scale)
        m.postTranslate(left - loc[0], top - loc[1])
        layer.blurShader.setLocalMatrix(m)
        paint.shader = layer.blurShader
        paint.alpha = (alpha * 255).toInt()
        canvas.drawPath(shape, paint)
        paint.shader = null
    }
}

class BackdropView(context: Context, private val backdrop: Backdrop) : View(context), ThemeAware {

    var blurMix = 0f
        set(v) { field = v; invalidate() }
    var dim by backdrop::dim

    var bottomBlur = 1f
        set(v) { field = v; invalidate() }

    var leftShade by backdrop::cornerShade

    private var anim: ValueAnimator? = null

    private var blurFrom = 0f
    private var blurTo = 0f

    init { applyColors() }

    override fun applyColors() {
        setBackgroundColor(Ui.surface)
        backdrop.refresh()
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); backdrop.watch(this) }
    override fun onDetachedFromWindow() { backdrop.unwatch(this); super.onDetachedFromWindow() }

    fun bandAt(top: Int, height: Int) {
        blurFrom = Ui.pxf(top - 14)
        blurTo = Ui.pxf(top + height / 2)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val w = width
        val h = height
        if (blurMix < 1f) backdrop.drawSharp(canvas, w, h, 1f)
        backdrop.drawBlurFull(canvas, w, h, blurMix)
        val dark = backdrop.darkVeil
        if (dark > 0f) canvas.drawColor(Ui.black(dark))
        val cream = backdrop.creamVeil
        if (cream > 0f) canvas.drawColor(Ui.scrim(cream))
        if (blurMix < 1f) backdrop.drawBlurRise(canvas, w, h, blurFrom, blurTo, bottomBlur * (1f - blurMix))
        backdrop.drawCorner(canvas, w, h)
    }

    private val target = floatArrayOf(blurMix, dim, bottomBlur, leftShade)

    fun animateTo(blur: Float? = null, dim: Float? = null, bottom: Float? = null, left: Float? = null, duration: Long = 320) {
        blur?.let { target[0] = it }
        dim?.let { target[1] = it }
        bottom?.let { target[2] = it }
        left?.let { target[3] = it }
        val from = floatArrayOf(blurMix, this.dim, bottomBlur, leftShade)
        val to = target.copyOf()
        val ms = Ui.ms(duration)
        anim?.cancel()
        if (ms == 0L) {
            blurMix = to[0]; this.dim = to[1]; bottomBlur = to[2]; leftShade = to[3]
            return
        }
        anim = ValueAnimator.ofFloat(0f, 1f).apply {
            this.duration = ms
            interpolator = Ui.ease
            addUpdateListener {
                val f = it.animatedValue as Float
                blurMix = from[0] + (to[0] - from[0]) * f
                this@BackdropView.dim = from[1] + (to[1] - from[1]) * f
                bottomBlur = from[2] + (to[2] - from[2]) * f
                leftShade = from[3] + (to[3] - from[3]) * f
            }
            start()
        }
    }
}
