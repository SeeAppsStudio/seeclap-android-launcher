package studio.seeapps.home

import android.content.Context
import android.os.SystemClock
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Currency
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

internal class Quote(
    val id: String,

    val code: String,
    val price: Double,

    val currency: String,

    val change: Double?,
    val points: FloatArray = FloatArray(0),

    val unit: String? = null,
) {

    val metal get() = unit == "XAU" || unit == "XAG"

    val base get() = if (unit == null || unit == id) currency else unit

    fun drawnWith(points: FloatArray?) = Quote(id, code, price, currency, change, points ?: this.points, unit)
}

internal object LiveFormats {

    val COINS: List<Triple<String, String, String>> = listOf(
        "bitcoin BTC Bitcoin", "ethereum ETH Ethereum", "binance-coin BNB BNB", "ripple XRP XRP", "solana SOL Solana",
        "tron TRX TRON", "dogecoin DOGE Dogecoin", "cardano ADA Cardano", "bitcoin-cash BCH Bitcoin Cash", "monero XMR Monero",
        "chainlink LINK Chainlink", "stellar XLM Stellar", "litecoin LTC Litecoin", "sui SUI Sui", "avalanche AVAX Avalanche",
        "hedera-hashgraph HBAR Hedera", "toncoin TON Toncoin", "shiba-inu SHIB Shiba Inu", "polkadot DOT Polkadot",
        "uniswap UNI Uniswap", "aave AAVE Aave", "near-protocol NEAR NEAR", "pepe PEPE Pepe", "ethereum-classic ETC Ethereum Classic",
        "kaspa KAS Kaspa", "cosmos ATOM Cosmos", "algorand ALGO Algorand", "tezos XTZ Tezos", "tether USDT Tether", "usd-coin USDC USDC",
    ).map { line -> line.split(' ', limit = 3).let { Triple(it[0], it[1], it[2]) } }

    val CURRENCIES: List<String> = ("XAU XAG EUR GBP AUD NZD USD CHF CAD SGD AED SAR ILS BRL PLN RON TRY CNY HKD SEK NOK DKK " +
        "MAD TND ZAR CZK MXN EGP THB INR UAH RUB JPY DZD HUF XOF XAF KRW IDR").split(' ')

    val PICKS: List<String> = ("USD EUR GBP CHF MAD DZD TND XOF XAF TRY CAD JPY CNY AUD AED SAR EGP ILS RUB UAH PLN RON CZK HUF SEK NOK DKK " +
        "BRL MXN INR ZAR SGD HKD NZD KRW THB IDR XAU XAG").split(' ')

    fun coins(prices: String, ids: List<String>, currency: String): List<Quote> {
        val data = JSONObject(prices).getJSONObject("data")
        return ids.mapNotNull { id ->
            val o = data.optJSONObject(id) ?: return@mapNotNull null
            val price = o.optJSONObject("prices")?.optString(currency)?.toDoubleOrNull() ?: return@mapNotNull null
            Quote(id, o.optString("symbol"), price, currency, o.optString("percent_change_24h").toDoubleOrNull())
        }
    }

    fun curves(body: String): Map<String, FloatArray> {
        val data = JSONObject(body).getJSONObject("data")
        return data.keys().asSequence().associateWith { id ->
            val a = data.getJSONObject(id).optJSONArray("prices") ?: JSONArray()
            FloatArray(a.length()) { a.optDouble(it, 0.0).toFloat() }.filter { it > 0f }.toFloatArray()
        }
    }

    fun rates(body: String, codes: List<String>, base: String): List<Quote> {
        val rows = JSONArray(body)
        val series = HashMap<String, ArrayList<Pair<String, Double>>>()
        for (i in 0 until rows.length()) {
            val r = rows.getJSONObject(i)
            val rate = r.optDouble("rate", 0.0)
            if (rate > 0) series.getOrPut(r.getString("quote")) { ArrayList() } += r.getString("date") to rate
        }
        return codes.mapNotNull { code ->
            val list = series[code]?.sortedBy { it.first }?.map { it.second } ?: return@mapNotNull null
            val unit = pairUnit(base, code)
            val values = if (unit == base) list else list.map { 1 / it }
            Quote(code, "$unit/${if (unit == base) code else base}", values.last(), if (unit == base) code else base,
                if (values.size > 1) (values.last() / values.first() - 1) * 100 else null, FloatArray(values.size) { values[it].toFloat() }, unit)
        }
    }

    fun pairUnit(a: String, b: String): String {
        fun rank(c: String) = CURRENCIES.indexOf(c).let { if (it < 0) CURRENCIES.size else it }
        return if (rank(a) <= rank(b)) a else b
    }

}

internal object LiveAlerts {

    const val MOVE = 5.0

    fun moved(quotes: List<Quote>): List<Quote> = quotes.filter { it.unit == null && abs(it.change ?: 0.0) >= MOVE }
}

internal class SeenMoves(context: Context, who: String) {
    private val p = context.getSharedPreferences("live_moves_$who", Context.MODE_PRIVATE)

    fun first(q: Quote, now: Long): Boolean {
        val key = q.id + if ((q.change ?: 0.0) < 0) "-" else "+"
        if (now - p.getLong(key, 0) in 0 until 12 * 3600_000L) return false
        p.edit().putLong(key, now).apply()
        return true
    }
}

internal object LiveSource {
    private const val MAX_BYTES = 1024 * 1024
    private val tags = HashMap<String, String>()

    fun prices(ids: List<String>, currency: String) =
        "https://api.coinlore.net/api/v2/price/?ids=${ids.joinToString(",")}&vs=${currency.lowercase(Locale.ROOT)}&include=change_24h"

    fun curves(ids: List<String>) = "https://api.coinlore.net/api/v2/sparklines/?ids=${ids.take(20).joinToString(",")}&period=24h"

    fun rates(codes: List<String>, base: String, now: Long): String {
        val day = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).apply { timeZone = TimeZone.getTimeZone("UTC") }
        return "https://api.frankfurter.dev/v2/rates?base=${base.lowercase(Locale.ROOT)}&quotes=${codes.joinToString(",").lowercase(Locale.ROOT)}" +
            "&from=${day.format(Date(now - 30 * 86_400_000L))}"
    }

    fun read(url: String, known: Boolean): String? {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 8000
            conn.readTimeout = 12_000
            conn.useCaches = false
            if (known) synchronized(tags) { tags[url] }?.let { conn.setRequestProperty("If-None-Match", it) }
            when (conn.responseCode) {
                304 -> return null
                200 -> {}
                else -> error("HTTP ${conn.responseCode}")
            }
            val out = ByteArrayOutputStream()
            conn.inputStream.use { input ->
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    check(out.size() + n <= MAX_BYTES)
                    out.write(buf, 0, n)
                }
            }
            conn.getHeaderField("ETag")?.let { synchronized(tags) { tags[url] = it } }
            return out.toString("UTF-8")
        } finally {
            conn.disconnect()
        }
    }
}

internal object Live {

    private class Source {
        var busy = false

        var free = 0L
    }

    private class Feed(val name: String, val source: Source, val every: Long, val key: (Prefs) -> String?, val url: (Prefs) -> String) {

        var shown: String? = null

        var whole = false
        var readAt = 0L
        var failures = 0

        var retry = 0L
    }

    private const val GAP = 1500L

    private const val SETTLE = 1200L

    private val coinLore = Source()
    private val pricesFeed = Feed("prices", coinLore, 5 * 60_000L, { p -> p.liveCoins.takeIf { it.isNotEmpty() }?.let { "${p.liveCurrency} $it" } }) { LiveSource.prices(it.liveCoins, it.liveCurrency) }

    private val curvesFeed = Feed("curves", coinLore, 30 * 60_000L, { p -> known(p).takeIf { it.isNotEmpty() }?.toString() }) { LiveSource.curves(known(it)) }
    private val ratesFeed = Feed("rates", Source(), 3 * 3600_000L, { p -> p.liveRates.takeIf { it.isNotEmpty() }?.let { "${p.liveCurrency} $it" } }) { LiveSource.rates(it.liveRates, it.liveCurrency, now()) }
    private val feeds = listOf(pricesFeed, curvesFeed, ratesFeed)

    var coins: List<Quote> = emptyList()
        private set
    var rates: List<Quote> = emptyList()
        private set
    private var curves: Map<String, FloatArray> = emptyMap()

    private var settled = 0L
    private var context: Context? = null
    private var loaded = false
    private val listeners = LinkedHashSet<() -> Unit>()

    var onPrices: (() -> Unit)? = null

    private fun now() = System.currentTimeMillis()
    private fun known(p: Prefs) = p.liveCoins.filter { id -> coins.any { it.id == id } }

    fun listen(l: () -> Unit) { listeners += l }
    fun unlisten(l: () -> Unit) { listeners -= l }

    val coinsAt get() = if (coins.isEmpty()) 0L else pricesFeed.readAt
    val ratesAt get() = if (rates.isEmpty()) 0L else ratesFeed.readAt

    fun freshCoins() = coins.takeIf { now() - coinsAt < 2 * 3600_000L }.orEmpty()
    fun freshRates() = rates.takeIf { now() - ratesAt < 4 * 86_400_000L }.orEmpty()

    val coinsSilent get() = coins.isEmpty() && pricesFeed.failures > 0
    val ratesSilent get() = rates.isEmpty() && ratesFeed.failures > 0

    fun resume(activity: Context) {
        context = activity.applicationContext
        sync()
    }

    fun pause() {
        context = null
        Bg.main.removeCallbacks(tick)
    }

    fun choose(p: Prefs) {
        settled = SystemClock.elapsedRealtime() + SETTLE
        keep(p)
        sync()
    }

    fun online() {
        feeds.forEach { it.retry = 0 }
        sync()
    }

    private fun keep(p: Prefs) {
        coins = coins.filter { it.id in p.liveCoins && it.base == p.liveCurrency }
        rates = rates.filter { it.id in p.liveRates && it.base == p.liveCurrency }
    }

    private val tick = Runnable { sync() }

    private fun sync() {
        val app = context ?: return
        val prefs = Prefs.get(app)
        if (!loaded) {
            loaded = true

            feeds.forEach { it.source.busy = true }
            Bg.run {
                val ready = feeds.map { feed ->
                    val file = file(app, feed)
                    runCatching {
                        val text = file.readText()
                        Triple(text.substringBefore('\n'), file.lastModified(), parse(feed, text.substringAfter('\n'), prefs))
                    }.getOrNull()
                }
                Bg.main.post {
                    feeds.zip(ready).forEach { (feed, found) ->
                        feed.source.busy = false
                        val (key, at, show) = found ?: return@forEach
                        if (key != feed.key(prefs)) return@forEach
                        feed.shown = key
                        feed.whole = true
                        feed.readAt = at
                        show()
                    }
                    changed()
                    sync()
                }
            }
            return
        }
        val now = now()
        val up = SystemClock.elapsedRealtime()
        var next = Long.MAX_VALUE
        for (feed in feeds) {
            val key = feed.key(prefs)
            if (key == null) {
                feed.failures = 0
                if (feed.shown != null) { feed.shown = null; clear(feed); changed() }
                continue
            }
            if (feed.source.busy) continue

            if (feed.readAt > now) feed.readAt = 0
            val due = when {
                feed.shown != key -> settled - up
                feed.failures > 0 -> feed.retry - up
                else -> feed.readAt + feed.every - now
            }
            val wait = max(due, feed.source.free - up)
            if (wait <= 0) read(app, prefs, feed, key) else next = min(next, wait)
        }
        Bg.main.removeCallbacks(tick)
        if (next != Long.MAX_VALUE) Bg.main.postDelayed(tick, max(200L, next))
    }

    private fun read(app: Context, prefs: Prefs, feed: Feed, key: String) {
        val source = feed.source
        source.busy = true
        val url = feed.url(prefs)
        val known = feed.shown == key && feed.whole
        Bg.slow {
            val result = runCatching {
                val body = LiveSource.read(url, known)
                val ready = body?.let { parse(feed, it, prefs) }
                val file = file(app, feed)
                if (body == null) file.setLastModified(now())
                else {

                    val tmp = File(file.path + ".part")
                    tmp.writeText(key + "\n" + body)
                    if (!tmp.renameTo(file)) tmp.delete()
                }
                ready
            }
            Bg.main.post {
                source.busy = false
                source.free = SystemClock.elapsedRealtime() + GAP
                if (result.isSuccess) {
                    feed.failures = 0
                    feed.readAt = now()
                    feed.shown = key
                    feed.whole = true

                    result.getOrNull()?.invoke()
                    if (feed === pricesFeed) onPrices?.invoke()
                } else {

                    feed.retry = SystemClock.elapsedRealtime() + min(15 * 60_000L, 60_000L shl min(feed.failures, 4))
                    feed.failures++

                    if (feed.shown != key) { feed.shown = key; feed.whole = false }
                }
                changed()
                sync()
            }
        }
    }

    private fun file(app: Context, feed: Feed) = File(File(app.cacheDir, "live").apply { mkdirs() }, feed.name)

    private fun parse(feed: Feed, body: String, p: Prefs): () -> Unit = when (feed.name) {
        "prices" -> LiveFormats.coins(body, p.liveCoins, p.liveCurrency).let { found -> { coins = found.map { it.drawnWith(curves[it.id]) } } }
        "curves" -> LiveFormats.curves(body).let { found -> { curves = found; coins = coins.map { it.drawnWith(found[it.id]) } } }
        else -> LiveFormats.rates(body, p.liveRates, p.liveCurrency).let { found -> { rates = found } }
    }

    private fun clear(feed: Feed) {
        when (feed.name) {
            "prices" -> coins = emptyList()
            "curves" -> curves = emptyMap()
            else -> rates = emptyList()
        }
    }

    private fun changed() = listeners.toList().forEach { it() }

    fun homeCurrency(): String = runCatching { Currency.getInstance(Locale.getDefault()).currencyCode }.getOrNull()
        ?.takeIf { it in LiveFormats.CURRENCIES } ?: if (Locale.getDefault().language == "fr") "EUR" else "USD"
}
