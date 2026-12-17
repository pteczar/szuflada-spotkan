package pl.teczar.szuflada.drive

import org.junit.Assert.assertEquals
import org.junit.Test

class LocalCacheNamesTest {

    @Test
    fun `wersja z Dysku jest czescia klucza`() {
        assertEquals("fid123.7.txt", LocalCacheNames.forContent("fid123", "7", 500, "txt"))
        assertEquals("fid123.7.pdf", LocalCacheNames.forContent("fid123", "7", 500, "pdf"))
    }

    @Test
    fun `nowa wersja daje nowa nazwe - stara kopia nie jest uzywana`() {
        val before = LocalCacheNames.forContent("fid", "3", 500, "txt")
        val after = LocalCacheNames.forContent("fid", "4", 500, "txt")
        assertEquals(false, before == after)
    }

    @Test
    fun `brak wersji - klucz z rozmiaru`() {
        assertEquals("fid.1234.txt", LocalCacheNames.forContent("fid", null, 1234, "txt"))
        assertEquals("fid.1234.txt", LocalCacheNames.forContent("fid", " ", 1234, "txt"))
        assertEquals("fid.1234.txt", LocalCacheNames.forContent("fid", "-", 1234, "txt"))
    }

    @Test
    fun `znaki spoza zbioru bezpiecznego sa zamieniane`() {
        assertEquals("fid.2026_12_17x.txt", LocalCacheNames.forContent("fid", "2026/12/17x", 10, "txt"))
    }
}
