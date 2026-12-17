package pl.teczar.szuflada.drive

import org.junit.Assert.assertEquals
import org.junit.Test

class BaseNameMergeTest {

    @Test
    fun `zgodna nazwa zostaje bez zmian`() {
        val chosen = "2026-12-15_13-36_14-06 — zadbano-catchup"
        assertEquals(
            chosen,
            BaseNameMerge.reconcile(chosen, "zadbano-catchup", listOf(chosen, chosen))
        )
    }

    @Test
    fun `stara nazwa bez tematu ustępuje tej zgodnej z tematem`() {
        val old = "2026-12-15_13-36_14-06"
        val fixed = "2026-12-15_13-36_14-06 — zadbano-catchup"
        assertEquals(
            fixed,
            BaseNameMerge.reconcile(old, "zadbano-catchup", listOf(fixed, old))
        )
    }

    @Test
    fun `brak zgodnego kandydata zostawia wybrana nazwe`() {
        val old = "2026-12-15_13-36_14-06"
        assertEquals(old, BaseNameMerge.reconcile(old, "zadbano-catchup", listOf(old, null)))
    }

    @Test
    fun `brak tematu nic nie zmienia`() {
        val old = "2026-12-15_13-36_14-06"
        assertEquals(old, BaseNameMerge.reconcile(old, null, listOf("x — y")))
        assertEquals(old, BaseNameMerge.reconcile(old, " ", listOf("x — y")))
    }
}
