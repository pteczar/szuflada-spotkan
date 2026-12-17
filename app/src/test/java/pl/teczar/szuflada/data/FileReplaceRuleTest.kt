package pl.teczar.szuflada.data

import org.junit.Assert.assertEquals
import org.junit.Test

class FileReplaceRuleTest {

    @Test
    fun `brak wiersza w roli - podpinamy`() {
        assertEquals(FileReplaceRule.Mode.LINK, FileReplaceRule.decide(null, false, "new"))
    }

    @Test
    fun `ten sam plik - nic nie zmieniamy`() {
        assertEquals(FileReplaceRule.Mode.KEEP, FileReplaceRule.decide("a", false, "a"))
    }

    @Test
    fun `stary plik zniknal z folderu - nowy przejmuje role`() {
        assertEquals(FileReplaceRule.Mode.REPLACE, FileReplaceRule.decide("old", true, "new"))
    }

    @Test
    fun `stary plik nadal w folderze - pyta czlowiek`() {
        assertEquals(FileReplaceRule.Mode.ASK, FileReplaceRule.decide("old", false, "new"))
    }
}
