package studio.seeapps.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveTest {
    private val now = 1_798_311_600_000L

    @Test fun coinsKeepTheChosenOrderAndSkipWhatIsMissing() {
        val body = """{"data":{
            "bitcoin":{"id":"90","symbol":"BTC","nameid":"bitcoin","prices":{"EUR":"46581.681499631726"},"percent_change_24h":"1.0645569874541505"},
            "solana":{"id":"48543","symbol":"SOL","nameid":"solana","prices":{"EUR":"56.6451270085"},"percent_change_24h":null},
            "sui":{"id":"1","symbol":"SUI","nameid":"sui","prices":{}}},"meta":{"not_found":["tezos"]}}"""
        val coins = LiveFormats.coins(body, listOf("solana", "tezos", "sui", "bitcoin"), "EUR")
        assertEquals(listOf("SOL", "BTC"), coins.map { it.code })
        assertEquals(46581.68, coins[1].price, 0.01)
        assertEquals(1.0645, coins[1].change!!, 0.001)
        assertNull(coins[0].change)
        assertNull(coins[1].unit)
    }

    @Test fun curvesIgnoreHoles() {
        val curves = LiveFormats.curves("""{"period":"24h","currency":"usd","data":{"bitcoin":{"id":"90","prices":[49365.6,null,0,49480.4]},"sui":{"id":"1"}}}""")
        assertEquals(2, curves.getValue("bitcoin").size)
        assertEquals(0, curves.getValue("sui").size)
    }

    private fun rates(base: String, vararg rows: Pair<String, Double>): String = rows.withIndex().joinToString(",", "[", "]") { (i, r) ->
        """{"date":"2026-12-${10 + i}","base":"$base","quote":"${r.first}","rate":${r.second}}"""
    }

    @Test fun aCurrencyIsQuotedTheWayPeopleKnowIt() {
        val fromEuro = LiveFormats.rates(rates("EUR", "USD" to 1.10, "MAD" to 10.9, "USD" to 1.045, "MAD" to 10.9), listOf("USD", "MAD", "XOF"), "EUR")
        assertEquals(listOf("EUR/USD", "EUR/MAD"), fromEuro.map { it.code })
        assertEquals("USD", fromEuro[0].currency)
        assertEquals(1.045, fromEuro[0].price, 1e-9)

        assertEquals(-5.0, fromEuro[0].change!!, 1e-9)

        val fromDollar = LiveFormats.rates(rates("USD", "EUR" to 0.8, "EUR" to 0.5), listOf("EUR"), "USD").single()
        assertEquals("EUR/USD", fromDollar.code)
        assertEquals(2.0, fromDollar.price, 1e-9)
        assertEquals(60.0, fromDollar.change!!, 1e-9)
        assertEquals("EUR", fromDollar.unit)
    }

    @Test fun goldIsAPrice() {
        val gold = LiveFormats.rates(rates("EUR", "XAU" to 0.0004, "XAU" to 0.00025), listOf("XAU"), "EUR").single()
        assertTrue(gold.metal)
        assertEquals(4000.0, gold.price, 1e-6)
        assertEquals("EUR", gold.currency)
    }

    @Test fun oneRateAloneHasNoTrend() = assertNull(LiveFormats.rates(rates("EUR", "USD" to 1.1), listOf("USD"), "EUR").single().change)

    @Test fun theListsAreConsistent() {
        assertEquals(LiveFormats.CURRENCIES.toSet(), LiveFormats.PICKS.toSet())
        assertEquals(LiveFormats.PICKS.size, LiveFormats.PICKS.toSet().size)
        assertEquals(LiveFormats.COINS.size, LiveFormats.COINS.map { it.first }.toSet().size)
        assertTrue(LiveFormats.COINS.all { it.first.matches(Regex("[a-z0-9-]+")) && it.second.isNotEmpty() && it.third.isNotEmpty() })

        assertEquals(20, LiveSource.curves(LiveFormats.COINS.map { it.first }).substringAfter("ids=").substringBefore("&").split(",").size)
        assertTrue(LiveSource.rates(listOf("USD", "MAD"), "EUR", now).endsWith("?base=eur&quotes=usd,mad&from=2026-11-26"))
    }

    @Test fun onlyABigMoveOfACoinIsNews() {
        fun quote(change: Double?, unit: String? = null) = Quote("x", "X", 1.0, "EUR", change, unit = unit)
        assertEquals(2, LiveAlerts.moved(listOf(quote(5.0), quote(-7.2), quote(4.9), quote(null), quote(12.0, "EUR"))).size)
    }
}
