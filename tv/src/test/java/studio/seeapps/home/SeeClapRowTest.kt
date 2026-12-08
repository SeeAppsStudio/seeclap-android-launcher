package studio.seeapps.home

import org.junit.Assert.*
import org.junit.Test

class SeeClapRowTest {
    private val backdrop = "https://image.tmdb.org/t/p/w1280/fond.jpg"
    private val poster = "https://image.tmdb.org/t/p/w500/affiche.jpg"
    private val logo = "content://com.seeappsstudio.seeclap.home/art/" + "ab".repeat(32)
    private fun program(
        live: Boolean = false, poster: String? = null, title: String = "Film", group: String? = null,
        carousel: Boolean = true, shelfOrder: Int = 0,
    ) = Program(
        live = live, title = title, meta = "", image = if (live) null else backdrop, progress = 0.4f, remainingMin = 30,
        link = "seeclap://open#id=$title", restartLink = null, poster = poster, group = group, carousel = carousel,
        shelfOrder = shelfOrder,
    )

    @Test fun filmsAndSeriesArePosterFramesChannelsAreSquare() {
        val cards = seeClapRowCards(listOf(program(poster = poster), program(title = "B"), program(live = true, title = "C")), "En direct")
        fun frame(card: Program) = card.artAspect!!.let { aspect -> shelfArtHeight(aspect).let { shelfCardWidth(it, aspect) to it } }
        assertEquals(297 to 446, frame(cards[0]))
        assertEquals(297 to 446, frame(cards[1]))
        assertEquals(446 to 446, frame(cards[2]))
    }

    @Test fun thePosterIsShownNeverTheWideBackdrop() {
        val (withPoster, withoutPoster) = seeClapRowCards(listOf(program(poster = poster), program(title = "B")), "En direct")
        assertEquals(poster, withPoster.image)

        assertNull(withoutPoster.image)
    }

    @Test fun aChannelShowsItsLogo() {
        val (channel) = seeClapRowCards(listOf(program(live = true, poster = logo)), "En direct")
        assertEquals(logo, channel.image)
    }

    @Test fun olderSeeClapKeepsResumeAndLiveHeadings() {
        val (resume, live) = seeClapRowCards(listOf(program(), program(live = true, title = "C")), "En direct")
        assertNull(resume.section)
        assertEquals("En direct", live.section)
    }

    @Test fun theAppleTvSectionsInSeeClapOrder() {

        val shared = listOf(
            program(title = "Série 1", group = "Reprendre la lecture de la série", shelfOrder = 0),
            program(title = "Film 1", group = "Reprendre la lecture du film", shelfOrder = 2),
            program(live = true, title = "TF1", group = "TVs préférées", shelfOrder = 4),
            program(title = "Série 2", group = "Reprendre la lecture de la série", shelfOrder = 1, carousel = false),
            program(title = "Film 2", group = "Reprendre la lecture du film", shelfOrder = 3, carousel = false),
        )
        val cards = seeClapRowCards(shared, "En direct")
        assertEquals(listOf("Série 1", "Série 2", "Film 1", "Film 2", "TF1"), cards.map { it.title })
        assertEquals(
            listOf(
                "Reprendre la lecture de la série", "Reprendre la lecture de la série",
                "Reprendre la lecture du film", "Reprendre la lecture du film", "TVs préférées",
            ),
            cards.map { it.section },
        )

        assertEquals(listOf("Série 1", "Film 1", "TF1"), seeClapCarousel(shared).map { it.title })
    }

    @Test fun aSectionIsNeverSplit() {
        val cards = seeClapRowCards(
            listOf(
                program(title = "A", group = "Films", shelfOrder = 0),
                program(title = "B", group = "Séries", shelfOrder = 1),
                program(title = "C", group = "Films", shelfOrder = 2),
            ),
            "En direct",
        )
        assertEquals(listOf("A", "C", "B"), cards.map { it.title })
    }

    @Test fun theCarouselNeverTakesMoreThanEight() {
        assertEquals(8, seeClapCarousel(List(12) { program(title = "F$it") }).size)
    }

    @Test fun aLogoKeepsTheAppleTvMargin() {
        assertEquals(260, shelfLogoSide(200, 100))
        assertEquals(130, shelfLogoSide(100, 100))
        assertEquals(1, shelfLogoSide(0, 0))
    }
}
