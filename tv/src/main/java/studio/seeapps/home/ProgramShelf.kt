package studio.seeapps.home

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.graphics.text.LineBreaker
import android.os.Build
import android.text.Layout
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import kotlin.math.roundToInt

internal fun shelfScroll(scroll: Int, left: Int, right: Int, margin: Int, viewport: Int): Int =
    scroll.coerceIn((right + margin - viewport).coerceAtLeast(0), (left - margin).coerceAtLeast(0))

internal fun shelfCardWidth(height: Int, aspect: Float): Int =
    (height * aspect.coerceIn(0.5f, 2.4f)).roundToInt()

internal fun shelfArtHeight(aspect: Float): Int = if (aspect > 1.2f) 376 else 446

internal fun shelfLogoSide(width: Int, height: Int): Int = (maxOf(width, height) * 1.30f).roundToInt().coerceAtLeast(1)

internal fun shelfLogoPlate(logo: Bitmap): Bitmap {
    val side = shelfLogoSide(logo.width, logo.height)
    val plate = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
    Canvas(plate).drawBitmap(logo, (side - logo.width) / 2f, (side - logo.height) / 2f, Paint(Paint.FILTER_BITMAP_FLAG))
    return plate
}

private val languagePrefix = Regex("""^\|[A-Z]{2,3}\|\s*""")
private val releaseTags = Regex("""(?i)(?:\s+(?:4K|UHD|FHD|HD|HDR10\+?|HDR|1080p|2160p|MULTI|VOSTFR|VF))+$""")
private val datedEdition = Regex("""\s+\((.+?)\)\s+(?:19|20)\d{2}$""")

internal fun shelfCoverTitle(title: String): String {
    val name = title.trim().replaceFirst(languagePrefix, "").replace(releaseTags, "").trim()
    return name.replace(datedEdition, "").ifBlank { title }
}

internal class ProgramShelf(
    private val act: HomeActivity,
    private val openProgram: (String, Program) -> Unit,
    private val returnToFavorite: () -> Unit,
) : FrameLayout(act) {
    companion object {

        const val TOP = 128

        private const val MARGIN = 90

        private const val GAP = 53
        private const val CARD_TOP = 197 - TOP

        private const val RADIUS = 44f

        private const val FOCUS_MARGIN = 28
        private const val FOCUS_SCALE = 1.06f

        const val HEIGHT = CARD_TOP + 446 + 102
    }

    private var owner = ""
    private var programs: List<Program> = emptyList()
    private val cards = ArrayList<Card>()
    private val headings = LinkedHashMap<Int, TextView>()
    private var selected = 0
    private var loading = false

    init {
        visibility = INVISIBLE
        isFocusable = false
        clipChildren = false
        clipToPadding = false
    }

    fun entry(): View? = if (visibility == VISIBLE) cards.getOrNull(selected) else null

    fun neighbor(focused: View, direction: Int): View? = when (direction) {
        FOCUS_LEFT -> cards.getOrNull(selected - 1) ?: focused
        FOCUS_RIGHT -> cards.getOrNull(selected + 1) ?: focused
        else -> null
    }

    fun display(pkg: String, items: List<Program>, shown: Boolean) {
        val changed = pkg != owner || programs != items
        val hadFocus = hasFocus()
        if (hadFocus && (items.isEmpty() || !shown)) returnToFavorite()
        if (changed) {
            val oldLink = programs.getOrNull(selected)?.link
            selected = if (pkg != owner || items.isEmpty()) 0 else
                items.indexOfFirst { it.link == oldLink }.takeIf { it >= 0 } ?: selected.coerceIn(items.indices)
            if (hasFocus()) act.holdFocus()
            owner = pkg
            programs = items
            removeAllViews()
            cards.clear()
            headings.clear()
            scrollTo(0, 0)
            items.forEachIndexed { index, program ->
                if (index == 0 || program.section != items[index - 1].section) {
                    val label = act.themeLabel(48, Ui.bold, 0.92f, -0.01f).apply {
                        text = program.section?.ifBlank { Apps.find(pkg)?.label.orEmpty() } ?: act.getString(R.string.resume_kind)
                    }
                    headings[index] = place(label, 0, 0)
                }
                val card = Card(program)
                cards += card
                place(card, 0, CARD_TOP - FOCUS_MARGIN, card.designWidth + 2 * FOCUS_MARGIN, HEIGHT - CARD_TOP + FOCUS_MARGIN)
                card.setOnClickListener { openProgram(pkg, program) }
                card.setOnFocusChangeListener { _, focused ->
                    card.highlight(focused)
                    if (focused) {
                        selected = index
                        reveal()
                    }
                }
            }
            arrangeCards()
        }
        visibility = if (shown && items.isNotEmpty()) VISIBLE else INVISIBLE
        if (visibility == VISIBLE) {
            if (hadFocus && changed) entry()?.requestFocus()
            reveal()
        }
    }

    private fun arrangeCards() {
        var x = MARGIN
        cards.forEachIndexed { i, card ->
            if (i > 0 && i in headings) x += GAP
            card.designLeft = x
            card.layoutParams = (card.layoutParams as LayoutParams).apply {
                leftMargin = Ui.px(x - FOCUS_MARGIN)
            }
            x += card.designWidth + GAP
        }
        val starts = headings.keys.toList()
        for ((group, first) in starts.withIndex()) {
            val heading = headings.getValue(first)
            val start = cards[first].designLeft

            val next = starts.getOrNull(group + 1)
            val end = if (next != null) cards[next].designLeft - GAP else
                maxOf(cards.last().let { it.designLeft + it.designWidth }, start + 1920 - 2 * MARGIN)
            heading.maxWidth = Ui.px(end - start)

            heading.translationX = Ui.pxf(start)
        }
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        if (visibility == VISIBLE) reveal()
    }

    private fun reveal() {
        val card = cards.getOrNull(selected) ?: return
        val left = Ui.px(card.designLeft)
        val widthPx = Ui.px(card.designWidth)
        val margin = Ui.px(MARGIN)
        if (width < widthPx + 2 * margin) return
        val end = cards.last().let { Ui.px(it.designLeft + it.designWidth) }
        val scroll = shelfScroll(scrollX, left, left + widthPx, margin, width)
        scrollTo(scroll.coerceAtMost((end + margin - width).coerceAtLeast(0)), 0)
        for ((first, label) in headings) {
            val anchor = Ui.px(cards[first].designLeft)
            val pinned = (scrollX + margin - anchor).coerceIn(0, (label.maxWidth - label.measuredWidth).coerceAtLeast(0))
            label.translationX = (anchor + pinned).toFloat()
        }
        loadNextThumbnail()
    }

    fun retryImages() {
        var any = false
        for (card in cards) if (card.failed) {
            card.failed = false
            card.pendingImage = true
            any = true
        }
        if (any) loadNextThumbnail()
    }

    private fun loadNextThumbnail() {
        if (loading || visibility != VISIBLE || width == 0) return
        val card = cards.firstOrNull {
            it.pendingImage && it.right > scrollX && it.left < scrollX + width
        } ?: return
        val url = card.program.image ?: return
        val pixels = Ui.px(maxOf(card.designHeight, card.designWidth))
        card.pendingImage = false
        loading = true
        Bg.run {
            val bmp = runCatching {

                Images.load(act.applicationContext, url, pixels, alpha = card.logo)?.let { if (card.logo) shelfLogoPlate(it) else it }
            }.getOrNull()
            Bg.main.post {
                loading = false
                if (card.parent === this) {
                    if (bmp != null) card.showImage(bmp) else card.failed = true
                }
                loadNextThumbnail()
            }
        }
    }

    private inner class Card(val program: Program) : FrameLayout(act) {
        var designLeft = 0
        private val aspect = program.artAspect ?: (16f / 9)
        val designHeight = shelfArtHeight(aspect)
        val designWidth = shelfCardWidth(designHeight, aspect)
        var pendingImage = program.image != null

        val logo = program.live && aspect == 1f

        var failed = false
        private val radius = RADIUS
        private val face = FrameLayout(act).apply {
            outlineProvider = squircleOutline { Ui.pxf(radius) }
        }
        private val coverTitle = act.themeLabel(28, Ui.regular, 0.62f, -0.01f, lines = 5).apply {
            text = shelfCoverTitle(program.title)
            gravity = Gravity.CENTER
            if (Build.VERSION.SDK_INT >= 29) breakStrategy = LineBreaker.BREAK_STRATEGY_BALANCED
            hyphenationFrequency = Layout.HYPHENATION_FREQUENCY_NONE
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
            if (Build.VERSION.SDK_INT >= 26) setAutoSizeTextTypeUniformWithConfiguration(
                Ui.px(20), Ui.px(30), maxOf(1, Ui.px(2)), TypedValue.COMPLEX_UNIT_PX)
        }
        private val glass = GlassView(act, radius, elevated = false, continuous = true).apply {
            val inset = Ui.px(18)
            addView(coverTitle, LayoutParams(-1, -1).apply { setMargins(inset, inset, inset, inset) })
        }
        private val image = TileView(act, designWidth, designHeight, radius).apply {
            isFocusable = false
            isClickable = false
            elevation = 0f
            visibility = GONE
        }
        private val caption = act.themeLabel(27, Ui.medium, lines = 2).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            text = program.title
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
            visibility = INVISIBLE
        }
        init {
            isFocusable = true
            isClickable = true
            clipChildren = false
            clipToPadding = false
            descendantFocusability = FOCUS_BLOCK_DESCENDANTS
            contentDescription = program.title
            face.addView(glass, LayoutParams(-1, -1))
            face.addView(image, LayoutParams(-1, -1))
            if (program.progress > 0f) face.addView(PlaybackBar(program.progress, radius), LayoutParams(-1, -1))
            place(face, FOCUS_MARGIN, FOCUS_MARGIN, designWidth, designHeight)
            place(caption, FOCUS_MARGIN, FOCUS_MARGIN + designHeight + 26, designWidth, Ui.WRAP)
        }

        fun showImage(bitmap: Bitmap) {
            image.bitmap = bitmap
            image.visibility = VISIBLE

            if (logo) coverTitle.visibility = INVISIBLE else glass.visibility = GONE
        }

        fun highlight(focused: Boolean) {
            translationZ = if (focused) Ui.pxf(1) else 0f
            face.elevation = if (focused && !Ui.light) Ui.pxf(10) else 0f
            face.glide(scale = if (focused) FOCUS_SCALE else 1f, duration = 160)
            caption.visibility = if (focused) VISIBLE else INVISIBLE
        }
    }

    private inner class PlaybackBar(private val progress: Float, private val radius: Float) : View(act) {
        private val shape = Path()
        private val shade = Paint(Paint.ANTI_ALIAS_FLAG)
        private val bar = Paint(Paint.ANTI_ALIAS_FLAG)

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            Squircle.into(shape, 0f, 0f, w.toFloat(), h.toFloat(), Ui.pxf(radius))
            shade.shader = LinearGradient(0f, h * 0.72f, 0f, h.toFloat(), Color.TRANSPARENT, Ui.black(0.4f), Shader.TileMode.CLAMP)
        }

        override fun onDraw(canvas: Canvas) {
            canvas.drawPath(shape, shade)
            val inset = Ui.pxf(38)
            val thick = Ui.pxf(10)
            val bottom = height - Ui.pxf(26)
            val top = bottom - thick
            val r = thick / 2
            val track = width - 2 * inset
            bar.color = Ui.white(0.5f)
            canvas.drawRoundRect(inset, top, inset + track, bottom, r, r, bar)
            bar.color = Color.WHITE
            canvas.drawRoundRect(inset, top, inset + maxOf(thick, track * progress.coerceIn(0f, 1f)), bottom, r, r, bar)
        }
    }
}
