package pl.teczar.szuflada.text

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SummaryBuilderTest {

    @Test
    fun writesHeaderAndSingleQuote() {
        val summary = SummaryBuilder.build(
            topic = "Plan wyjazdu",
            dateLabel = "2026-12-04",
            hoursLabel = "10:00–10:45",
            durationMs = 0L,
            quotes = listOf(Quote(1, "Ustalamy godzinę powrotu.", 754_500L))
        )

        val expected = "# Plan wyjazdu\n\n" +
            "- **Data:** 2026-12-04\n" +
            "- **Godziny:** 10:00–10:45\n" +
            "\n" +
            "## Cytaty\n\n" +
            "1. „Ustalamy godzinę powrotu.” [00:12:34]\n"

        assertEquals(expected, summary)
    }

    @Test
    fun usesBezTematuWhenTopicIsMissing() {
        val fromNull = SummaryBuilder.build(null, "2026-12-04", "10:00–10:45", 0L, emptyList())
        val fromBlank = SummaryBuilder.build("   ", "2026-12-04", "10:00–10:45", 0L, emptyList())

        assertTrue(fromNull.startsWith("# Bez tematu\n"))
        assertEquals(fromNull, fromBlank)
    }

    @Test
    fun omitsTimeWhenQuoteHasNoTimestamp() {
        val summary = SummaryBuilder.build(
            "Plan",
            "2026-12-04",
            "10:00–10:45",
            0L,
            listOf(Quote(1, "Zdanie bez znacznika czasu.", null))
        )

        assertTrue(summary.contains("1. „Zdanie bez znacznika czasu.”\n"))
        assertFalse(summary.contains("["))
    }

    @Test
    fun keepsChronologicalOrderByOrdinal() {
        val summary = SummaryBuilder.build(
            "Plan",
            "2026-12-04",
            "10:00–10:45",
            0L,
            listOf(Quote(2, "Drugi fragment.", 65_000L), Quote(1, "Pierwszy fragment.", 5_000L))
        )

        val first = summary.indexOf("Pierwszy fragment.")
        val second = summary.indexOf("Drugi fragment.")
        assertTrue(first in 0 until second)
        assertTrue(summary.contains("1. „Pierwszy fragment.” [00:00:05]"))
        assertTrue(summary.contains("2. „Drugi fragment.” [00:01:05]"))
    }

    @Test
    fun includesDurationWhenKnown() {
        val summary = SummaryBuilder.build("Plan", "2026-12-04", "10:00–10:45", 2_700_000L, emptyList())

        assertTrue(summary.contains("- **Czas trwania:** 45 min"))
    }

    @Test
    fun marksEmptyQuoteList() {
        val summary = SummaryBuilder.build("Plan", "2026-12-04", "10:00–10:45", 0L, emptyList())

        assertTrue(summary.contains("## Cytaty"))
        assertTrue(summary.contains("_Brak cytatów._"))
    }

    @Test
    fun collapsesNewlinesInTopic() {
        val summary = SummaryBuilder.build("Plan\nwyjazdu", "2026-12-04", "10:00–10:45", 0L, emptyList())

        assertTrue(summary.startsWith("# Plan wyjazdu\n"))
    }

    @Test
    fun keepsOriginalQuoteText() {
        val text = "Zażółć gęślą jaźń — ustalamy termin na 4 grudnia."

        val summary = SummaryBuilder.build(
            "Plan",
            "2026-12-04",
            "10:00–10:45",
            0L,
            listOf(Quote(1, text, 1_000L))
        )

        assertTrue(summary.contains("„$text”"))
    }
}
