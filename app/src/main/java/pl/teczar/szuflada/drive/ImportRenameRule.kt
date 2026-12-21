package pl.teczar.szuflada.drive

/**
 * Czy import z Dysku może nadpisać lokalny temat i nazwę bazową znanego spotkania?
 *
 * Nazwa pliku na Dysku jest wspólnym źródłem prawdy — ale tylko wtedy, gdy nie przegrywa
 * z jawną zmianą, która wciąż czeka w kolejce (`APPLY_TOPIC`). Refresh bywa w locie, gdy
 * użytkownik zapisze nowy temat: plik na Dysku ma jeszcze starą nazwę, a import nadpisywał
 * świeży temat i kolejkowany plan liczył się z cofniętego tematu (rename ginął).
 * Wtedy nie tykamy tematu ani nazwy — najwyżej wskażemy nowy folder dnia.
 */
object ImportRenameRule {

    enum class Decision { APPLY, DAY_FOLDER_ONLY, NONE }

    fun decide(
        pendingRename: Boolean,
        knownBase: String?,
        knownDayFolderId: String?,
        knownTopic: String?,
        remoteBase: String,
        remoteDayFolderId: String?,
        remoteTopic: String?
    ): Decision {
        val baseDiffers = knownBase != remoteBase
        val dayDiffers = knownDayFolderId != remoteDayFolderId
        val topicDiffers = remoteTopic != null && remoteTopic != knownTopic
        if (pendingRename) {
            // Lokalna zmiana nazwy czeka w kolejce — nazwa na Dysku jest jeszcze stara.
            return if (dayDiffers) Decision.DAY_FOLDER_ONLY else Decision.NONE
        }
        return if (baseDiffers || dayDiffers || topicDiffers) Decision.APPLY else Decision.NONE
    }
}
