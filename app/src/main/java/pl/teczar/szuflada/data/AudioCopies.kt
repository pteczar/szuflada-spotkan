package pl.teczar.szuflada.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * Pamięta, że jedno spotkanie ma na Dysku więcej niż jedno nagranie.
 *
 * Import czyta temat z nazwy pliku, więc dwie kopie audio pod różnymi nazwami dają kartę,
 * która przy każdym odświeżeniu pokazuje inny tytuł — a użytkownik widzi „skaczącą” nazwę
 * i nie ma jak jej naprawić. Właściciel zdecydował: **zawsze pytać**, nic nie usuwać po cichu.
 * Dlatego tutaj tylko zapisujemy listę kopii; decyzja („Zostaw tę / Do kosza”) należy do człowieka.
 */
object AudioCopies {

    private const val PREFS = "audio_copies"
    private const val DISMISSED = "dismissed_"
    private var prefs: android.content.SharedPreferences? = null

    /** Jedna kopia nagrania na Dysku. */
    data class Copy(
        val fileId: String,
        val name: String,
        val sizeBytes: Long,
        val modifiedTime: String
    )

    fun init(context: Context) {
        prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    }

    /** Zapisuje listę kopii; pusta lista (albo jedna kopia) kasuje ostrzeżenie. */
    fun put(meetingId: String, copies: List<Copy>) {
        val store = prefs ?: return
        if (copies.size < 2) {
            store.edit().remove(meetingId).apply()
            return
        }
        // Użytkownik powiedział „zostaw obie” dla dokładnie tego zestawu — nie pytamy ponownie,
        // dopóki zestaw kopii się nie zmieni.
        if (store.getString(DISMISSED + meetingId, null) == signature(copies)) {
            store.edit().remove(meetingId).apply()
            return
        }
        val array = JSONArray()
        copies.forEach { copy ->
            array.put(
                JSONObject()
                    .put("fid", copy.fileId)
                    .put("name", copy.name)
                    .put("size", copy.sizeBytes)
                    .put("mt", copy.modifiedTime)
            )
        }
        store.edit().putString(meetingId, array.toString()).apply()
        pl.teczar.szuflada.rec.RecLog.event(
            "copies.put id=" + meetingId.take(8) + " n=" + copies.size +
                " ids=" + copies.joinToString(",") { it.fileId.take(6) }
        )
    }

    fun get(meetingId: String): List<Copy> {
        val raw = prefs?.getString(meetingId, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val item = array.optJSONObject(i) ?: continue
                    add(
                        Copy(
                            fileId = item.optString("fid"),
                            name = item.optString("name"),
                            sizeBytes = item.optLong("size"),
                            modifiedTime = item.optString("mt")
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    /** Po decyzji człowieka: kopia znika z listy bez ponownego skanowania. */
    fun forget(meetingId: String, fileId: String) {
        val left = get(meetingId).filterNot { it.fileId == fileId }
        put(meetingId, left)
    }

    /** „Zostaw obie”: ten zestaw kopii nie wraca z pytaniem. */
    fun dismiss(meetingId: String, copies: List<Copy>) {
        prefs?.edit()?.putString(DISMISSED + meetingId, signature(copies))?.apply()
        prefs?.edit()?.remove(meetingId)?.apply()
    }

    private fun signature(copies: List<Copy>): String =
        copies.map { it.fileId }.sorted().joinToString(",")

    fun clear(meetingId: String) {
        prefs?.edit()?.remove(meetingId)?.apply()
    }
}
