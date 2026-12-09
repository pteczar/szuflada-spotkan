package pl.teczar.szuflada.data

import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfShareRulesTest {

    @Test
    fun `PDF jest rozpoznawany po typie i po rozszerzeniu`() {
        assertTrue(PdfShareRules.isPdf("notatka.pdf", null))
        assertTrue(PdfShareRules.isPdf("deck and tomorrow call", "application/pdf"))
        assertTrue(PdfShareRules.isPdf("deck", "application/pdf; charset=binary"))
        assertFalse(PdfShareRules.isPdf("notatka.txt", "text/plain"))
        assertFalse(PdfShareRules.isPdf("zeskanowana-notatka.pdf.gif", null))
    }

    @Test
    fun `pusta nazwa dostaje czytelna nazwe zastepcza`() {
        assertEquals("notatka.pdf", PdfShareRules.cleanFileName(null))
        assertEquals("notatka.pdf", PdfShareRules.cleanFileName("   "))
    }

    @Test
    fun `nazwa bez rozszerzenia dostaje pdf`() {
        assertEquals("deck and tomorrow call.pdf", PdfShareRules.cleanFileName("deck and tomorrow call"))
        assertEquals("Notatka.PDF", PdfShareRules.cleanFileName("Notatka.PDF"))
    }

    @Test
    fun `sciezka dostawcy zostaje zredukowana do nazwy pliku`() {
        assertEquals("notatka.pdf", PdfShareRules.cleanFileName("content://dokumenty/2026/notatka.pdf"))
        assertEquals("notatka.pdf", PdfShareRules.cleanFileName("C:\\Notatki\\notatka.pdf"))
    }

    @Test
    fun `nazwa w magazynie zawiera mid i nie wychodzi z katalogu`() {
        val name = PdfShareRules.storageName("f4935ae1-1234", 1_700_000_000_000)
        assertTrue(name.startsWith("pdf-f4935ae1-1234-"))
        assertTrue(name.endsWith(".pdf"))
        assertFalse(name.contains('/'))
        assertFalse(name.contains('\\'))
    }

    @Test
    fun `sciezka w mid nie pozwala wyjsc z katalogu pdf`() {
        val name = PdfShareRules.storageName("../../etc/passwd", 42)
        assertTrue(name.startsWith("pdf-"))
        assertTrue(name.endsWith("-42.pdf"))
        assertFalse(name.contains('/'))
        assertFalse(name.contains('\\'))
        assertFalse(name.contains(".."))
    }

    @Test
    fun `lista spotkan jest od najnowszego`() {
        val targets = PdfShareRules.orderNewestFirst(
            listOf(
                target("stare", "Stare", 1_000),
                target("nowe", "Nowe", 9_000),
                target("srednie", "Średnie", 5_000)
            )
        )
        assertEquals(listOf("nowe", "srednie", "stare"), targets.map { it.meetingId })
    }

    @Test
    fun `ten sam tytul nie gubi tozsamosci spotkania`() {
        // Dwa spotkania nazwane tak samo — przypisanie musi iść po `mid`, nie po tytule.
        val rows = listOf(
            row(id = "mid-A", topic = "Spotkanie", startUtcMs = 2_000),
            row(id = "mid-B", topic = "Spotkanie", startUtcMs = 1_000)
        )
        val targets = PdfShareRules.targets(rows)
        assertEquals(listOf("mid-A", "mid-B"), targets.map { it.meetingId })
        assertEquals(listOf("Spotkanie", "Spotkanie"), targets.map { it.title })
    }

    @Test
    fun `lista z biblioteki jest zawsze od najnowszego`() {
        val rows = listOf(
            row(id = "stare", topic = "Stare", startUtcMs = 1_000),
            row(id = "nowe", topic = "Nowe", startUtcMs = 9_000)
        )
        assertEquals(listOf("nowe", "stare"), PdfShareRules.targets(rows).map { it.meetingId })
    }

    @Test
    fun `spotkanie z PDF dostaje informacje o istniejacej notatce`() {
        val targets = PdfShareRules.targets(
            listOf(
                row(id = "a", topic = "Z notatką", startUtcMs = 1_000, hasPdf = true, pdfName = "deck.pdf"),
                row(id = "b", topic = "Bez notatki", startUtcMs = 2_000)
            )
        )
        val withPdf = targets.first { it.meetingId == "a" }
        assertTrue(withPdf.hasPdf)
        assertEquals("deck.pdf", withPdf.existingPdfName)
        assertFalse(targets.first { it.meetingId == "b" }.hasPdf)
    }

    @Test
    fun `pytanie o zamiane pojawia sie tylko przy istniejacej notatce`() {
        assertTrue(PdfShareRules.needsReplacePrompt(target("a", "Z PDF", 1_000, hasPdf = true)))
        assertFalse(PdfShareRules.needsReplacePrompt(target("b", "Bez PDF", 1_000)))
    }

    @Test
    fun `potwierdzenie przypisania zawiera plik i spotkanie`() {
        val text = PdfShareRules.confirmText("deck.pdf", target("a", "Poniedziałek", 1_000))
        assertTrue(text.contains("deck.pdf"))
        assertTrue(text.contains("Poniedziałek"))
        assertTrue(text.contains("przypisana"))
    }

    @Test
    fun `zamiana mowi wyraznie o starej notatce`() {
        val text = PdfShareRules.confirmText(
            "nowa.pdf",
            target("a", "Poniedziałek", 1_000, hasPdf = true, pdfName = "stara.pdf")
        )
        assertTrue(text.contains("stara.pdf"))
        assertTrue(text.contains("zastąpi"))
        assertTrue(text.contains("kosza"))
        assertFalse(text.contains("po cichu"))
        assertEquals("Zamienić notatkę PDF?", PdfShareRules.confirmTitle(target("a", "X", 1, hasPdf = true)))
        assertEquals("Przypisać notatkę PDF?", PdfShareRules.confirmTitle(target("a", "X", 1)))
    }

    @Test
    fun `nazwy akcji rozrozniaja przypisanie od zamiany`() {
        assertEquals("Przypisz", PdfShareRules.confirmAction(target("a", "X", 1)))
        assertEquals("Zamień", PdfShareRules.confirmAction(target("a", "X", 1, hasPdf = true)))
    }

    @Test
    fun `komunikat sukcesu nazywa spotkanie`() {
        assertEquals(
            "Notatka PDF przypisana do spotkania „Poniedziałek”.",
            PdfShareRules.successText(target("a", "Poniedziałek", 1_000))
        )
    }

    @Test
    fun `kazdy powod bledu ma polski komunikat`() {
        for (problem in PdfShareProblem.entries) {
            val text = PdfShareRules.problemText(problem)
            assertTrue("Pusty komunikat dla $problem", text.isNotBlank())
            assertTrue("Brak polskich znaków dla $problem: $text", text.any { it in "ąćęłńóśźżĄĆĘŁŃÓŚŹŻ" })
            assertTrue("Komunikat bez kropki dla $problem: $text", text.trim().endsWith("."))
        }
        assertTrue(PdfShareRules.problemText(PdfShareProblem.UNREADABLE).contains("odczytać"))
        assertTrue(PdfShareRules.problemText(PdfShareProblem.REPLACE_FAILED).contains("połączenie"))
    }

    @Test
    fun `rozmiar pliku jest czytelny`() {
        assertEquals("900 B", PdfShareRules.fileSizeText(900))
        assertEquals("2 kB", PdfShareRules.fileSizeText(2_048))
        assertEquals("1,5 MB", PdfShareRules.fileSizeText(1_572_864))
    }

    @Test
    fun `wiersz spotkania ma date godzine i czas trwania`() {
        val target = PdfShareRules.targets(
            listOf(row(id = "a", topic = "Spotkanie", startUtcMs = warsaw("2026-12-08T10:00")))
        ).single()
        assertTrue(target.dateText.contains("2026"))
        assertEquals("10:00–11:00", target.timeText)
        assertEquals("1:00:00", target.durationText)
        assertEquals("${target.dateText} · 10:00–11:00 · 1:00:00", target.metaText)
    }

    private fun warsaw(local: String): Long =
        java.time.LocalDateTime.parse(local)
            .atZone(ZoneId.of("Europe/Warsaw"))
            .toInstant()
            .toEpochMilli()

    private fun row(
        id: String,
        topic: String,
        startUtcMs: Long,
        hasPdf: Boolean = false,
        pdfName: String? = null
    ): MeetingRow {
        val start = Instant.ofEpochMilli(startUtcMs).atZone(ZoneId.of("Europe/Warsaw"))
        return MeetingRow(
            meeting = MeetingEntity(
                id = id,
                accountId = null,
                rootFolderId = null,
                startUtcMs = startUtcMs,
                endUtcMs = startUtcMs + 3_600_000L,
                zoneId = "Europe/Warsaw",
                localStartDate = start.toLocalDate().toString(),
                durationMs = 3_600_000L,
                topic = topic,
                topicMode = "USER",
                interrupted = false,
                createdAt = 0L,
                updatedAt = 0L,
                baseName = "2026-12-08_10-00_11-00 — $topic",
                dayFolderId = null,
                summaryFileId = null
            ),
            resumeMs = 0L,
            hasTxt = false,
            hasPdf = hasPdf,
            audioOnDisk = false,
            audioLocal = false,
            audioPinned = false,
            interrupted = false,
            pdfName = pdfName
        )
    }

    private fun target(
        id: String,
        title: String,
        startUtcMs: Long,
        hasPdf: Boolean = false,
        pdfName: String? = null
    ) = PdfMeetingTarget(
        meetingId = id,
        title = title,
        startUtcMs = startUtcMs,
        dateText = "8 grudnia 2026",
        timeText = "10:00–11:00",
        durationText = "1:00:00",
        hasPdf = hasPdf,
        existingPdfName = pdfName
    )
}
