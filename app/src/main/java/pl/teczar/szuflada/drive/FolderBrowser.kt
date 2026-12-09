package pl.teczar.szuflada.drive

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import pl.teczar.szuflada.data.Settings
import pl.teczar.szuflada.data.SzufladaDatabase
import java.text.Collator
import java.util.Locale

/** Pozycja drzewa Dysku widoczna w przeglądarce folderów. */
data class FolderEntry(val id: String, val name: String)

/** Jedna strona listy podfolderów; `nextPageToken` null oznacza koniec. */
data class FolderPage(val folders: List<FolderEntry>, val nextPageToken: String?)

/** Wynik sprawdzenia nazwy nowego folderu. */
sealed interface NameCheck {
    data class Ok(val value: String) : NameCheck
    data object Empty : NameCheck
    data object TooLong : NameCheck
    data class Illegal(val char: Char) : NameCheck
    data object Reserved : NameCheck
}

/** Nazwy folderów: reguły wspólne dla walidacji i komunikatów. */
object FolderNames {
    private const val MAX_BYTES = 255
    private val ILLEGAL = charArrayOf('/', '\\', ':', '*', '?', '"', '<', '>', '|')

    fun check(raw: String): NameCheck {
        val value = raw.trim()
        if (value.isEmpty()) return NameCheck.Empty
        if (value.toByteArray(Charsets.UTF_8).size > MAX_BYTES) return NameCheck.TooLong
        if (value == "." || value == ".." || value.endsWith(".")) return NameCheck.Reserved
        value.forEach { char ->
            if (char.code < 32 || ILLEGAL.contains(char)) return NameCheck.Illegal(char)
        }
        return NameCheck.Ok(value)
    }

    fun message(check: NameCheck): String = when (check) {
        is NameCheck.Ok -> ""
        NameCheck.Empty -> "Nazwa nie może być pusta."
        NameCheck.TooLong -> "Nazwa jest za długa (limit 255 bajtów)."
        is NameCheck.Illegal -> "Niedozwolony znak: ${check.char}"
        NameCheck.Reserved -> "Ta nazwa jest zarezerwowana."
    }
}

/** Wynik utworzenia folderu: albo nowy, albo istniejący o tej samej nazwie. */
sealed interface CreateResult {
    data class Created(val folder: FolderEntry) : CreateResult
    data class Conflict(val existing: FolderEntry) : CreateResult
}

/** Ocena folderu przed ustawieniem go jako biblioteki. */
sealed interface RootVerdict {
    data class Ok(val entry: FolderEntry) : RootVerdict
    data class Reject(val message: String) : RootVerdict
}

/**
 * Operacje na drzewie folderów Dysku.
 *
 * Zasady:
 * - nigdy nie tworzymy drugiego folderu o tej samej nazwie w rodzicu — kolizja
 *   wraca do interfejsu jako [CreateResult.Conflict], bez automatycznego „(1)”;
 * - całe „Mój Dysk” nie może być biblioteką, bo foldery dni wylądowałyby
 *   w korzeniu konta (dokładnie ten bałagan, który sprzątaliśmy);
 * - usunięcie folderu jest dozwolone tylko dla pustego, nieodwoływanego
 *   przez żadne spotkanie i po wpisaniu jego nazwy.
 */
class FolderBrowser(
    private val client: DriveClient,
    private val db: SzufladaDatabase,
    private val settings: Settings
) {

    private val createLock = Mutex()

    suspend fun page(parentId: String, pageToken: String? = null): FolderPage {
        val result = client.listFiles(
            query = DriveQuery.build(
                DriveQuery.inParents(parentId),
                DriveQuery.folderOnly(),
                DriveQuery.notTrashed()
            ),
            pageToken = pageToken,
            pageSize = 50,
            orderBy = "name",
            fields = "nextPageToken,files(id,name,mimeType,trashed)"
        )
        val collator = Collator.getInstance(Locale("pl", "PL"))
        val folders = result.files
            .filter { it.isFolder && !it.trashed }
            .map { FolderEntry(it.id, it.name) }
            .sortedWith { a, b -> collator.compare(a.name, b.name) }
        return FolderPage(folders, result.nextPageToken)
    }

    suspend fun create(parentId: String, rawName: String): CreateResult = createLock.withLock {
        val check = FolderNames.check(rawName)
        if (check !is NameCheck.Ok) throw IllegalArgumentException(FolderNames.message(check))
        findByName(parentId, check.value)?.let { return@withLock CreateResult.Conflict(it) }
        val created = client.createFolder(check.value, parentId)
        // Równoległe utworzenie na innym urządzeniu: zostawiamy najstarszy folder,
        // a własny duplikat (jeśli jest nowszy) chowamy do kosza.
        val sameName = listByName(parentId, check.value)
        val canonical = sameName.minByOrNull { it.first }?.second
        if (canonical != null && canonical.id != created.id) {
            runCatching { client.trashFile(created.id) }
            CreateResult.Conflict(FolderEntry(canonical.id, canonical.name))
        } else {
            CreateResult.Created(FolderEntry(created.id, created.name))
        }
    }

    suspend fun verdict(folderId: String): RootVerdict {
        if (folderId == "root") {
            return RootVerdict.Reject(
                "Nie wybieraj całego „Mojego Dysku”. Utwórz folder biblioteki, np. „Szuflada”, " +
                    "inaczej foldery dni pojawią się w korzeniu konta."
            )
        }
        val file = try {
            client.getFile(folderId, "id,name,mimeType,trashed,capabilities/canAddChildren,capabilities/canEdit")
        } catch (e: DriveException) {
            return RootVerdict.Reject(e.message ?: "Nie można sprawdzić folderu.")
        }
        if (!file.isFolder) return RootVerdict.Reject("To nie jest folder.")
        if (file.trashed) return RootVerdict.Reject("Ten folder jest w koszu.")
        if (file.canAddChildren == false) {
            return RootVerdict.Reject("Ten folder jest tylko do odczytu — nie można w nim tworzyć plików.")
        }
        if (file.canAddChildren == null && file.canEdit == false) {
            return RootVerdict.Reject("Brak prawa zapisu w tym folderze. Wskaż inny.")
        }
        if (file.name.matches(Regex("\\d{4}-\\d{2}-\\d{2}"))) {
            return RootVerdict.Reject("To folder dnia. Wybierz folder o poziom wyżej.")
        }
        return RootVerdict.Ok(FolderEntry(file.id, file.name))
    }

    /**
     * Usunięcie folderu z kosza na żądanie człowieka.
     *
     * Właściciel: „jak stworzysz folder w złym miejscu to potem tylko z Google Drive go usuniesz,
     * tak nie może być” — dlatego kasowanie jest dostępne w przeglądarce, ale wyłącznie
     * za świadomym potwierdzeniem: wpisane słowo `delete` **i** zaznaczony checkbox.
     * Folder idzie do kosza Dysku (odwracalnie), razem z zawartością.
     */
    suspend fun trashOnRequest(folderId: String, folderName: String, typedWord: String): TrashResult {
        if (typedWord.trim().lowercase() != "delete") {
            return TrashResult.Refused("Wpisz słowo delete, aby potwierdzić usunięcie.")
        }
        val children = try {
            client.listFiles(
                DriveQuery.build(DriveQuery.inParents(folderId), DriveQuery.notTrashed()),
                pageSize = 100,
                fields = "files(id,name)"
            ).files
        } catch (e: DriveException) {
            return TrashResult.Refused(e.message ?: "Nie można sprawdzić zawartości folderu.")
        }
        return try {
            client.trashFile(folderId)
            TrashResult.Trashed(folderName, children.size)
        } catch (e: DriveException) {
            TrashResult.Refused(e.message ?: "Nie udało się usunąć folderu.")
        }
    }

    /** Ile elementów jest w folderze — do ostrzeżenia w oknie usuwania. */
    suspend fun countChildren(folderId: String): Int? = try {
        client.listFiles(
            DriveQuery.build(DriveQuery.inParents(folderId), DriveQuery.notTrashed()),
            pageSize = 100,
            fields = "files(id,name)"
        ).files.size
    } catch (e: DriveException) {
        null
    }

    /** Zwraca komunikat błędu albo null, gdy folder został przeniesiony do kosza. */
    suspend fun trashIfEmpty(folderId: String, folderName: String, typedName: String): String? {
        if (typedName.trim() != folderName) return "Wpisana nazwa nie zgadza się z „$folderName”."
        val referenced = db.meetingDao().all().any { it.rootFolderId == folderId || it.dayFolderId == folderId }
        if (referenced) return "To spotkanie nadal wskazuje ten folder. Najpierw zmień folder biblioteki."
        val children = try {
            client.listFiles(
                DriveQuery.build(DriveQuery.inParents(folderId), DriveQuery.notTrashed()),
                pageSize = 5,
                fields = "files(id,name)"
            )
        } catch (e: DriveException) {
            return e.message ?: "Nie można sprawdzić zawartości folderu."
        }
        if (children.files.isNotEmpty()) return "Folder nie jest pusty — nie usuwam go."
        return try {
            client.trashFile(folderId)
            null
        } catch (e: DriveException) {
            e.message ?: "Nie udało się usunąć folderu."
        }
    }

    private suspend fun findByName(parentId: String, name: String): FolderEntry? {
        val matches = listByName(parentId, name)
        val oldest = matches.minByOrNull { it.first }?.second ?: return null
        return FolderEntry(oldest.id, oldest.name)
    }

    private suspend fun listByName(parentId: String, name: String): List<Pair<String, DriveFile>> {
        val page = client.listFiles(
            DriveQuery.build(
                DriveQuery.inParents(parentId),
                DriveQuery.nameEquals(name),
                DriveQuery.folderOnly(),
                DriveQuery.notTrashed()
            ),
            pageSize = 20,
            fields = "files(id,name,createdTime,mimeType,trashed)"
        )
        return page.files
            .filter { it.isFolder && !it.trashed && it.name == name }
            .map { (it.createdTime ?: "") to it }
            .sortedBy { it.first }
    }
}

/** Wynik usunięcia folderu na żądanie człowieka. */
sealed interface TrashResult {
    data class Trashed(val name: String, val items: Int) : TrashResult
    data class Refused(val message: String) : TrashResult
}
