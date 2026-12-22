package pl.teczar.szuflada.call

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Tryb długożyjący (#22): sesja jednej rozmowy to katalog `live_<czas>`, domknięty znacznikiem
 * `audio.done`, a katalog sterujący (`live.control`) nie jest nagraniem. Testuje pomocnicze
 * funkcje importera i uzbrajacza bez Androida.
 */
class LongLiveSessionTest {

    private fun tempDir(): File = Files.createTempDirectory("szuflada-live").toFile()

    @Test
    fun `a long lived session name still gives the call start time`() {
        val expected = LocalDateTime.of(2026, 12, 22, 21, 45, 6)
            .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        assertEquals(expected, CallImporter.startedAtOf("live_20261222_214506", 0L))
    }

    @Test
    fun `the meeting id of a long lived session stays stable`() {
        assertEquals("call-live_20261222_214506", CallImporter.meetingIdFor("live_20261222_214506"))
    }

    @Test
    fun `a closed long lived session without audio becomes junk after an hour`() {
        val dir = File(tempDir(), "live_20261222_214506")
        dir.mkdirs()
        File(dir, "daemon.log").writeText("SOURCE 4\n")
        File(dir, "audio.done").createNewFile()
        val old = System.currentTimeMillis() - 2 * 60 * 60 * 1000L
        dir.listFiles()!!.forEach { it.setLastModified(old) }
        assertTrue(CallImporter.isEmptySessionJunk(dir))
    }

    @Test
    fun `a session still being written is never junk`() {
        val dir = File(tempDir(), "live_20261222_215000")
        dir.mkdirs()
        File(dir, "daemon.log").writeText("SOURCE 4\n")
        File(dir, "audio.active").createNewFile()
        val old = System.currentTimeMillis() - 2 * 60 * 60 * 1000L
        dir.listFiles()!!.forEach { it.setLastModified(old) }
        assertFalse(CallImporter.isEmptySessionJunk(dir))
    }

    @Test
    fun `a stale live session is closed so the importer picks the call up`() {
        val root = tempDir()
        val dir = File(root, "live_20261222_214506")
        dir.mkdirs()
        File(dir, "audio.active").createNewFile()
        File(dir, "audio.pcm").writeBytes(ByteArray(16))
        CallArmer.recoverStaleLiveSessions(root)
        assertFalse(File(dir, "audio.active").exists())
        assertTrue(File(dir, "audio.done").exists())
    }

    @Test
    fun `old control directories are removed but the current one stays`() {
        val root = tempDir()
        val old = File(root, "20261222_210000").apply { mkdirs() }
        File(old, CallArmer.LIVE_CONTROL).createNewFile()
        val keep = File(root, "20261222_220000").apply { mkdirs() }
        File(keep, CallArmer.LIVE_CONTROL).createNewFile()
        val call = File(root, "live_20261222_214506").apply { mkdirs() }
        File(call, "audio.done").createNewFile()
        CallArmer.cleanupControlDirs(root, keep)
        assertFalse(old.exists())
        assertTrue(keep.exists())
        assertTrue(call.exists())
    }

    @Test
    fun `a segment broadcast line is not the daemon saying done`() {
        // Po pierwszej rozmowie log kontrolny ma linię z `CALL_SEGMENT_DONE at=…` — zawiera
        // `DONE ` i kiedyś kończyło to pętlę „Zatrzymaj” od razu, zanim demon zobaczył audio.stop.
        assertFalse(
            CallArmer.daemonDone(
                "BROADCAST pl.teczar.szuflada.CALL_SEGMENT_DONE at=23:22:44\n" +
                    "TICK bytes=0 ms=0 peak=0 window=0 at=23:23:10 live=idle"
            )
        )
    }

    @Test
    fun `the real exit lines count as done`() {
        assertTrue(CallArmer.daemonDone("TICK bytes=0 ms=0\nDONE live at=23:23:21"))
        assertTrue(CallArmer.daemonDone("DONE bytes=1680000 wav=1680000 voipBytes=0 wall_ms=17000"))
    }
}
