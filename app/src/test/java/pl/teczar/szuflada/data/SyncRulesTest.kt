package pl.teczar.szuflada.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Jedna akcja naprawcza i zasada „nie ma nigdzie, to go nie ma”. */
class SyncRulesTest {

    @Test fun `obie kopie - brak akcji`() {
        assertEquals(RepairAction.NONE, SyncRules.repair(hasLocal = true, hasDrive = true))
    }

    @Test fun `tylko lokalnie - wysylka na Dysk`() {
        assertEquals(RepairAction.UPLOAD, SyncRules.repair(hasLocal = true, hasDrive = false))
        assertEquals("Wyślij na Dysk", SyncRules.label(RepairAction.UPLOAD))
    }

    @Test fun `tylko na Dysku - pobranie na urzadzenie`() {
        assertEquals(RepairAction.DOWNLOAD, SyncRules.repair(hasLocal = false, hasDrive = true))
        assertEquals("Pobierz na urządzenie", SyncRules.label(RepairAction.DOWNLOAD))
    }

    @Test fun `brak obu kopii - zadnej akcji naprawczej`() {
        assertEquals(RepairAction.NONE, SyncRules.repair(hasLocal = false, hasDrive = false))
    }

    @Test fun `wpis bez zadnej kopii jest ukrywany`() {
        assertTrue(SyncRules.shouldHide(hasLocal = false, hasDrive = false, deletedHere = false))
    }

    @Test fun `usuniete tylko tutaj nie jest ukrywane automatycznie`() {
        assertFalse(SyncRules.shouldHide(hasLocal = false, hasDrive = true, deletedHere = true))
    }

    @Test fun `jest kopii lokalna - nie ukrywamy`() {
        assertFalse(SyncRules.shouldHide(hasLocal = true, hasDrive = false, deletedHere = false))
    }
}
