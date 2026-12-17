package pl.teczar.szuflada.data

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

/**
 * Plik, który leży w folderze dnia i pasuje do roli (TXT/PDF), ale rola wskazuje na inny,
 * wciąż istniejący plik (np. stary przemianowany na „[STARA WERSJA] …”).
 *
 * Właściciel nie akceptuje podmiany po cichu: skaner tylko zapisuje kandydata, a karta
 * pokazuje pytanie „Podmień / Zostaw”. „Zostaw” zapamiętujemy dla dokładnie tego zestawu id,
 * więc pytanie nie wraca po każdym odświeżeniu (wzór: `AudioCopies`).
 */
object FileCandidates {

    private const val PREFS = "file_candidates"
    private const val DISMISSED = "dismissed_"
    private var prefs: SharedPreferences? = null

    data class Candidate(val role: String, val fileId: String, val name: String)

    fun init(context: Context) {
        prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    }

    /** Zapisuje kandydatów; pusta lista kasuje pytanie dla tego spotkania. */
    fun put(meetingId: String, candidates: List<Candidate>) {
        val store = prefs ?: return
        if (candidates.isEmpty()) {
            store.edit().remove(meetingId).apply()
            return
        }
        if (store.getString(DISMISSED + meetingId, null) == signature(candidates)) {
            store.edit().remove(meetingId).apply()
            return
        }
        val array = JSONArray()
        candidates.forEach { candidate ->
            array.put(
                JSONObject()
                    .put("role", candidate.role)
                    .put("fid", candidate.fileId)
                    .put("name", candidate.name)
            )
        }
        store.edit().putString(meetingId, array.toString()).apply()
        pl.teczar.szuflada.rec.RecLog.event(
            "candidates.put id=" + meetingId.take(8) + " n=" + candidates.size +
                " roles=" + candidates.joinToString(",") { it.role }
        )
    }

    fun get(meetingId: String): List<Candidate> {
        val raw = prefs?.getString(meetingId, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val item = array.optJSONObject(i) ?: continue
                    add(
                        Candidate(
                            role = item.optString("role"),
                            fileId = item.optString("fid"),
                            name = item.optString("name")
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    /** Po podmianie roli pytanie o nią znika; reszta kandydatów zostaje. */
    fun remove(meetingId: String, role: String) {
        put(meetingId, get(meetingId).filterNot { it.role == role })
    }

    /** „Zostaw”: ten zestaw nie wraca z pytaniem, dopóki pliki na Dysku się nie zmienią. */
    fun dismiss(meetingId: String, candidates: List<Candidate>) {
        prefs?.edit()?.putString(DISMISSED + meetingId, signature(candidates))?.apply()
        prefs?.edit()?.remove(meetingId)?.apply()
    }

    fun clear(meetingId: String) {
        prefs?.edit()?.remove(meetingId)?.apply()
    }

    private fun signature(candidates: List<Candidate>): String =
        candidates.map { it.role + ":" + it.fileId }.sorted().joinToString(",")
}
