package pl.teczar.szuflada.data

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import java.util.UUID

/**
 * Prywatne ustawienia instalacji. Tokeny trzymamy wyłącznie w piaskownicy
 * aplikacji (allowBackup=false), nigdy w repo ani w logach.
 */
class Settings(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences("szuflada.settings", Context.MODE_PRIVATE)

    val deviceId: String
        get() = prefs.getString(KEY_DEVICE_ID, null) ?: UUID.randomUUID().toString().also {
            prefs.edit(commit = true) { putString(KEY_DEVICE_ID, it) }
        }

    var accountId: String?
        get() = prefs.getString(KEY_ACCOUNT_ID, null)
        set(v) = prefs.edit(commit = true) { putString(KEY_ACCOUNT_ID, v) }

    var accountEmail: String?
        get() = prefs.getString(KEY_ACCOUNT_EMAIL, null)
        set(v) = prefs.edit(commit = true) { putString(KEY_ACCOUNT_EMAIL, v) }

    var rootFolderId: String?
        get() = prefs.getString(KEY_ROOT_FOLDER_ID, null)
        set(v) = prefs.edit(commit = true) { putString(KEY_ROOT_FOLDER_ID, v) }

    var rootFolderName: String?
        get() = prefs.getString(KEY_ROOT_FOLDER_NAME, null)
        set(v) = prefs.edit(commit = true) { putString(KEY_ROOT_FOLDER_NAME, v) }

    var accessToken: String?
        get() = prefs.getString(KEY_ACCESS_TOKEN, null)
        set(v) = prefs.edit(commit = true) { putString(KEY_ACCESS_TOKEN, v) }

    var refreshToken: String?
        get() = prefs.getString(KEY_REFRESH_TOKEN, null)
        set(v) = prefs.edit(commit = true) { putString(KEY_REFRESH_TOKEN, v) }

    var tokenExpiresAtMs: Long
        get() = prefs.getLong(KEY_TOKEN_EXPIRY, 0L)
        set(v) = prefs.edit(commit = true) { putLong(KEY_TOKEN_EXPIRY, v) }

    /**
     * Motyw: `system` (domyślnie), `light`, `dark`. Wybór jest lokalny dla urządzenia —
     * BOOX przy jasnym panelu wygląda lepiej, a telefon bywa używany wieczorem.
     */
    var themeMode: String
        get() = prefs.getString(KEY_THEME_MODE, "system") ?: "system"
        set(v) = prefs.edit(commit = true) { putString(KEY_THEME_MODE, v) }

    /** Nazwa folderu eksportu notatek — do pokazania w Ustawieniach (id bywa nieczytelne). */
    var notesExportFolderName: String?
        get() = prefs.getString(KEY_NOTES_EXPORT_NAME, null)
        set(v) = prefs.edit(commit = true) { putString(KEY_NOTES_EXPORT_NAME, v) }

    var notesExportFolderId: String?
        get() = prefs.getString(KEY_NOTES_EXPORT, null)
        set(v) = prefs.edit(commit = true) { putString(KEY_NOTES_EXPORT, v) }

    /** Auto-wznowienie nagrywania po rozmowie telefonicznej (domyślnie włączone). */
    var autoResumeAfterCall: Boolean
        get() = prefs.getBoolean(KEY_AUTO_RESUME_CALL, true)
        set(v) = prefs.edit(commit = true) { putBoolean(KEY_AUTO_RESUME_CALL, v) }

    /** Ostatnia znana przestrzeń Dysku (diagnostyka, nie jest danymi spotkań). */
    var lastSpaceCheckAtMs: Long
        get() = prefs.getLong(KEY_SPACE_CHECK, 0L)
        set(v) = prefs.edit(commit = true) { putLong(KEY_SPACE_CHECK, v) }

    /** Znacznik „ten plik TXT jest już zindeksowany” (fileId:wersja). */
    fun indexedMarker(meetingId: String): String? =
        prefs.getString(KEY_INDEX_PREFIX + meetingId, null)

    fun setIndexedMarker(meetingId: String, marker: String?) = prefs.edit(commit = true) {
        if (marker == null) remove(KEY_INDEX_PREFIX + meetingId)
        else putString(KEY_INDEX_PREFIX + meetingId, marker)
    }

    fun clearAuth() = prefs.edit(commit = true) {
        remove(KEY_ACCESS_TOKEN); remove(KEY_REFRESH_TOKEN); remove(KEY_TOKEN_EXPIRY)
    }

    fun clearLibrary() = prefs.edit(commit = true) {
        remove(KEY_ROOT_FOLDER_ID); remove(KEY_ROOT_FOLDER_NAME)
    }

    private companion object {
        const val KEY_THEME_MODE = "themeMode"
        const val KEY_NOTES_EXPORT_NAME = "notesExportName"
        const val KEY_DEVICE_ID = "device.id"
        const val KEY_ACCOUNT_ID = "account.id"
        const val KEY_ACCOUNT_EMAIL = "account.email"
        const val KEY_ROOT_FOLDER_ID = "root.folder.id"
        const val KEY_ROOT_FOLDER_NAME = "root.folder.name"
        const val KEY_ACCESS_TOKEN = "token.access"
        const val KEY_REFRESH_TOKEN = "token.refresh"
        const val KEY_TOKEN_EXPIRY = "token.expiry"
        const val KEY_NOTES_EXPORT = "notes.export.folder"
        const val KEY_SPACE_CHECK = "space.check.at"
        const val KEY_AUTO_RESUME_CALL = "rec.autoResumeAfterCall"
        const val KEY_INDEX_PREFIX = "txt.indexed."
    }
}
