package pl.teczar.szuflada.data

/**
 * Pliki „obok” tego samego nagrania: `…_15-39_15-39.txt` i `…_15-39_15-39 — druga.txt`.
 *
 * Biblioteka traktuje taki plik jako **inny temat**, więc autołączenie brało ten jednoznaczny
 * i milczało o drugim. Użytkownik chce wtedy wybierać sam („zawsze pytać”), dlatego zamiast
 * cichego wyboru zwracamy listę podobnych nazw.
 */
object TxtDuplicates {

    private val SEPARATORS = listOf(" — ", " - ", " (", "_", " kopia")

    /** Nazwy (bez rozszerzenia) spoza dokładnej nazwy bazowej, które zaczynają się od niej. */
    fun near(base: String, otherBases: List<String>): List<String> {
        if (base.isBlank()) return emptyList()
        return otherBases
            .map { it.trim() }
            .filter { it.isNotEmpty() && it != base }
            .filter { candidate -> SEPARATORS.any { sep -> candidate.startsWith(base + sep) } }
            .distinct()
            .sorted()
    }
}
