package studio.seeapps.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FavoriteListTest {
    private val installed = setOf("a", "b", "c", "d", "e", "f")
    private fun list(vararg saved: String, places: Int = 5) = FavoriteList(saved.toList(), installed, places)

    @Test fun anUninstalledAppNeverTakesAPlace() {
        val favs = list("a", "gone", "b", "c", "d")
        assertEquals(listOf("a", "b", "c", "d"), favs.shown)
        assertEquals(listOf("a", "b", "c", "d", "e", "gone"), favs.with("e"))
    }

    @Test fun movingSkipsWhatIsNotOnScreen() {
        val favs = list("a", "gone", "b")
        assertEquals(listOf("b", "a", "gone"), favs.moved("b", -1))
        assertEquals(listOf("b", "a", "gone"), favs.moved("a", 1))
        assertEquals(listOf("a", "gone", "b"), favs.moved("a", -1))
    }

    @Test fun goingFromSixToFiveAndBackKeepsEveryFavorite() {
        val saved = arrayOf("a", "b", "c", "d", "e")
        assertEquals(listOf("a", "b", "c", "d"), list(*saved, places = 4).shown)
        assertEquals(saved.toList(), list(*saved, places = 5).shown)

        assertEquals(listOf("b", "a", "c", "d", "e"), list(*saved, places = 4).moved("a", 1))
    }

    @Test fun aRemovedFavoriteLeavesAFreePlace() {
        val left = list("a", "b", "c", "d", "e", "gone", places = 4).without("b")
        assertEquals(listOf("a", "c", "d", "gone"), left)
        assertEquals(listOf("a", "c", "d", "f", "gone"), FavoriteList(left, installed, 4).with("f"))
    }

    @Test fun aFullRowRefusesAnotherApp() {
        assertNull(list("a", "b", "c", "d", places = 4).with("e"))
        assertNull(list("a", "b", "c", "d", "e", places = 4).with("e"))
    }

    @Test fun theAssistantKeepsWhatItCannotShow() {
        val favs = list("a", "b", "c", "d", "e", "gone", places = 4)
        assertEquals(listOf("a", "b", "c", "d", "e", "gone"), favs.replacedBy(listOf("a", "b", "c", "d")))
        assertEquals(listOf("a", "f", "gone"), favs.replacedBy(listOf("a", "f")))

        assertEquals(listOf("a", "b"), list().replacedBy(listOf("a", "b")))
    }
}
