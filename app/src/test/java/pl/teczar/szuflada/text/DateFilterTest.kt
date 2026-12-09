package pl.teczar.szuflada.text

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DateFilterTest {

    @Test
    fun noBoundsAcceptEveryDate() {
        assertTrue(DateFilter.inRange("2026-12-04", null, null))
        assertTrue(DateFilter.inRange("2026-01-01", null, null))
    }

    @Test
    fun fromBoundIsInclusive() {
        assertTrue(DateFilter.inRange("2026-12-04", "2026-12-04", null))
        assertTrue(DateFilter.inRange("2026-12-05", "2026-12-04", null))
        assertFalse(DateFilter.inRange("2026-12-03", "2026-12-04", null))
    }

    @Test
    fun toBoundIsInclusive() {
        assertTrue(DateFilter.inRange("2026-12-04", null, "2026-12-04"))
        assertTrue(DateFilter.inRange("2026-12-03", null, "2026-12-04"))
        assertFalse(DateFilter.inRange("2026-12-05", null, "2026-12-04"))
    }

    @Test
    fun bothBoundsAreInclusive() {
        assertTrue(DateFilter.inRange("2026-12-04", "2026-12-04", "2026-12-06"))
        assertTrue(DateFilter.inRange("2026-12-06", "2026-12-04", "2026-12-06"))
        assertFalse(DateFilter.inRange("2026-12-07", "2026-12-04", "2026-12-06"))
        assertFalse(DateFilter.inRange("2026-12-03", "2026-12-04", "2026-12-06"))
    }

    @Test
    fun singleDayRangeAcceptsOnlyThatDay() {
        assertTrue(DateFilter.inRange("2026-11-28", "2026-11-28", "2026-11-28"))
        assertFalse(DateFilter.inRange("2026-11-27", "2026-11-28", "2026-11-28"))
        assertFalse(DateFilter.inRange("2026-11-29", "2026-11-28", "2026-11-28"))
    }

    @Test
    fun fromAfterToRejectsEveryDate() {
        assertFalse(DateFilter.inRange("2026-12-04", "2026-12-10", "2026-12-01"))
        assertFalse(DateFilter.inRange("2026-12-15", "2026-12-10", "2026-12-01"))
    }

    @Test
    fun blankBoundsAreIgnored() {
        assertTrue(DateFilter.inRange("2026-12-04", "", "  "))
        assertTrue(DateFilter.inRange("2026-12-04", "   ", null))
    }

    @Test
    fun invalidItemDateIsRejected() {
        assertFalse(DateFilter.inRange("", null, null))
        assertFalse(DateFilter.inRange("4 grudnia 2026", null, null))
        assertFalse(DateFilter.inRange("2026-13-01", null, null))
    }

    @Test
    fun invalidBoundsAreIgnored() {
        assertTrue(DateFilter.inRange("2026-12-04", "nie-data", null))
        assertTrue(DateFilter.inRange("2026-12-04", null, "2026-99-99"))
    }

    @Test
    fun worksAcrossYearBoundary() {
        assertTrue(DateFilter.inRange("2026-12-31", "2026-12-30", "2027-01-02"))
        assertTrue(DateFilter.inRange("2027-01-02", "2026-12-30", "2027-01-02"))
        assertFalse(DateFilter.inRange("2027-01-03", "2026-12-30", "2027-01-02"))
    }
}
