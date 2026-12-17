package pl.teczar.szuflada.drive

import pl.teczar.szuflada.text.NameBuilder

/**
 * Uzgadnia nazwę bazową z tematem po scaleniu stanu.
 *
 * Dokument stanu może trzymać nazwę sprzed nadania tematu (np. `2026-12-15_13-36_14-06`),
 * a import odczytał już właściwą z nazwy pliku na Dysku (`… — zadbano-catchup`). Zamiast cofać
 * dobrą nazwę, wybieramy kandydata, którego część po „ — ” zgadza się z tematem.
 */
object BaseNameMerge {

    fun reconcile(chosen: String?, mergedTopic: String?, candidates: List<String?>): String? {
        if (mergedTopic.isNullOrBlank()) return chosen
        if (chosen != null && NameBuilder.topicFromBase(chosen) == mergedTopic) return chosen
        return candidates.firstOrNull { it != null && NameBuilder.topicFromBase(it) == mergedTopic } ?: chosen
    }
}
