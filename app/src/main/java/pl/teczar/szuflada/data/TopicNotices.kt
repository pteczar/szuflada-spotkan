package pl.teczar.szuflada.data

import android.content.Context
import org.json.JSONObject

/**
 * Pamięta, że temat spotkania został nadpisany stanem z innego urządzenia.
 *
 * Zmiana nazwy na drugim urządzeniu wygrywa po cichu — bez tego użytkownik
 * dowiaduje się o stracie nazwy dopiero wtedy, gdy jej szuka. Zapis trzymamy
 * w osobnych preferencjach, żeby nie ruszać schematu bazy.
 */
object TopicNotices {

    private const val PREFS = "topic_notices"
    private var prefs: android.content.SharedPreferences? = null

    /** CONF = obie strony zmieniły nazwę (trzeba wybrać), SEQ = zmiana przyszła z drugiego urządzenia. */
    data class Notice(
        val previous: String,
        val current: String,
        val deviceId: String,
        val kind: String = KIND_SEQ
    )

    const val KIND_SEQ = "SEQ"
    const val KIND_CONF = "CONF"

    fun init(context: Context) {
        prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    }

    fun put(
        meetingId: String,
        previous: String?,
        current: String?,
        deviceId: String?,
        kind: String = KIND_SEQ
    ) {
        val store = prefs ?: return
        val before = previous?.trim().orEmpty()
        val after = current?.trim().orEmpty()
        // Pusty temat to brak zdania, nie „utracona nazwa”.
        pl.teczar.szuflada.rec.RecLog.event(
            "notice.put id=" + meetingId.take(8) + " before=" + before.take(24) + " after=" + after.take(24)
        )
        if (before.isEmpty() || after.isEmpty() || before == after) return
        val json = JSONObject()
            .put("prev", before)
            .put("now", after)
            .put("dev", deviceId.orEmpty())
            .put("kind", kind)
            .put("at", System.currentTimeMillis())
        store.edit().putString(meetingId, json.toString()).apply()
        pl.teczar.szuflada.rec.RecLog.event("notice.ok id=" + meetingId.take(8))
    }

    fun get(meetingId: String): Notice? {
        val raw = prefs?.getString(meetingId, null)
        pl.teczar.szuflada.rec.RecLog.event(
            "notice.get id=" + meetingId.take(8) + " found=" + (raw != null)
        )
        if (raw == null) return null
        return runCatching {
            val json = JSONObject(raw)
            Notice(
                previous = json.optString("prev"),
                current = json.optString("now"),
                deviceId = json.optString("dev"),
                kind = json.optString("kind", KIND_SEQ)
            )
        }.getOrNull()?.takeIf { it.previous.isNotBlank() }
    }

    fun clear(meetingId: String) {
        prefs?.edit()?.remove(meetingId)?.apply()
    }
}
