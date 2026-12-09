package pl.teczar.szuflada.data

import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Testy decyzji A10: trzy tryby nazwy, walidacja, zamiana i konkurencyjne przypisanie.
 * Każdy tryb ma osobny przypadek — nazwa nie może zmienić się bez decyzji użytkownika.
 */
class TxtAssignRulesTest {

    @Test
    fun `TXT jest rozpoznawany po koncowej koncowce i po typie`() {
        assertTrue(TxtAssignRules.isTxt("transkrypt.txt", null))
        assertTrue(TxtAssignRules.isTxt("Notatka.TXT", "text/plain"))
        assertTrue(TxtAssignRules.isTxt("notatka", "text/plain"))
        assertTrue(TxtAssignRules.isTxt("notatka", "text/plain; charset=utf-8"))
        // Ostatnia końcówka decyduje: `.txt.gif` to GIF, nie transkrypt.
        assertFalse(TxtAssignRules.isTxt("zeskanowana-notatka.txt.gif", null))
        assertFalse(TxtAssignRules.isTxt("notatka.pdf", "text/plain"))
        assertFalse(TxtAssignRules.isTxt("notatka", null))
        assertFalse(TxtAssignRules.isTxt(null, null))
    }

    @Test
    fun `nazwa bez koncowki dostaje txt a pusta nazwa zastepcza`() {
        assertEquals("notatka.txt", TxtAssignRules.cleanFileName("notatka", "text/plain"))
        assertEquals("Notatka.TXT", TxtAssignRules.cleanFileName("Notatka.TXT", null))
        assertEquals("transkrypt.txt", TxtAssignRules.cleanFileName(null, null))
        assertEquals("transkrypt.txt", TxtAssignRules.cleanFileName("   ", null))
        // Ścieżka dostawcy nie może wyjść poza nazwę pliku.
        assertEquals("notatka.txt", TxtAssignRules.cleanFileName("content://dokumenty/2026/notatka.txt", null))
    }

    @Test
    fun `tryb taka jak nagranie liczy nazwe z aktualnego tematu`() {
        val target = target(topic = "Remont garażu")
        assertEquals("2026-12-08_10-00_11-00 — Remont garażu.txt", target.suggestedName)
        assertEquals(
            "2026-12-08_10-00_11-00 — Remont garażu.txt",
            TxtAssignRules.resolveName(TxtNameMode.INHERIT, target, "stara.txt", "").fileNameOrNull
        )
    }

    @Test
    fun `zmiana tematu zmienia nazwe w trybie taka jak nagranie`() {
        val before = target(topic = "Remont garażu")
        val after = target(topic = "Budżet 2027")
        assertTrue(before.suggestedName.contains("Remont garażu"))
        assertTrue(after.suggestedName.contains("Budżet 2027"))
        assertFalse(
            TxtAssignRules.resolveName(TxtNameMode.INHERIT, before, "stara.txt", "").fileNameOrNull ==
                TxtAssignRules.resolveName(TxtNameMode.INHERIT, after, "stara.txt", "").fileNameOrNull
        )
    }

    @Test
    fun `tryb wlasna nazwa dopisuje koncowke txt`() {
        val result = TxtAssignRules.resolveName(
            TxtNameMode.CUSTOM,
            target(topic = "Remont"),
            "stara.txt",
            "Rozmowa o budżecie"
        )
        assertEquals(TxtNameResult.Ok("Rozmowa o budżecie.txt"), result)
    }

    @Test
    fun `tryb wlasna nazwa nie dubluje koncowki`() {
        assertEquals(
            TxtNameResult.Ok("Notatka.TXT"),
            TxtAssignRules.customName("Notatka.TXT")
        )
        assertEquals(
            TxtNameResult.Ok("Notatka.txt"),
            TxtAssignRules.customName("  Notatka.txt  ")
        )
    }

    @Test
    fun `pusta wlasna nazwa jest bledem bez podgladu`() {
        assertEquals(TxtNameResult.Empty, TxtAssignRules.customName(""))
        assertEquals(TxtNameResult.Empty, TxtAssignRules.customName("   "))
        // Sama końcówka też nie jest nazwą.
        assertEquals(TxtNameResult.Empty, TxtAssignRules.customName(".txt"))
        assertNull(
            TxtAssignRules.previewName(TxtNameMode.CUSTOM, target(topic = "X"), "stara.txt", " ")
        )
    }

    @Test
    fun `znaki niedozwolone w nazwie sa odrzucane`() {
        val forbidden = listOf('/', '\\', ':', '*', '?', '"', '<', '>', '|')
        for (char in forbidden) {
            val result = TxtAssignRules.customName("Raport${char}2027")
            assertTrue(
                "Znak $char powinien być odrzucony, było: $result",
                result is TxtNameResult.Illegal && result.char == char
            )
        }
        // Znak sterujący (np. nowa linia) też nie przechodzi.
        assertTrue(TxtAssignRules.customName("Raport\n2027") is TxtNameResult.Illegal)
    }

    @Test
    fun `zbyt dluga i zarezerwowana nazwa sa odrzucane`() {
        assertTrue(TxtAssignRules.customName("a".repeat(300)) is TxtNameResult.TooLong)
        assertEquals(TxtNameResult.Reserved, TxtAssignRules.customName("Notatka."))
        assertEquals(TxtNameResult.Reserved, TxtAssignRules.customName(".."))
    }

    @Test
    fun `tryb zachowaj obecna zostawia nazwe pliku bez zmian`() {
        val target = target(topic = "Remont")
        assertEquals(
            TxtNameResult.Ok("2026-11-30_09-31_10-31 — stary transkrypt.TXT"),
            TxtAssignRules.resolveName(
                TxtNameMode.CURRENT,
                target,
                "2026-11-30_09-31_10-31 — stary transkrypt.TXT",
                ""
            )
        )
    }

    @Test
    fun `tryb zachowaj obecna bez nazwy bierze nazwe spotkania`() {
        val target = target(topic = "Remont")
        assertEquals(
            TxtNameResult.Ok(target.suggestedName),
            TxtAssignRules.resolveName(TxtNameMode.CURRENT, target, "  ", "")
        )
    }

    @Test
    fun `spotkanie z transkryptem prosi o zamiane`() {
        val withTxt = target(topic = "Remont", hasTxt = true, txtName = "stary.txt")
        assertTrue(TxtAssignRules.needsReplacePrompt(withTxt))
        assertEquals("Zamienić transkrypt?", TxtAssignRules.confirmTitle(withTxt))
        assertEquals("Zamień", TxtAssignRules.confirmAction(withTxt))
        val text = TxtAssignRules.confirmText("nowy.txt", withTxt)
        assertTrue(text.contains("stary.txt"))
        assertTrue(text.contains("zastąpi"))
        assertTrue(text.contains("pozostanie na Dysku"))
    }

    @Test
    fun `spotkanie bez transkryptu nie pyta o zamiane`() {
        val empty = target(topic = "Remont")
        assertFalse(TxtAssignRules.needsReplacePrompt(empty))
        assertEquals("Przypisać transkrypt?", TxtAssignRules.confirmTitle(empty))
        assertEquals("Przypisz", TxtAssignRules.confirmAction(empty))
        val text = TxtAssignRules.confirmText("nowy.txt", empty)
        assertTrue(text.contains("nowy.txt"))
        assertTrue(text.contains("Remont"))
        assertFalse(text.contains("zastąpi"))
    }

    @Test
    fun `konkurencyjne przypisanie tego samego pliku jest wykrywane`() {
        val assignments = listOf(
            TxtAssignment(meetingId = "mid-A", title = "Poniedziałek", fileId = "plik-1"),
            TxtAssignment(meetingId = "mid-B", title = "Wtorek", fileId = "plik-2")
        )
        val conflict = TxtAssignRules.assignmentElsewhere("plik-1", "mid-C", assignments)
        assertEquals("mid-A", conflict?.meetingId)
        assertEquals("Poniedziałek", conflict?.title)
        // Ten sam plik w tym samym spotkaniu to nie konflikt — to już przypisane miejsce.
        assertNull(TxtAssignRules.assignmentElsewhere("plik-1", "mid-A", assignments))
        assertNull(TxtAssignRules.assignmentElsewhere("plik-3", "mid-A", assignments))
    }

    @Test
    fun `lista spotkan jest od najnowszego jak przy PDF`() {
        val rows = listOf(
            row(id = "stare", topic = "Stare", startUtcMs = 1_000),
            row(id = "nowe", topic = "Nowe", startUtcMs = 9_000),
            row(id = "srednie", topic = "Średnie", startUtcMs = 5_000)
        )
        assertEquals(
            listOf("nowe", "srednie", "stare"),
            TxtAssignRules.targets(rows).map { it.meetingId }
        )
    }

    @Test
    fun `spotkanie z transkryptem pokazuje jego nazwe na liscie`() {
        val targets = TxtAssignRules.targets(
            listOf(
                row(id = "a", topic = "Z TXT", startUtcMs = 1_000, hasTxt = true, txtName = "a.txt"),
                row(id = "b", topic = "Bez TXT", startUtcMs = 2_000)
            )
        )
        val withTxt = targets.first { it.meetingId == "a" }
        assertTrue(withTxt.hasTxt)
        assertEquals("a.txt", withTxt.existingTxtName)
        assertFalse(targets.first { it.meetingId == "b" }.hasTxt)
    }

    @Test
    fun `kazdy powod bledu ma polski komunikat`() {
        for (problem in TxtAssignProblem.entries) {
            val title = TxtAssignRules.problemTitle(problem)
            val text = TxtAssignRules.problemText(problem)
            assertTrue("Pusty tytuł dla $problem", title.isNotBlank())
            assertTrue("Pusty komunikat dla $problem", text.isNotBlank())
            assertTrue(
                "Brak polskich znaków dla $problem: $text",
                text.any { it in "ąćęłńóśźżĄĆĘŁŃÓŚŹŻ" }
            )
            assertTrue("Komunikat bez kropki dla $problem", text.trim().endsWith("."))
        }
    }

    @Test
    fun `brak uprawnien jest jawny i nie udaje sukcesu`() {
        val text = TxtAssignRules.problemText(TxtAssignProblem.NO_PERMISSION)
        assertTrue(text.contains("nie ma prawa"))
        assertTrue(text.contains("Nic nie zostało zmienione"))
        assertFalse(text.contains("zapisano"))

        val folder = TxtAssignRules.problemText(TxtAssignProblem.NO_FOLDER_PERMISSION)
        assertTrue(folder.contains("tylko do odczytu"))
        assertTrue(folder.contains("Nic nie zostało zmienione"))
    }

    @Test
    fun `komunikat sukcesu nazywa plik i spotkanie`() {
        assertEquals(
            "Transkrypt „nowy.txt” przypisany do spotkania „Remont garażu”.",
            TxtAssignRules.successText(target(topic = "Remont garażu"), "nowy.txt")
        )
    }

    @Test
    fun `tryby nazwy maja polskie etykiety`() {
        assertEquals("Taka jak nagranie", TxtNameMode.INHERIT.label)
        assertEquals("Własna nazwa", TxtNameMode.CUSTOM.label)
        assertEquals("Zachowaj obecną", TxtNameMode.CURRENT.label)
        // Etykiety trafiają też do nazwy trybu zapisanej w bazie.
        assertEquals(NameMode.INHERIT, TxtNameMode.INHERIT.toNameMode())
        assertEquals(NameMode.CUSTOM, TxtNameMode.CUSTOM.toNameMode())
        assertEquals(NameMode.CURRENT, TxtNameMode.CURRENT.toNameMode())
    }

    @Test
    fun `rozmiar pliku jest czytelny`() {
        assertEquals("900 B", TxtAssignRules.fileSizeText(900))
        assertEquals("2 kB", TxtAssignRules.fileSizeText(2_048))
        assertEquals("1,5 MB", TxtAssignRules.fileSizeText(1_572_864))
    }

    @Test
    fun `nazwa kopii roboczej nie wychodzi z katalogu txt`() {
        val name = TxtAssignRules.storageName("../../etc/passwd", 42)
        assertTrue(name.startsWith("txt-"))
        assertTrue(name.endsWith("-42.txt"))
        assertFalse(name.contains('/'))
        assertFalse(name.contains('\\'))
        assertFalse(name.contains(".."))
    }

    private fun target(
        topic: String,
        hasTxt: Boolean = false,
        txtName: String? = null
    ): TxtMeetingTarget {
        val meeting = meeting(topic = topic, startUtcMs = warsaw("2026-12-08T10:00"))
        return TxtMeetingTarget(
            meetingId = meeting.id,
            title = topic,
            startUtcMs = meeting.startUtcMs,
            dateText = "8 grudnia 2026",
            timeText = "10:00–11:00",
            durationText = "1:00:00",
            hasTxt = hasTxt,
            existingTxtName = txtName,
            suggestedName = TxtAssignRules.suggestedName(meeting)
        )
    }

    private fun row(
        id: String,
        topic: String,
        startUtcMs: Long,
        hasTxt: Boolean = false,
        txtName: String? = null
    ): MeetingRow {
        return MeetingRow(
            meeting = meeting(topic = topic, startUtcMs = startUtcMs, id = id),
            resumeMs = 0L,
            hasTxt = hasTxt,
            hasPdf = false,
            audioOnDisk = false,
            audioLocal = false,
            audioPinned = false,
            interrupted = false,
            txtName = txtName
        )
    }

    private fun meeting(
        topic: String,
        startUtcMs: Long,
        id: String = "mid-" + topic
    ): MeetingEntity {
        val local = Instant.ofEpochMilli(startUtcMs).atZone(ZoneId.of("Europe/Warsaw"))
        return MeetingEntity(
            id = id,
            accountId = null,
            rootFolderId = null,
            startUtcMs = startUtcMs,
            endUtcMs = startUtcMs + 3_600_000L,
            zoneId = "Europe/Warsaw",
            localStartDate = local.toLocalDate().toString(),
            durationMs = 3_600_000L,
            topic = topic,
            topicMode = "USER",
            interrupted = false,
            createdAt = 0L,
            updatedAt = 0L,
            baseName = null,
            dayFolderId = null,
            summaryFileId = null
        )
    }

    private fun warsaw(local: String): Long =
        java.time.LocalDateTime.parse(local)
            .atZone(ZoneId.of("Europe/Warsaw"))
            .toInstant()
            .toEpochMilli()
}
