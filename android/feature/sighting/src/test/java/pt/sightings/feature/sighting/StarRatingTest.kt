package pt.sightings.feature.sighting

import org.junit.Assert.assertEquals
import org.junit.Test

/** The finger position → stars maths behind the tap-or-slide rating bar (stars 100 px wide). */
class StarRatingTest {

    private val star = 100f

    @Test
    fun `a tap gives the star it landed on`() {
        assertEquals(1, starTapped(5f, star))
        assertEquals(3, starTapped(250f, star))
        assertEquals(5, starTapped(499f, star))
        assertEquals(5, starTapped(620f, star)) // just past the last star
    }

    @Test
    fun `a slide fills up to the star under the finger, and the far left is 0`() {
        assertEquals(0, starsUnderFinger(-40f, star)) // slid off to the left
        assertEquals(0, starsUnderFinger(20f, star)) // left third of the first star
        assertEquals(1, starsUnderFinger(60f, star))
        assertEquals(3, starsUnderFinger(201f, star))
        assertEquals(5, starsUnderFinger(480f, star))
        assertEquals(5, starsUnderFinger(900f, star)) // slid past the end
    }
}
