package pl.teczar.szuflada.call

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Parser `dumpsys audio` na prawdziwym wyjściu z moto g200 5G. Rozmowa VoIP rozpoznawana po tym,
 * że obca aplikacja trzyma mikrofon; asystent Google (`HOTWORD`) i my sami musimy być odfiltrowani,
 * inaczej „rozmowa" nigdy by się nie kończyła.
 */
class VoipPresenceTest {

    private val self = "com.android.shell"

    private fun dump(vararg blocks: String) = blocks.joinToString("\n")

    private fun block(riid: Int, active: Boolean, source: String, pkg: String) = """
        riid $riid; active? ${if (active) "true" else "false"}
          session:473 -- source client=$source, dev=1ch 48000Hz ENCODING_PCM_16BIT -- uid:2000 -- patch:76 -- pack:$pkg -- silenced:false -- effects client=, dev=
    """.trimIndent()

    @Test
    fun `whatsapp holding the microphone is a call`() {
        val text = dump(
            block(551, true, "VOICE_CALL", self),
            block(552, true, "VOICE_COMMUNICATION", "com.whatsapp")
        )
        val found = VoipPresence.findOtherCall(text, self)
        assertEquals("com.whatsapp", found?.pkg)
        assertEquals("VOICE_COMMUNICATION", found?.source)
    }

    @Test
    fun `our own recorder is never the other side`() {
        val text = dump(block(551, true, "VOICE_CALL", self))
        assertNull(VoipPresence.findOtherCall(text, self))
    }

    @Test
    fun `hotword from the assistant is not a call`() {
        val text = dump(
            block(383, true, "HOTWORD", "com.google.android.googlequicksearchbox"),
            block(551, false, "VOICE_CALL", self)
        )
        assertNull(VoipPresence.findOtherCall(text, self))
    }

    @Test
    fun `inactive recorder does not count`() {
        val text = dump(block(552, false, "VOICE_COMMUNICATION", "com.whatsapp"))
        assertNull(VoipPresence.findOtherCall(text, self))
    }

    @Test
    fun `voice recognition does not count`() {
        val text = dump(block(600, true, "VOICE_RECOGNITION", "com.google.android.tts"))
        assertNull(VoipPresence.findOtherCall(text, self))
    }

    @Test
    fun `telegram call counts`() {
        val text = dump(block(700, true, "VOICE_COMMUNICATION", "org.telegram.messenger"))
        assertEquals("org.telegram.messenger", VoipPresence.findOtherCall(text, self)?.pkg)
    }

    @Test
    fun `plain microphone is not a call`() {
        // Asystent i notatki głosowe biorą mikrofon, ale to nie rozmowa. Ten przypadek dał
        // fałszywy wpis „Jedna strona” 13 grudnia o 01:00.
        val text = dump(
            block(700, true, "MIC", "com.google.android.googlequicksearchbox"),
            block(701, true, "MIC", "com.whatsapp")
        )
        assertNull(VoipPresence.findOtherCall(text, self))
    }

    @Test
    fun `empty or broken dump gives nothing`() {
        assertNull(VoipPresence.findOtherCall("", self))
        assertNull(VoipPresence.findOtherCall("RecordActivityMonitor dump time: 12:43:16 AM", self))
    }
}
