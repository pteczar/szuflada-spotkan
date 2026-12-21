package pl.teczar.szuflada.drive

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.text.Normalizer
import java.util.Locale

/** Typy MIME używane przez moduł. */
object DriveMime {
    const val FOLDER = "application/vnd.google-apps.folder"
    const val SHORTCUT = "application/vnd.google-apps.shortcut"
    const val JSON = "application/json"
    const val M4A = "audio/mp4"
    const val TXT = "text/plain"
    const val PDF = "application/pdf"
    const val MARKDOWN = "text/markdown"

    fun forRole(role: String): String = when (role) {
        "AUDIO" -> M4A
        "TXT" -> TXT
        "PDF" -> PDF
        "SUMMARY" -> MARKDOWN
        else -> "application/octet-stream"
    }
}

/** Rodzaj pliku rozpoznany po MIME i po końcowym rozszerzeniu nazwy. */
enum class DriveEntryKind {
    AUDIO, TXT, PDF, SUMMARY, FOLDER, OTHER;

    companion object {
        fun of(file: DriveFile): DriveEntryKind {
            if (file.isFolder) return FOLDER
            if (file.isGoogleNative || file.isShortcut) return OTHER
            val name = Normalizer.normalize(file.name, Normalizer.Form.NFC)
            if (name.endsWith(".podsumowanie.md", ignoreCase = true)) return SUMMARY
            return when (file.extension) {
                "m4a", "aac", "mp4", "wav", "opus" -> AUDIO
                "txt" -> TXT
                "pdf" -> PDF
                else -> OTHER
            }
        }
    }
}

/**
 * Metadane pliku Dysku. [etag] pochodzi z nagłówka odpowiedzi i służy do
 * optymistycznej kontroli wersji przy zapisie metadanych spotkania.
 */
data class DriveFile(
    val id: String,
    val name: String,
    val mimeType: String,
    val parents: List<String> = emptyList(),
    val sizeBytes: Long? = null,
    val version: String? = null,
    val modifiedTime: String? = null,
    val createdTime: String? = null,
    val trashed: Boolean = false,
    val md5Checksum: String? = null,
    val viewedByMeTime: String? = null,
    val canAddChildren: Boolean? = null,
    val canEdit: Boolean? = null,
    val etag: String? = null,
    val shortcutTargetId: String? = null,
    /** Prywatne metadane aplikacji: `mid` (tożsamość spotkania), `role`, `rev`. */
    val appProperties: Map<String, String> = emptyMap()
) {
    val isFolder: Boolean get() = mimeType == DriveMime.FOLDER
    val isShortcut: Boolean get() = mimeType == DriveMime.SHORTCUT
    val isGoogleNative: Boolean get() = mimeType.startsWith("application/vnd.google-apps.")

    /** Końcowe rozszerzenie małymi literami; puste, gdy nazwa go nie ma. */
    val extension: String
        get() {
            val normalized = Normalizer.normalize(name, Normalizer.Form.NFC)
            val dot = normalized.lastIndexOf('.')
            return if (dot <= 0) "" else normalized.substring(dot + 1).lowercase(Locale.ROOT)
        }

    /** Pełna nazwa bazowa bez końcowego rozszerzenia, w postaci NFC. */
    val baseName: String
        get() {
            val normalized = Normalizer.normalize(name, Normalizer.Form.NFC)
            val dot = normalized.lastIndexOf('.')
            return if (dot <= 0) normalized else normalized.substring(0, dot)
        }
}

data class DrivePage(val files: List<DriveFile>, val nextPageToken: String?)

data class DriveQuota(
    val limitBytes: Long? = null,
    val usageBytes: Long? = null,
    val driveUsageBytes: Long? = null,
    val trashUsageBytes: Long? = null
) {
    val freeBytes: Long? get() = limitBytes?.let { (it - (usageBytes ?: 0L)).coerceAtLeast(0L) }
}

data class DriveAccount(
    val email: String? = null,
    val displayName: String? = null,
    val permissionId: String? = null,
    val quota: DriveQuota = DriveQuota()
)

/** Wynik jednego fragmentu wysyłki wznawialnej. */
sealed class ChunkResult {
    data class Complete(val file: DriveFile) : ChunkResult()
    data class Incomplete(val nextOffset: Long) : ChunkResult()
}

/** Odczyt JSON z nagłówkiem ETag (potrzebny do wykrywania konfliktu). */
internal data class DriveJsonResponse(
    val json: JSONObject,
    val etag: String?,
    val status: Int
)

object DriveJson {

    fun file(o: JSONObject): DriveFile {
        val caps = o.optJSONObject("capabilities")
        return DriveFile(
            id = o.optString("id"),
            name = o.optString("name"),
            mimeType = o.optString("mimeType"),
            parents = o.optJSONArray("parents")?.stringList() ?: emptyList(),
            sizeBytes = o.optString("size").toLongOrNull(),
            version = o.strOrNull("version"),
            modifiedTime = o.strOrNull("modifiedTime"),
            createdTime = o.strOrNull("createdTime"),
            trashed = o.optBoolean("trashed", false),
            md5Checksum = o.strOrNull("md5Checksum"),
            viewedByMeTime = o.strOrNull("viewedByMeTime"),
            canAddChildren = caps?.booleanOrNull("canAddChildren"),
            canEdit = caps?.booleanOrNull("canEdit"),
            etag = null,
            shortcutTargetId = o.optJSONObject("shortcutDetails")?.strOrNull("targetId"),
            appProperties = o.optJSONObject("appProperties")?.let { props ->
                buildMap {
                    props.keys().forEach { key -> props.strOrNull(key)?.let { put(key, it) } }
                }
            } ?: emptyMap()
        )
    }

    fun files(o: JSONObject): List<DriveFile> {
        val array = o.optJSONArray("files") ?: return emptyList()
        return (0 until array.length()).mapNotNull { index ->
            array.optJSONObject(index)?.let(::file)
        }
    }

    fun quota(o: JSONObject?): DriveQuota {
        if (o == null) return DriveQuota()
        return DriveQuota(
            limitBytes = o.optString("limit").toLongOrNull(),
            usageBytes = o.optString("usage").toLongOrNull(),
            driveUsageBytes = o.optString("driveUsage").toLongOrNull(),
            trashUsageBytes = o.optString("trashUsage").toLongOrNull()
        )
    }

    fun account(o: JSONObject): DriveAccount {
        val user = o.optJSONObject("user")
        return DriveAccount(
            email = user?.strOrNull("emailAddress"),
            displayName = user?.strOrNull("displayName"),
            permissionId = user?.strOrNull("permissionId"),
            quota = quota(o.optJSONObject("storageQuota"))
        )
    }

    private fun JSONArray.stringList(): List<String> {
        val out = ArrayList<String>(length())
        for (i in 0 until length()) {
            val value = optString(i, "")
            if (value.isNotBlank()) out += value
        }
        return out
    }
}

/** Zapytania `files.list`. Wartości są escapowane tak, jak wymaga Drive API. */
object DriveQuery {

    fun escape(value: String): String = value
        .replace("\\", "\\\\")
        .replace("'", "\\'")

    fun nameEquals(name: String): String = "name = '${escape(name)}'"

    fun inParents(parentId: String): String = "'${escape(parentId)}' in parents"

    fun notTrashed(): String = "trashed = false"

    fun folderOnly(): String = "mimeType = '${DriveMime.FOLDER}'"

    fun filesOnly(): String = "mimeType != '${DriveMime.FOLDER}'"

    fun appData(): String = "'appDataFolder' in parents"

    /** Wszystkie pliki użytkownika poza folderami, skrótami i dokumentami Google. */
    fun userFilesNoShortcuts(): String = build(
        notTrashed(),
        filesOnly(),
        "mimeType != '${DriveMime.SHORTCUT}'",
        "mimeType != 'application/vnd.google-apps.document'"
    )

    fun build(vararg parts: String?): String = parts
        .mapNotNull { it?.takeIf { part -> part.isNotBlank() } }
        .joinToString(" and ")
}

/** Nazwy plików i folderów widocznych na Dysku. */
internal object DriveNames {

    /**
     * Bazowa nazwa spotkania. Źródłem prawdy jest `MeetingEntity.baseName`
     * ustawiane przez `text/NameBuilder`; tu tylko delegujemy, żeby moduł Dysku
     * nie powielał reguł F04.
     */
    fun baseNameFor(meeting: pl.teczar.szuflada.data.MeetingEntity): String {
        val fromTopic = pl.teczar.szuflada.text.NameBuilder.baseNameKeepingTime(
            meeting.baseName,
            meeting.startUtcMs,
            meeting.endUtcMs,
            meeting.zoneId,
            meeting.topic
        )
        // Nazwa pliku jest pochodną tematu. Zapamiętana `baseName` zostawała po poprzedniej nazwie
        // i wracała przy każdej wysyłce, cofając świeżą zmianę na Dysku — więc gdy temat ustawił
        // człowiek, liczy się temat, a nie stara nazwa bazowa.
        val stored = meeting.baseName?.takeIf { it.isNotBlank() }
        // „MANUAL” to wartość zapisywana przez starsze buildy (nie ma jej w enumie TopicMode).
        // Traktujemy ją jak USER, żeby wiersze z tamtych importów też liczyły nazwę z tematu.
        val userTopic = meeting.topicMode == pl.teczar.szuflada.data.TopicMode.USER.name ||
            meeting.topicMode == LEGACY_TOPIC_MODE
        return if (userTopic && !meeting.topic.isNullOrBlank()) {
            fromTopic
        } else {
            stored ?: fromTopic
        }
    }

    /** Zabytek: stary import zapisywał `topicMode = "MANUAL"` — dziś to `TopicMode.USER`. */
    const val LEGACY_TOPIC_MODE = "MANUAL"

    fun fileName(baseName: String, role: String): String =
        pl.teczar.szuflada.text.NameBuilder.fileName(baseName, role)

    /** Rozszerzenie bez kropki, potrzebne przy własnych nazwach załączników. */
    fun extensionFor(role: String): String =
        pl.teczar.szuflada.text.NameBuilder.extensionFor(role).removePrefix(".")

    fun sanitizeTopic(topic: String): String =
        pl.teczar.szuflada.text.NameBuilder.sanitizeTopic(topic)
}

/** SHA-256 i pomocnicze operacje na plikach. */
object DriveDigest {

    fun sha256(file: File): String = file.inputStream().use { sha256(it) }

    fun sha256(stream: InputStream): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(BUFFER_SIZE)
        while (true) {
            val read = stream.read(buffer)
            if (read < 0) break
            digest.update(buffer, 0, read)
        }
        return toHex(digest.digest())
    }

    fun toHex(bytes: ByteArray): String {
        val out = StringBuilder(bytes.size * 2)
        for (byte in bytes) {
            val value = byte.toInt() and 0xFF
            out.append(HEX[value ushr 4]).append(HEX[value and 0x0F])
        }
        return out.toString()
    }

    /** Kopiuje strumień do pliku i jednocześnie liczy SHA-256. */
    fun copyAndHash(input: InputStream, target: File): Pair<Long, String> {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(BUFFER_SIZE)
        var total = 0L
        target.outputStream().use { out ->
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
                out.write(buffer, 0, read)
                total += read
            }
            out.flush()
        }
        return total to toHex(digest.digest())
    }

    private const val BUFFER_SIZE = 64 * 1024
    private const val HEX = "0123456789abcdef"
}

internal fun JSONObject.strOrNull(name: String): String? {
    if (!has(name) || isNull(name)) return null
    val value = optString(name, "")
    return value.ifBlank { null }
}

internal fun JSONObject.booleanOrNull(name: String): Boolean? =
    if (!has(name) || isNull(name)) null else optBoolean(name)
