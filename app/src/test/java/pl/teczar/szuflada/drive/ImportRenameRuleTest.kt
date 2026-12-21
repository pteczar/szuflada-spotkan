package pl.teczar.szuflada.drive

import org.junit.Assert.assertEquals
import org.junit.Test
import pl.teczar.szuflada.data.MeetingEntity
import pl.teczar.szuflada.data.TopicMode

class ImportRenameRuleTest {

    private val oldBase = "2026-12-21_16-23_16-31 — Lina Sokol"
    private val newBase = "2026-12-21_16-23_16-31 — Lina Sokol potrzebuję omówić"
    private val day = "day-1"

    @Test
    fun `wisząca zmiana nazwy nie jest cofana przez import`() {
        // Fixture z logu: DB ma nowy temat, na Dysku jeszcze stara nazwa.
        val decision = ImportRenameRule.decide(
            pendingRename = true,
            knownBase = newBase,
            knownDayFolderId = day,
            knownTopic = "Lina Sokol potrzebuję omówić",
            remoteBase = oldBase,
            remoteDayFolderId = day,
            remoteTopic = "Lina Sokol"
        )
        assertEquals(ImportRenameRule.Decision.NONE, decision)
    }

    @Test
    fun `wisząca zmiana nazwy nadal przyjmuje nowy folder dnia`() {
        val decision = ImportRenameRule.decide(
            pendingRename = true,
            knownBase = newBase,
            knownDayFolderId = "stary-dzien",
            knownTopic = "Lina Sokol potrzebuję omówić",
            remoteBase = oldBase,
            remoteDayFolderId = day,
            remoteTopic = "Lina Sokol"
        )
        assertEquals(ImportRenameRule.Decision.DAY_FOLDER_ONLY, decision)
    }

    @Test
    fun `bez wiszacej zmiany import przejmuje nazwe z Dysku`() {
        // Druga strona przemianowała — kolejka pusta, więc nazwa z pliku wygrywa.
        val decision = ImportRenameRule.decide(
            pendingRename = false,
            knownBase = oldBase,
            knownDayFolderId = day,
            knownTopic = "Lina Sokol",
            remoteBase = newBase,
            remoteDayFolderId = day,
            remoteTopic = "Lina Sokol potrzebuję omówić"
        )
        assertEquals(ImportRenameRule.Decision.APPLY, decision)
    }

    @Test
    fun `bez wiszacej zmiany sam temat z nazwy pliku wystarcza do importu`() {
        val decision = ImportRenameRule.decide(
            pendingRename = false,
            knownBase = oldBase,
            knownDayFolderId = day,
            knownTopic = "inny temat",
            remoteBase = oldBase,
            remoteDayFolderId = day,
            remoteTopic = "Lina Sokol"
        )
        assertEquals(ImportRenameRule.Decision.APPLY, decision)
    }

    @Test
    fun `zgodny wpis nic nie zmienia`() {
        val decision = ImportRenameRule.decide(
            pendingRename = false,
            knownBase = oldBase,
            knownDayFolderId = day,
            knownTopic = "Lina Sokol",
            remoteBase = oldBase,
            remoteDayFolderId = day,
            remoteTopic = "Lina Sokol"
        )
        assertEquals(ImportRenameRule.Decision.NONE, decision)
    }

    @Test
    fun `nazwa bazowa liczy sie z tematu takze dla starego wpisu MANUAL`() {
        val meeting = meeting(
            topic = "Lina Sokol potrzebuję omówić",
            topicMode = DriveNames.LEGACY_TOPIC_MODE,
            baseName = oldBase
        )
        assertEquals(newBase, DriveNames.baseNameFor(meeting))
    }

    @Test
    fun `nazwa bazowa dla USER liczy sie z tematu`() {
        val meeting = meeting(
            topic = "Lina Sokol potrzebuję omówić",
            topicMode = TopicMode.USER.name,
            baseName = oldBase
        )
        assertEquals(newBase, DriveNames.baseNameFor(meeting))
    }

    @Test
    fun `bez tematu nazwa bazowa zostaje zapamietana`() {
        val meeting = meeting(topic = null, topicMode = TopicMode.NONE.name, baseName = oldBase)
        assertEquals(oldBase, DriveNames.baseNameFor(meeting))
    }

    private fun meeting(topic: String?, topicMode: String, baseName: String) = MeetingEntity(
        id = "call-20261221_161016",
        accountId = "acc",
        rootFolderId = "root",
        startUtcMs = 1797860580000L,
        endUtcMs = 1797861060000L,
        zoneId = "Europe/Warsaw",
        localStartDate = "2026-12-21",
        durationMs = 480000L,
        topic = topic,
        topicMode = topicMode,
        interrupted = false,
        createdAt = 0L,
        updatedAt = 0L,
        baseName = baseName,
        dayFolderId = day,
        summaryFileId = null
    )
}
