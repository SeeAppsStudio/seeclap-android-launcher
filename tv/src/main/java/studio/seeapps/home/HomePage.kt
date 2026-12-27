package studio.seeapps.home

import android.animation.ValueAnimator
import android.database.ContentObserver
import android.graphics.Bitmap
import android.graphics.Color
import android.icu.text.MeasureFormat
import android.icu.util.Measure
import android.icu.util.MeasureUnit
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

internal fun seeClapRowCards(programs: List<Program>, liveSection: String): List<Program> = programs
    .sortedBy { it.shelfOrder }
    .map {
        it.copy(
            image = it.poster,
            artAspect = if (it.live) 1f else 2f / 3,
            section = it.group ?: if (it.live) liveSection else it.section,
        )
    }

    .groupBy { it.section }.values.flatten()

internal fun seeClapCarousel(programs: List<Program>): List<Program> = programs.filter { it.carousel }.take(8)

class HomePage(private val act: HomeActivity) : FrameLayout(act), Page {
    override val view: View get() = this
    private val prefs = Prefs.get(act)

    private enum class State { QUIET, INFO, ALL }
    private var state = State.QUIET

    private var n = 5
    private var tw = 300
    private var th = 169
    private var step = 336
    private var x0 = 90
    private var bandTop = 0

    private val rowStep get() = th + 110

    private val allTop = 60
    private var gridY = 0
    private val lift get() = bandTop - allTop

    private val content = FrameLayout(act)

    private val grid = FrameLayout(act).apply { clipChildren = false; clipToPadding = false }
    private var band: GlassView? = null
    private val favTiles = ArrayList<TileView>()
    private val gridTiles = ArrayList<TileView>()
    private val gridName = act.label(28, Ui.medium).apply { gravity = Gravity.CENTER; alpha = 0f }

    private val info = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL; alpha = 0f; visibility = View.INVISIBLE }

    private val infoTexts = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }

    private val infoBanner = TileView(act, 84, 47).apply { isFocusable = false; isClickable = false }
    private val infoKind = act.label(22, Ui.semibold, Ui.white(0.85f))
    private val infoTitle = act.label(72, Ui.bold, Color.WHITE, -0.03f)
    private val infoMeta = act.label(24, Ui.medium, Ui.white(0.78f))
    private val infoProgress = ProgressView(act)
    private val infoLeft = act.label(24, Ui.medium, Ui.white(0.78f))

    private val infoLogo = ImageView(act).apply {
        adjustViewBounds = true
        scaleType = ImageView.ScaleType.FIT_START
        maxWidth = Ui.px(720)
        maxHeight = Ui.px(150)
        visibility = View.GONE
    }
    private val infoOverview = act.label(26, Ui.medium, Ui.white(0.82f), lines = 3).apply { setLineSpacing(Ui.pxf(6), 1f) }
    private val infoButtons = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL; clipChildren = false }

    private val logoCache = android.util.LruCache<String, Bitmap>(8)

    private val btnPlay = Pill(act, tab = false).apply { tone = 1f }
    private val btnRestart = Pill(act, tab = false).apply { tone = 1f }
    private val dots = DotsView(act)
    private val shelf = ProgramShelf(act, ::openProgram) { entry()?.requestFocus() }

    private var lastFav = 0
    private var programs: List<Program> = emptyList()

    private var heroes: List<Program> = emptyList()
    private var heroIndex = 0
    private var heroPkg = ""
    private var scroll = 0f
    private var slide: ValueAnimator? = null

    private val ticker = Runnable {
        act.top.live.next()
        if (current() != null && heroes.size > 1) advance(1) else restartTicker()
    }

    init {
        clipChildren = false
        clipToPadding = false
        content.clipChildren = false
        addView(content, LayoutParams(-1, -1))
        buildInfo()
        addView(shelf)
        rebuild()
    }

    private fun buildInfo() {
        val head = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        head.addView(infoBanner, LinearLayout.LayoutParams(Ui.px(84), Ui.px(47)))
        head.addView(infoKind, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = Ui.px(14) })

        info.gravity = Gravity.BOTTOM
        infoTexts.addView(head)
        infoTexts.addView(infoLogo, LinearLayout.LayoutParams(-2, -2).apply { topMargin = Ui.px(18) })
        infoTexts.addView(infoTitle, LinearLayout.LayoutParams(Ui.px(1100), -2).apply { topMargin = Ui.px(18) })
        val meta = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        meta.addView(infoMeta)
        meta.addView(infoProgress, LinearLayout.LayoutParams(Ui.px(220), Ui.px(6)).apply { leftMargin = Ui.px(18) })
        meta.addView(infoLeft, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = Ui.px(18) })
        infoTexts.addView(meta, LinearLayout.LayoutParams(-2, -2).apply { topMargin = Ui.px(18) })
        infoTexts.addView(infoOverview, LinearLayout.LayoutParams(Ui.px(800), -2).apply { topMargin = Ui.px(16) })

        for (text in listOf(infoKind, infoTitle, infoMeta, infoLeft, infoOverview)) text.setShadowLayer(Ui.pxf(12), 0f, Ui.pxf(1), Ui.black(0.4f))
        info.addView(infoTexts, LinearLayout.LayoutParams(-2, -2))
        infoButtons.addView(btnPlay, LinearLayout.LayoutParams(-2, Ui.px(72)))
        infoButtons.addView(btnRestart, LinearLayout.LayoutParams(-2, Ui.px(72)).apply { leftMargin = Ui.px(18) })
        info.clipChildren = false
        info.addView(infoButtons, LinearLayout.LayoutParams(-2, -2).apply { topMargin = Ui.px(32) })
        btnPlay.setOnFocusChangeListener { _, has -> if (has) setState(State.INFO) }
        btnRestart.setOnFocusChangeListener { _, has -> if (has) setState(State.INFO) }
        btnPlay.setOnClickListener { current()?.let { openProgram(heroPkg, it) } }
        btnRestart.setOnClickListener { current()?.let { SeeClap.open(act, it.restartLink ?: it.link) } }
    }

    private fun openProgram(pkg: String, item: Program) {
        val opened = if (SeeClap.isSeeClap(pkg)) SeeClap.open(act, item.link) else TvListings.open(act, pkg, item.link)
        if (!opened) act.toast(act.getString(R.string.cannot_open))
    }

    override fun rebuild() {
        val focusedPkg = (findFocus() as? TileView)?.pkg
        val focusedAt = gridTiles.indexOf(findFocus())
        val focusedShelf = shelf.hasFocus()
        val focusedButton = findFocus()?.takeIf { it === btnPlay || it === btnRestart }
        val g = Grid(prefs.favCount)
        n = g.n
        tw = g.tw
        th = g.th
        step = g.step
        x0 = g.x0
        bandTop = g.bandTop
        val favs = Apps.favorites(act)

        val hadFocus = hasFocus()
        if (hadFocus) act.holdFocus()
        content.removeAllViews()
        grid.removeAllViews()
        favTiles.clear()
        gridTiles.clear()
        val b = GlassView(act, g.bandRadius, continuous = true, role = GlassView.Role.FAVORITES)
        band = b

        content.place(b, g.bandLeft, bandTop, g.bw, g.bh)
        act.back.bandAt(bandTop, g.bh)
        content.addView(grid, LayoutParams(-1, -1))
        favs.forEachIndexed { i, pkg ->
            val t = tile(pkg, g)
            b.place(t, g.favX(i, favs.size), g.padY, tw, th)
            t.setOnFocusChangeListener { _, has -> if (has) onFavFocus(i, t) }
            favTiles += t
        }
        gridY = g.gridTop
        val rest = Apps.all.filter { it.pkg !in favs && it.pkg !in prefs.hidden && !SeeClap.isSeeClap(it.pkg) }
        rest.forEachIndexed { k, app ->
            val t = tile(app.pkg, g)
            grid.place(t, x0 + (k % n) * step, gridY + (k / n) * rowStep, tw, th)
            t.setOnFocusChangeListener { _, has -> if (has) onGridFocus(k, t) }
            gridTiles += t
        }
        grid.place(gridName, 0, 0, tw + 160, -2)
        val rows = (rest.size + n - 1) / n
        content.layoutParams = (content.layoutParams as LayoutParams).apply { height = Ui.px(gridY + rows * rowStep + 240) }

        removeView(info)
        place(info, x0 - 4, bandTop - 648, Ui.WRAP, 580)
        removeView(dots)
        addView(dots, LayoutParams(-2, -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = Ui.px(bandTop - 44) })
        shelf.layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, Ui.px(ProgramShelf.HEIGHT)).apply {
            topMargin = Ui.px(ProgramShelf.TOP)
        }

        lastFav = lastFav.coerceIn(0, max(0, favTiles.size - 1))
        val again = (favTiles + gridTiles).firstOrNull { it.pkg == focusedPkg }
        if (focusedShelf && heroPkg in favs) {
            lastFav = favs.indexOf(heroPkg)
            shelf.entry()?.requestFocus()
        }
        else if (again != null) again.requestFocus()

        else if (focusedButton != null) focusedButton.requestFocus()

        else if (focusedAt >= 0 && gridTiles.isNotEmpty()) gridTiles[min(focusedAt, gridTiles.lastIndex)].requestFocus()
        else {
            if (state != State.QUIET) setState(State.QUIET, animate = false)
            if (hadFocus) entry()?.requestFocus()
        }
        if (heroPkg !in favs && favs.isNotEmpty()) heroFor(favs[lastFav])
    }

    private fun tile(pkg: String, g: Grid): TileView = TileView(act, g.tw, g.th).apply {
        showBanner(pkg, g.lift)
        if (SeeClap.isSeeClap(pkg) && SeeClap.installedPackage(act) == null) badge = act.getString(R.string.install)
        isLongClickable = true
        setOnClickListener { act.open(pkg) }
        setOnLongClickListener { act.appMenu(pkg); true }
        setOnKeyListener { _, code, e ->
            if (code == KeyEvent.KEYCODE_MENU && e.action == KeyEvent.ACTION_UP) { act.appMenu(pkg); true } else false
        }
    }

    override fun entry(): View? = favTiles.getOrNull(lastFav) ?: favTiles.firstOrNull()

    fun goTop() {
        setState(State.QUIET)
        lastFav = 0
        favTiles.firstOrNull()?.requestFocus()
    }

    override fun route(focused: View, direction: Int): View? {
        val fi = favTiles.indexOf(focused)
        if (fi >= 0) return when (direction) {
            View.FOCUS_LEFT -> favTiles.getOrNull(fi - 1) ?: focused
            View.FOCUS_RIGHT -> favTiles.getOrNull(fi + 1) ?: focused
            View.FOCUS_UP -> shelf.entry() ?: if (current() != null) { setState(State.INFO); btnPlay } else act.top.tab(0)
            View.FOCUS_DOWN -> gridTiles.getOrNull(min(favColumn(fi), gridTiles.size - 1)) ?: focused
            else -> null
        }
        if (shelf.hasFocus()) return when (direction) {
            View.FOCUS_UP -> act.top.tab(0)
            View.FOCUS_DOWN -> entry()
            else -> shelf.neighbor(focused, direction)
        }
        if (focused === btnPlay || focused === btnRestart) return when (direction) {
            View.FOCUS_LEFT -> if (focused === btnRestart) btnPlay else { advance(-1); focused }
            View.FOCUS_RIGHT -> if (focused === btnPlay && btnRestart.visibility == View.VISIBLE) btnRestart else { advance(1); focused }
            View.FOCUS_UP -> act.top.tab(0)
            View.FOCUS_DOWN -> favTiles.getOrNull(lastFav) ?: focused
            else -> null
        }
        val gi = gridTiles.indexOf(focused)
        if (gi >= 0) {
            val col = gi % n
            return when (direction) {
                View.FOCUS_LEFT -> if (col > 0) gridTiles[gi - 1] else focused
                View.FOCUS_RIGHT -> if (col < n - 1 && gi + 1 < gridTiles.size) gridTiles[gi + 1] else focused
                View.FOCUS_UP -> if (gi < n) favTiles.getOrNull((col - favShift()).coerceIn(0, max(0, favTiles.size - 1))) ?: focused else gridTiles[gi - n]
                View.FOCUS_DOWN -> gridTiles.getOrNull(gi + n)
                    ?: if (gi / n < (gridTiles.size - 1) / n) gridTiles.last() else focused
                else -> null
            }
        }
        return null
    }

    private fun favShift() = (n - favTiles.size.coerceIn(1, n)) / 2
    private fun favColumn(i: Int) = (i + (n - favTiles.size.coerceIn(1, n)) / 2f).roundToInt().coerceIn(0, n - 1)

    override fun back(): Boolean {
        if (shelf.hasFocus()) {
            entry()?.requestFocus()
            return true
        }
        if (state == State.QUIET && lastFav == 0 && findFocus() === favTiles.firstOrNull()) return false
        goTop()
        return true
    }

    private fun onFavFocus(i: Int, t: TileView) {
        lastFav = i
        setState(State.QUIET)
        if (t.pkg != heroPkg) heroFor(t.pkg)
    }

    private fun onGridFocus(k: Int, t: TileView) {
        setState(State.ALL)
        val row = k / n
        gridName.text = Apps.find(t.pkg)?.label ?: ""
        gridName.moveTo(x0 + (k % n) * step - 80, gridY + row * rowStep + th + 32)
        gridName.alpha = 0f
        gridName.glide(alpha = 1f, duration = 160)

        val top = gridY + Grid.SPREAD + row * rowStep - lift
        var s = scroll
        if (row == 0) s = 0f
        else {
            if (top + th + 90 - s > 1080) s = (top + th + 90 - 1080).toFloat()
            if (top - s < 130) s = max(0f, (top - 130).toFloat())
        }
        if (s != scroll) {
            scroll = s
            slideContent(-(lift + scroll))
        }
    }

    fun tone(f: Float) {
        gridName.setTextColor(mix(Ui.ink(), Color.WHITE, f))
        gridName.setShadowLayer(Ui.pxf(10), 0f, Ui.pxf(2), Ui.black(0.55f * f))
    }

    private inline fun onScreen(change: () -> Unit) { if (act.homeBackdropVisible()) change() }

    private fun setState(s: State, animate: Boolean = true) {
        if (s == state && animate) return
        state = s
        val b = band ?: return
        updateShelf()
        when (s) {
            State.QUIET -> {
                scroll = 0f
                slideContent(0f)
                grid.glide(ty = 0f, duration = 420)
                b.glide(alpha = 1f)
                gridName.glide(alpha = 0f, duration = 120)
                onScreen {
                    act.back.animateTo(blur = 0f, dim = 0f, bottom = 1f, left = 0f)
                    act.top.fade(true)
                }
                dots.glide(alpha = 1f)
                showRestInfo()
                restartTicker()
            }
            State.INFO -> {

                info.visibility = View.VISIBLE
                info.glide(alpha = 1f, ty = 0f, duration = 240)
                infoButtons.show(true, 240)
                onScreen { act.back.animateTo(left = 1f) }
                stopTicker()
            }
            State.ALL -> {
                scroll = 0f
                slideContent(-lift.toFloat())

                grid.glide(ty = Grid.SPREAD.toFloat(), duration = 420)
                info.show(false, 120)
                onScreen {
                    act.top.fade(false)
                    act.back.animateTo(blur = 1f, dim = Backdrop.APPS_DIM, bottom = 0f, left = 0f, duration = 380)
                }
                dots.glide(alpha = 0f)
                stopTicker()
            }
        }
    }

    private fun slideContent(targetDesign: Float) {
        val target = Ui.pxf(targetDesign)
        slide?.cancel()
        val from = content.translationY
        if (from == target) return
        val ms = Ui.ms(420)
        if (ms == 0L) { content.translationY = target; band?.invalidate(); return }
        slide = ValueAnimator.ofFloat(from, target).apply {
            duration = ms
            interpolator = Ui.ease
            addUpdateListener { content.translationY = it.animatedValue as Float; band?.invalidate() }
            start()
        }
    }

    private val carousel get() = source?.legacy == false && prefs.homeStyle != Prefs.STYLE_ROW

    private fun current(): Program? = if (carousel) heroes.getOrNull(heroIndex) else null

    private fun updateShelf() {
        val cards = when (source?.legacy) {
            true -> programs
            false -> if (carousel) emptyList() else seeClapRowCards(programs, act.getString(R.string.live_now))
            null -> emptyList()
        }
        shelf.display(heroPkg, cards, state == State.QUIET && act.homeBackdropVisible())
    }

    fun applyStyle() {
        if (state == State.INFO) {
            setState(State.QUIET)
            if (hasFocus()) entry()?.requestFocus()
        }
        heroIndex = 0
        heroFor(heroPkg)
    }

    fun onNetworkBack() {
        if (!resumed) return
        shelf.retryImages()
        val p = current() ?: return
        val image = p.image
        val logo = p.logo
        val imageMissing = image != null && act.backdrop.current?.key != "img:$image"
        val logoMissing = logo != null && logoCache.get(logo) == null
        if (act.homeBackdropVisible() && (imageMissing || logoMissing)) heroFor(heroPkg)
    }

    private fun heroFor(pkg: String) {
        if (pkg != heroPkg) {
            heroPkg = pkg
            heroIndex = 0
            programs = emptyList()
            heroes = emptyList()
            source = null
            refreshProgramSource()
        }
        if (!act.homeBackdropVisible()) return
        if (state == State.QUIET && needsTvPermission(pkg)) act.offerTvListings()
        updateShelf()
        dots.count = if (carousel) heroes.size else 0
        val p = current()
        if (p == null) {
            showWallpaper()
            showRestInfo()
            restartTicker()
            return
        }
        dots.index = heroIndex
        fillInfo(p)
        showRestInfo()
        val url = p.image
        if (url == null) showWallpaper()
        else Layers.image(act, url) { layer ->
            if (act.homeBackdropVisible() && current() === p) {
                if (layer != null) act.backdrop.show(layer) else showWallpaper()
                preloadNext()
            }
        }
        restartTicker()
    }

    private fun preloadNext() {
        if (heroes.size < 2) return
        val next = heroes[(heroIndex + 1) % heroes.size]
        next.image?.let { Layers.image(act, it) {} }
        next.logo?.let { if (logoCache.get(it) == null) loadLogo(it) {} }
    }

    private fun loadLogo(url: String, done: (Bitmap?) -> Unit) {
        val app = act.applicationContext
        Bg.run {
            val bmp = runCatching { Images.load(app, url, Ui.px(720), alpha = true) }.getOrNull()
            Bg.main.post {
                if (bmp != null) logoCache.put(url, bmp)
                done(bmp)
            }
        }
    }

    fun refreshWallpaper() {
        val image = current()?.image
        if (image == null || act.backdrop.current?.key != "img:$image") showWallpaper()
    }

    private fun showWallpaper() {
        val expected = current()
        Layers.ambient(act) { layer ->
            if (!act.homeBackdropVisible() || current() !== expected ||
                layer.key != Layers.ambientKey) return@ambient

            if (expected?.image != null && act.backdrop.current?.key == "img:${expected.image}") return@ambient
            act.backdrop.show(layer)
        }
    }

    private fun showRestInfo() {
        if (state != State.QUIET) return
        val shown = current() != null
        onScreen { act.back.animateTo(left = if (shown) 0.75f else 0f) }
        if (!shown) {
            info.show(false, 160)
            return
        }
        infoButtons.animate().cancel()
        infoButtons.alpha = 0f
        infoButtons.visibility = View.INVISIBLE
        info.translationY = 0f
        info.show(true, 240)
    }

    private fun fillTitle(p: Program) {
        infoTitle.text = p.title
        val url = p.logo
        val cached = url?.let { logoCache.get(it) }
        if (url == null || cached != null) {
            infoLogo.setImageBitmap(cached)
            infoLogo.visibility = if (cached != null) View.VISIBLE else View.GONE
            infoTitle.visibility = if (cached != null) View.GONE else View.VISIBLE
            return
        }
        infoLogo.visibility = View.GONE
        infoTitle.visibility = View.INVISIBLE
        loadLogo(url) { bmp ->
            if (current() !== p) return@loadLogo
            if (bmp != null) {
                infoLogo.setImageBitmap(bmp)
                infoLogo.visibility = View.VISIBLE
                infoTitle.visibility = View.GONE
            } else {
                infoTitle.visibility = View.VISIBLE
            }
        }
    }

    private fun fillInfo(p: Program) {
        val pkg = heroPkg
        if (infoBanner.pkg != pkg) {
            infoBanner.pkg = pkg
            infoBanner.bitmap = null
        }
        Banners.get(act, pkg, Ui.px(168), Ui.px(94)) { if (heroPkg == pkg) infoBanner.bitmap = it }
        infoKind.text = when {
            p.live -> act.getString(R.string.live_now)
            p.section == null -> act.getString(R.string.resume_kind)
            else -> p.section.ifBlank { Apps.find(pkg)?.label.orEmpty() }
        }
        fillTitle(p)
        infoOverview.text = p.overview
        infoOverview.visibility = if (p.overview.isEmpty()) View.GONE else View.VISIBLE
        infoMeta.text = p.meta
        infoMeta.visibility = if (p.meta.isEmpty()) View.GONE else View.VISIBLE
        infoProgress.value = p.progress
        infoProgress.visibility = if (p.progress > 0f) View.VISIBLE else View.GONE
        infoLeft.text = if (!p.live && p.remainingMin > 0) act.getString(R.string.time_left, duration(p.remainingMin)) else ""
        infoLeft.visibility = if (infoLeft.text.isEmpty()) View.GONE else View.VISIBLE
        btnPlay.text = act.getString(when {
            p.opensDetails -> R.string.open
            p.live -> R.string.watch
            else -> R.string.resume
        })
        btnRestart.text = act.getString(R.string.from_start)
        val restart = !p.live && p.restartLink != null

        if (!restart && btnRestart.hasFocus()) btnPlay.requestFocus()
        btnRestart.visibility = if (restart) View.VISIBLE else View.GONE
    }

    private fun duration(minutes: Int): String {
        val format = MeasureFormat.getInstance(Locale.getDefault(), MeasureFormat.FormatWidth.SHORT)
        return listOf(Measure(minutes / 60, MeasureUnit.HOUR), Measure(minutes % 60, MeasureUnit.MINUTE))
            .filter { it.number != 0 }.joinToString(" ") { format.formatMeasures(it) }
    }

    private fun advance(d: Int) {
        val list = heroes
        if (current() == null || list.size < 2) return
        heroIndex = (heroIndex + d + list.size) % list.size
        stopTicker()

        infoTexts.animate().alpha(0f).setInterpolator(Ui.ease).setDuration(Ui.ms(140)).withEndAction {
            heroFor(heroPkg)
            infoTexts.animate().alpha(1f).setInterpolator(Ui.ease).setDuration(Ui.ms(360)).start()
        }.start()
    }

    private fun restartTicker() {
        stopTicker()
        if (!resumed || !act.homeBackdropVisible() || state != State.QUIET || Ui.reduceMotion) return
        if (current() != null && heroes.size > 1 || act.top.live.turns) postDelayed(ticker, 8000)
    }

    fun onLiveChange() = restartTicker()

    private fun stopTicker() { removeCallbacks(ticker) }

    fun onResumeHome() {
        resumed = true
        shelf.retryImages()
        refreshProgramSource()
        if (act.homeBackdropVisible()) refreshWallpaper()
        restartTicker()
    }

    fun onPauseHome() {
        resumed = false
        programGeneration++
        stopTicker()
        stopWatchingPrograms()
    }

    private var resumed = false
    private var programGeneration = 0
    private var source: ProgramSource? = null

    fun showsPackage(pkg: String) = pkg == heroPkg

    fun needsTvPermission(pkg: String) = resumed && source?.let { it.legacy && it.pkg == pkg } == true && !TvListings.allowed(act)

    fun refreshProgramSource() {
        if (!resumed) return
        val pkg = heroPkg
        val generation = ++programGeneration
        val previous = source
        stopWatchingPrograms()
        Bg.load({ runCatching { Programs.source(act, pkg) } }) { result ->
            if (generation != programGeneration) return@load
            val found = result.getOrNull()
            source = found
            if (found == null || needsTvPermission(found.pkg)) {
                displayPrograms(emptyList())
                return@load
            }
            if (previous != found && programs.isNotEmpty()) displayPrograms(emptyList())
            val uris = if (found.legacy) TvListings.observedUris() else listOf(SeeClap.programsUri(found.pkg))
            for (uri in uris) runCatching { act.contentResolver.registerContentObserver(uri, found.legacy, programsObserver) }
            loadPrograms()
        }
    }

    private fun loadPrograms() {
        if (!resumed) return
        val currentSource = source ?: return
        val generation = ++programGeneration
        Bg.load({ Programs.read(act, currentSource) }) { list ->
            if (generation == programGeneration) displayPrograms(list)
        }
    }

    private fun displayPrograms(list: List<Program>) {
        programs = list
        heroes = seeClapCarousel(list)
        if (heroIndex >= heroes.size) heroIndex = 0
        if (heroes.isEmpty() && state == State.INFO) {
            setState(State.QUIET)
            if (hasFocus()) entry()?.requestFocus()
        }
        heroFor(heroPkg)
    }

    private val reloadPrograms = Runnable { loadPrograms() }
    private val programsObserver = object : ContentObserver(Bg.main) {
        override fun onChange(selfChange: Boolean) {
            if (!resumed || source == null) return
            removeCallbacks(reloadPrograms)
            postDelayed(reloadPrograms, 400)
        }
    }
    private fun stopWatchingPrograms() {
        runCatching { act.contentResolver.unregisterContentObserver(programsObserver) }
        removeCallbacks(reloadPrograms)
    }

    override fun onShown() {
        if (state == State.QUIET) {
            act.back.animateTo(blur = 0f, dim = 0f, bottom = 1f, left = 0f)
            showRestInfo()
        } else setState(State.QUIET)
        act.top.fade(true)
        heroFor(heroPkg.ifEmpty { SeeClap.tilePackage(act) })
    }

    override fun onHidden() { stopTicker() }
}
