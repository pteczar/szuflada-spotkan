package pl.teczar.szuflada.text

import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class NameBuilderTest {

    private val warsaw = "Europe/Warsaw"

    private fun ms(y: Int, mo: Int, d: Int, h: Int, mi: Int, s: Int = 0, zone: String = warsaw): Long =
        ZonedDateTime.of(y, mo, d, h, mi, s, 0, ZoneId.of(zone)).toInstant().toEpochMilli()

    @Test
    fun buildsNameForMeetingWithinOneDay() {
        val name = NameBuilder.baseName(ms(2026, 12, 4, 10, 0), ms(2026, 12, 4, 10, 45), warsaw, null)

        assertEquals("2026-12-04_10-00_10-45", name)
    }

    @Test
    fun addsTopicAfterSeparator() {
        val name = NameBuilder.baseName(
            ms(2026, 12, 4, 10, 0),
            ms(2026, 12, 4, 10, 45),
            warsaw,
            "Plan wyjazdu"
        )

        assertEquals("2026-12-04_10-00_10-45 — Plan wyjazdu", name)
    }

    @Test
    fun blankTopicHasNoSeparator() {
        val name = NameBuilder.baseName(ms(2026, 12, 4, 10, 0), ms(2026, 12, 4, 10, 45), warsaw, "   ")

        assertEquals("2026-12-04_10-00_10-45", name)
        assertFalse(name.contains("—"))
    }

    @Test
    fun afterMidnightIncludesEndDate() {
        val name = NameBuilder.baseName(ms(2026, 12, 4, 23, 50), ms(2026, 12, 5, 0, 15), warsaw, null)

        assertEquals("2026-12-04_23-50_2026-12-05_00-15", name)
    }

    @Test
    fun keepsPolishCharactersInTopic() {
        val name = NameBuilder.baseName(
            ms(2026, 12, 4, 10, 0),
            ms(2026, 12, 4, 10, 45),
            warsaw,
            "Zażółć gęślą jaźń"
        )

        assertTrue(name.endsWith(" — Zażółć gęślą jaźń"))
    }

    @Test
    fun replacesForbiddenCharactersWithHyphen() {
        assertEquals("a-b-c-d-e-f-g-h-i-j", NameBuilder.sanitizeTopic("a/b:c*d?e\"f<g>h|i\\j"))
    }

    @Test
    fun replacesTrailingDotsWithHyphen() {
        assertEquals("Temat-", NameBuilder.sanitizeTopic("Temat..."))
    }

    @Test
    fun truncatesTopicToEightyCharacters() {
        val long = "x".repeat(120)

        val sanitized = NameBuilder.sanitizeTopic(long)

        assertEquals(NameBuilder.MAX_TOPIC_LENGTH, sanitized.length)
        assertEquals(80, sanitized.length)
    }

    @Test
    fun topicWithoutLettersOrDigitsIsDropped() {
        assertEquals("", NameBuilder.sanitizeTopic("???"))
        assertEquals("", NameBuilder.sanitizeTopic("   "))

        val name = NameBuilder.baseName(ms(2026, 12, 4, 10, 0), ms(2026, 12, 4, 10, 45), warsaw, "???")
        assertEquals("2026-12-04_10-00_10-45", name)
    }

    @Test
    fun doesNotPutSecondsIntoVisibleName() {
        val name = NameBuilder.baseName(
            ms(2026, 12, 4, 10, 0, 37),
            ms(2026, 12, 4, 10, 45, 12),
            warsaw,
            null
        )

        assertEquals("2026-12-04_10-00_10-45", name)
    }

    @Test
    fun usesZoneOfRecordingAcrossSpringDstChange() {
        // 29.03.2026: 02:00 → 03:00 czasu lokalnego.
        val name = NameBuilder.baseName(ms(2026, 3, 29, 1, 30), ms(2026, 3, 29, 4, 0), warsaw, null)

        assertEquals("2026-03-29_01-30_04-00", name)
    }

    @Test
    fun repeatedHourDiffersOnlyByInstantNotByName() {
        // 25.10.2026: 02:30 występuje dwa razy (CEST i CET).
        val first = ZonedDateTime.of(2026, 10, 25, 2, 30, 0, 0, ZoneId.of(warsaw)).toInstant().toEpochMilli()
        val second = first + 3_600_000L

        val nameA = NameBuilder.baseName(first, first + 600_000L, warsaw, null)
        val nameB = NameBuilder.baseName(second, second + 600_000L, warsaw, null)

        assertEquals("2026-10-25_02-30_02-40", nameA)
        assertEquals(nameA, nameB)
    }

    @Test
    fun buildsFileNamesForAllRoles() {
        val base = "2026-12-04_10-00_10-45 — Plan wyjazdu"

        assertEquals("$base.m4a", NameBuilder.fileName(base, NameBuilder.ROLE_AUDIO))
        assertEquals("$base.txt", NameBuilder.fileName(base, NameBuilder.ROLE_TXT))
        assertEquals("$base.pdf", NameBuilder.fileName(base, NameBuilder.ROLE_PDF))
        assertEquals("$base.podsumowanie.md", NameBuilder.fileName(base, NameBuilder.ROLE_SUMMARY))
        assertEquals("$base.txt", NameBuilder.fileName(base, "txt"))
    }

    @Test
    fun unknownRoleThrows() {
        assertThrows(IllegalArgumentException::class.java) {
            NameBuilder.fileName("2026-12-04_10-00_10-45", "VIDEO")
        }
    }

    @Test
    fun collisionReturnsBaseWhenFree() {
        val base = "2026-12-04_10-00_10-45"

        assertEquals(base, NameBuilder.resolveCollision(base, emptySet()))
    }

    @Test
    fun collisionUsesSecondsOfStartFirst() {
        val base = "2026-12-04_10-00_10-45"
        val start = ms(2026, 12, 4, 10, 0, 37)

        val resolved = NameBuilder.resolveCollision(base, setOf(base), start, warsaw)

        assertEquals("${base}_37", resolved)
    }

    @Test
    fun collisionFallsBackToCounter() {
        val base = "2026-12-04_10-00_10-45"
        val start = ms(2026, 12, 4, 10, 0, 37)

        assertEquals(
            "${base}_2",
            NameBuilder.resolveCollision(base, setOf(base, "${base}_37"), start, warsaw)
        )
        assertEquals(
            "${base}_3",
            NameBuilder.resolveCollision(base, setOf(base, "${base}_37", "${base}_2"), start, warsaw)
        )
    }

    @Test
    fun collisionWithoutSecondsStartsAtCounterTwo() {
        val base = "2026-12-04_10-00_10-45"

        assertEquals("${base}_2", NameBuilder.resolveCollision(base, setOf(base)))
    }

    @Test
    fun collisionIgnoresExtensionOfExistingFiles() {
        val base = "2026-12-04_10-00_10-45"
        val start = ms(2026, 12, 4, 10, 0, 37)

        val resolved = NameBuilder.resolveCollision(
            base,
            setOf("$base.m4a", "$base.txt", "$base.podsumowanie.md"),
            start,
            warsaw
        )

        assertEquals("${base}_37", resolved)
    }

    @Test
    fun collisionIgnoresCase() {
        val base = "2026-12-04_10-00_10-45 — Plan wyjazdu"
        val start = ms(2026, 12, 4, 10, 0, 37)

        val resolved = NameBuilder.resolveCollision(base, setOf(base.uppercase()), start, warsaw)

        assertEquals("${base}_37", resolved)
    }

    @Test
    fun collapsesWhitespaceAndTrimsTopic() {
        assertEquals("Plan wyjazdu", NameBuilder.sanitizeTopic("  Plan   wyjazdu \n"))
        assertEquals("Plan wyjazdu", NameBuilder.sanitizeTopic("Plan\u00A0wyjazdu"))
    }

    @Test
    fun keepsTimePrefixFromExistingNameWhenTopicChanges() {
        // Godzina z pól spotkania (14-07) różni się o minutę od nazwy plików (14-06).
        val name = NameBuilder.baseNameKeepingTime(
            "2026-12-15_13-36_14-06 — zadbano-catchup",
            ms(2026, 12, 15, 13, 36),
            ms(2026, 12, 15, 14, 7),
            warsaw,
            "Nowy temat"
        )

        assertEquals("2026-12-15_13-36_14-06 — Nowy temat", name)
    }

    @Test
    fun keepingTimeWithoutExistingNameFallsBackToComputed() {
        val name = NameBuilder.baseNameKeepingTime(
            null, ms(2026, 12, 4, 10, 0), ms(2026, 12, 4, 10, 45), warsaw, "Temat"
        )

        assertEquals("2026-12-04_10-00_10-45 — Temat", name)
    }

    @Test
    fun keepingTimeDropsTopicWhenTopicIsBlank() {
        val name = NameBuilder.baseNameKeepingTime(
            "2026-12-15_13-36_14-06 — zadbano-catchup",
            ms(2026, 12, 15, 13, 36),
            ms(2026, 12, 15, 14, 7),
            warsaw,
            "  "
        )

        assertEquals("2026-12-15_13-36_14-06", name)
    }

    @Test
    fun keepingTimeAcceptsCrossDayPrefixAndCounterSuffix() {
        assertEquals(
            "2026-12-04_23-50_2026-12-05_00-15 — Temat",
            NameBuilder.baseNameKeepingTime(
                "2026-12-04_23-50_2026-12-05_00-15 — Stare",
                ms(2026, 12, 4, 23, 50),
                ms(2026, 12, 5, 0, 15),
                warsaw,
                "Temat"
            )
        )
        assertEquals(
            "2026-12-04_10-00_10-45_37 — Temat",
            NameBuilder.baseNameKeepingTime(
                "2026-12-04_10-00_10-45_37",
                ms(2026, 12, 4, 10, 0),
                ms(2026, 12, 4, 10, 45),
                warsaw,
                "Temat"
            )
        )
    }

    @Test
    fun keepingTimeIgnoresGarbageAndFallsBackToComputed() {
        assertEquals(
            "2026-12-04_10-00_10-45 — Temat",
            NameBuilder.baseNameKeepingTime(
                "cokolwiek", ms(2026, 12, 4, 10, 0), ms(2026, 12, 4, 10, 45), warsaw, "Temat"
            )
        )
    }
}
