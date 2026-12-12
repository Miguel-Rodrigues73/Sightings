package pt.sightings.feature.sighting

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import pt.sightings.core.data.model.ReportReason

/** When the sighting page warns readers about reports. */
class ReportWarningsTest {

    @Test
    fun `one report alone shows no warning`() {
        assertTrue(reportWarnings(mapOf(ReportReason.WRONG_LOCATION to 1)).isEmpty())
        assertTrue(reportWarnings(emptyMap()).isEmpty())
    }

    @Test
    fun `reasons with enough reports are shown in a fixed order`() {
        val counts = mapOf(
            ReportReason.SPAM to 2,
            ReportReason.WRONG_CATEGORY to 1,
            ReportReason.WRONG_LOCATION to 3,
        )
        assertEquals(
            listOf(ReportReason.WRONG_LOCATION to 3, ReportReason.SPAM to 2),
            reportWarnings(counts),
        )
    }
}
