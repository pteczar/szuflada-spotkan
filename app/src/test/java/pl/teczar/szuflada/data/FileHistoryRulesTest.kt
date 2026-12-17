package pl.teczar.szuflada.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FileHistoryRulesTest {

    private fun row(
        role: String = "TXT",
        id: String? = "f1",
        version: String? = "1",
        name: String? = "a.txt"
    ) = MeetingFileEntity(
        meetingId = "m1",
        role = role,
        driveFileId = id,
        parentId = null,
        version = version,
        sizeBytes = 10,
        sha256 = null,
        localPath = null,
        nameMode = "CURRENT",
        displayName = name,
        linkedAt = 1,
        verifiedAt = null,
        origin = "DRIVE",
        absent = false
    )

    private fun hist(
        role: String = "TXT",
        fid: String = "f1",
        ver: String? = "1",
        at: Long = 100,
        id: Long = 0
    ) = MeetingFileHistoryEntity(
        id = id,
        meetingId = "m1",
        role = role,
        driveFileId = fid,
        name = "n",
        version = ver,
        sizeBytes = 10,
        replacedAt = at
    )

    @Test
    fun `wpis bez id pliku nie trafia do historii`() {
        assertNull(FileHistoryRules.entryFor(row(id = null), 5L))
        assertEquals("f1", FileHistoryRules.entryFor(row(), 5L)?.driveFileId)
    }

    @Test
    fun `append dodaje wpis i odrzuca duplikat`() {
        val a = hist(fid = "f1", at = 100)
        val b = hist(fid = "f2", at = 200)
        val list = FileHistoryRules.append(listOf(a), b)
        assertEquals(listOf("f1", "f2"), list.map { it.driveFileId })
        assertEquals(list, FileHistoryRules.append(list, b))
    }

    @Test
    fun `append trzyma limit na role i zostawia najnowsze`() {
        val existing = (1..3).map { hist(fid = "f$it", at = it.toLong() * 10) }
        val out = FileHistoryRules.append(existing, hist(fid = "f4", at = 40), cap = 3)
        assertEquals(listOf("f2", "f3", "f4"), out.map { it.driveFileId })
    }

    @Test
    fun `nowa wersja tego samego pliku to osobny wpis`() {
        val out = FileHistoryRules.append(
            listOf(hist(fid = "f1", ver = "1", at = 100)),
            hist(fid = "f1", ver = "2", at = 200)
        )
        assertEquals(2, out.size)
        assertTrue(FileHistoryRules.contentChanged("1", "2", oldSize = 10, newSize = 12))
        assertFalse(FileHistoryRules.contentChanged("1", "2", oldSize = 10, newSize = 10))
        assertFalse(FileHistoryRules.contentChanged("1", "1", oldSize = 10, newSize = 12))
    }

    @Test
    fun `uzycie wpisu usuwa go z historii i dopisuje dotychczas aktywny plik`() {
        val old = hist(id = 7, fid = "f1", at = 100)
        val out = FileHistoryRules.afterReuse(listOf(old), old, row(id = "f2", name = "nowy.txt"), 300)
        assertEquals(1, out.size)
        assertEquals("f2", out[0].driveFileId)
        assertEquals(300L, out[0].replacedAt)
    }

    @Test
    fun `uzycie bez wczesniejszego aktywnego pliku tylko usuwa wpis`() {
        val old = hist(id = 7, fid = "f1")
        assertTrue(FileHistoryRules.afterReuse(listOf(old), old, null, 300).isEmpty())
    }
}
