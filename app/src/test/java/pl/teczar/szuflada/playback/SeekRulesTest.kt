package pl.teczar.szuflada.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SeekRulesTest {

    @Test
    fun `plus pietnascie w nagraniu dwunastosekundowym laduje sekunde przed koncem`() {
        val r = SeekRules.forward(positionMs = 0, durationMs = 12_000)
        assertEquals(SeekRules.Result.Move(11_000), r)
    }

    @Test
    fun `skok nie ustawia pozycji dokladnie na koncu`() {
        // Pozycja równa długości kończy strumień i odtwarzacz wraca do zera — to wyglądało
        // jak cofnięcie nagrania po kliknięciu +15 s.
        val r = SeekRules.forward(5_000, 12_000) as SeekRules.Result.Move
        assertTrue("nie może trafić w sam koniec", r.toMs < 12_000)
    }

    @Test
    fun `plus pietnascie nigdy nie wychodzi za dlugosc`() {
        var pos = 0L
        repeat(6) {
            when (val r = SeekRules.forward(pos, 12_000)) {
                is SeekRules.Result.Move -> pos = r.toMs
                else -> {}
            }
            assertTrue("pozycja $pos przekroczyła długość", pos < 12_000)
        }
        assertEquals(11_000L, pos)
        assertEquals(SeekRules.Result.AtEnd(12_000), SeekRules.forward(pos, 12_000))
    }

    @Test
    fun `na koncu mowimy ze to koniec a nie przesuwamy`() {
        assertEquals(SeekRules.Result.AtEnd(12_000), SeekRules.forward(12_000, 12_000))
        assertEquals(SeekRules.Result.AtEnd(12_000), SeekRules.forward(11_000, 12_000))
    }

    @Test
    fun `minus pietnascie na starcie mowi ze to poczatek`() {
        assertEquals(SeekRules.Result.AtStart, SeekRules.backward(0, 60_000))
    }

    @Test
    fun `minus pietnascie nie schodzi ponizej zera`() {
        assertEquals(SeekRules.Result.Move(0), SeekRules.backward(7_000, 60_000))
    }

    @Test
    fun `skoki dzialaja w nagraniu dluzszym niz krok`() {
        assertEquals(SeekRules.Result.Move(45_000), SeekRules.forward(30_000, 90_000))
        assertEquals(SeekRules.Result.Move(15_000), SeekRules.backward(30_000, 90_000))
    }

    @Test
    fun `nieznana dlugosc nie pozwala skakac`() {
        assertEquals(SeekRules.Result.UnknownDuration, SeekRules.forward(0, 0))
    }

    @Test
    fun `krok rowny dlugosci nagrania tez nie trafia w sam koniec`() {
        assertEquals(SeekRules.Result.Move(14_000), SeekRules.forward(0, 15_000))
    }
}
