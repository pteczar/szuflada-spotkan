package pl.teczar.szuflada.drive

import org.junit.Assert.assertEquals
import org.junit.Test

class TopicMergeRuleTest {

    @Test
    fun `nowsza zmiana zdalna wygrywa`() {
        assertEquals(
            TopicMergeRule.Pick.REMOTE,
            TopicMergeRule.decide("Stara", 1_000, "Nowa", 5_000)
        )
    }

    @Test
    fun `nowsza zmiana miejscowa wygrywa`() {
        assertEquals(
            TopicMergeRule.Pick.LOCAL,
            TopicMergeRule.decide("Nowa", 9_000, "Stara", 1_000)
        )
    }

    @Test
    fun `ten sam czas to remis - pyta czlowieka`() {
        assertEquals(
            TopicMergeRule.Pick.ASK,
            TopicMergeRule.decide("Moja", 5_000, "Inna", 5_000)
        )
    }

    @Test
    fun `roznica w tolerancji to remis`() {
        assertEquals(
            TopicMergeRule.Pick.ASK,
            TopicMergeRule.decide("Moja", 6_500, "Inna", 5_000)
        )
    }

    @Test
    fun `roznica ponad tolerancja rozstrzyga`() {
        assertEquals(
            TopicMergeRule.Pick.LOCAL,
            TopicMergeRule.decide("Moja", 7_100, "Inna", 5_000)
        )
        assertEquals(
            TopicMergeRule.Pick.REMOTE,
            TopicMergeRule.decide("Moja", 5_000, "Inna", 7_100)
        )
    }

    @Test
    fun `puste pole to brak zdania`() {
        assertEquals(TopicMergeRule.Pick.REMOTE, TopicMergeRule.decide(null, 9_000, "Inna", 1_000))
        assertEquals(TopicMergeRule.Pick.LOCAL, TopicMergeRule.decide("Moja", 1_000, "  ", 9_000))
        assertEquals(TopicMergeRule.Pick.LOCAL, TopicMergeRule.decide(null, 1_000, null, 9_000))
    }

    @Test
    fun `ta sama nazwa nie jest sporem`() {
        assertEquals(
            TopicMergeRule.Pick.LOCAL,
            TopicMergeRule.decide("Ta sama", 5_000, "Ta sama", 50_000)
        )
    }

    @Test
    fun `obie strony zmienily - pyta czlowieka`() {
        assertEquals(
            TopicMergeRule.Pick.ASK,
            TopicMergeRule.decideWithBase("Baza", "Moja", 9_000, "Inna", 1_000)
        )
    }

    @Test
    fun `tylko zdalna zmiana wygrywa`() {
        assertEquals(
            TopicMergeRule.Pick.REMOTE,
            TopicMergeRule.decideWithBase("Baza", "Baza", 1_000, "Inna", 9_000)
        )
    }

    @Test
    fun `tylko miejscowa zmiana wygrywa`() {
        assertEquals(
            TopicMergeRule.Pick.LOCAL,
            TopicMergeRule.decideWithBase("Baza", "Moja", 1_000, "Baza", 9_000)
        )
    }

    @Test
    fun `brak punktu odniesienia wraca do reguly czasu`() {
        assertEquals(
            TopicMergeRule.Pick.REMOTE,
            TopicMergeRule.decideWithBase(null, "Moja", 1_000, "Inna", 9_000)
        )
        assertEquals(
            TopicMergeRule.Pick.ASK,
            TopicMergeRule.decideWithBase(null, "Moja", 5_000, "Inna", 5_000)
        )
    }

    @Test
    fun `miejscowa zmiana ponad zdalna wygrywa mimo starszego czasu`() {
        // Sedno: liczy sie zmiana wobec bazy, nie to, kto ma nowszy zegar.
        assertEquals(
            TopicMergeRule.Pick.LOCAL,
            TopicMergeRule.decideWithBase("Baza", "Moja", 1_000, "Baza", 9_000)
        )
    }

    @Test
    fun `zalegla miejscowa zmiana i zdalna odbiegajaca od bazy to spor`() {
        assertEquals(
            TopicMergeRule.Pick.ASK,
            TopicMergeRule.decideWithBase(
                "Baza", "Moja", 9_000, "Inna", 1_000, localDirty = true, baseUpdatedAtMs = 500
            )
        )
    }

    @Test
    fun `zalegla miejscowa zmiana bez ruchu zdalnego wygrywa bez sporu`() {
        assertEquals(
            TopicMergeRule.Pick.LOCAL,
            TopicMergeRule.decideWithBase(
                "Baza", "Moja", 1_000, "Baza", 9_000, localDirty = true, baseUpdatedAtMs = 500
            )
        )
    }

    @Test
    fun `zalegla zmiana bez bazy wraca do reguly czasu`() {
        assertEquals(
            TopicMergeRule.Pick.REMOTE,
            TopicMergeRule.decideWithBase(
                null, "Moja", 1_000, "Inna", 9_000, localDirty = true, baseUpdatedAtMs = 500
            )
        )
    }

    @Test
    fun `zalegla zmiana kontra starszy dokument nie jest sporem`() {
        // Punkt odniesienia bywa zanieczyszczony (baseTs = nasz czas), ale dokument na Dysku
        // jest starszy — wtedy wygrywa miejscowa zmiana, bez straszenia konfliktem.
        assertEquals(
            TopicMergeRule.Pick.LOCAL,
            TopicMergeRule.decideWithBase(
                "Moja", "Moja", 9_000, "Inna", 1_000, localDirty = true, baseUpdatedAtMs = 9_000
            )
        )
    }

    @Test
    fun `dokument starszy od bazy nie wygrywa z miejscowa zmiana`() {
        assertEquals(
            TopicMergeRule.Pick.LOCAL,
            TopicMergeRule.decideWithBase(
                "Baza", "Moja2", 9_000, "Zalegla", 1_000, localDirty = true, baseUpdatedAtMs = 5_000
            )
        )
    }
}
