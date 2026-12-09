package pl.teczar.szuflada.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TxtDuplicatesTest {

    private val base = "2026-12-09_15-39_15-39"

    @Test
    fun `dopiski po myslniku i nawiasie sa podobne`() {
        val near = TxtDuplicates.near(
            base,
            listOf(base, "$base — druga", "$base (1)", "$base - kopia")
        )
        assertEquals(listOf("$base (1)", "$base - kopia", "$base — druga").sorted(), near)
    }

    @Test
    fun `dokladna nazwa nie jest duplikatem sama dla siebie`() {
        assertTrue(TxtDuplicates.near(base, listOf(base)).isEmpty())
    }

    @Test
    fun `nazwa z dowolnym dopiskiem po separatorze jest podobna`() {
        // Nie da się odróżnić „— druga” od „— inny temat” po nazwie, więc oba traktujemy
        // jako podobne i pytamy człowieka, zamiast zgadywać.
        val near = TxtDuplicates.near(base, listOf("$base — inny temat"))
        assertEquals(listOf("$base — inny temat"), near)
    }

    @Test
    fun `zupelnie inna nazwa to nie duplikat`() {
        assertTrue(TxtDuplicates.near(base, listOf("Rozmowa o budzecie", "surowa-nazwa")).isEmpty())
    }

    @Test
    fun `pusta nazwa bazowa nic nie zwraca`() {
        assertTrue(TxtDuplicates.near("", listOf("$base — druga")).isEmpty())
    }

    @Test
    fun `prawdziwe nazwy z dysku sa rozpoznane`() {
        val real = "2026-12-09_16-41_16-41"
        val near = TxtDuplicates.near(real, listOf(real, "$real — druga", "${real}_v2"))
        assertEquals(listOf("$real — druga", "${real}_v2").sorted(), near)
    }

    @Test
    fun `duplikaty nie powtarzaja sie`() {
        val near = TxtDuplicates.near(base, listOf("$base — druga", "$base — druga"))
        assertEquals(listOf("$base — druga"), near)
    }
}
