package pl.teczar.szuflada.data

/**
 * Jedna akcja naprawcza w karcie spotkania. Dwustronne przywracanie sprowadza się do tego,
 * której kopii brakuje — użytkownik nie wybiera z listy, tylko widzi jedną właściwą rzecz.
 */
enum class RepairAction { NONE, UPLOAD, DOWNLOAD }

object SyncRules {

    fun repair(hasLocal: Boolean, hasDrive: Boolean): RepairAction = when {
        hasLocal && !hasDrive -> RepairAction.UPLOAD
        !hasLocal && hasDrive -> RepairAction.DOWNLOAD
        else -> RepairAction.NONE
    }

    fun label(action: RepairAction): String = when (action) {
        RepairAction.UPLOAD -> "Wyślij na Dysk"
        RepairAction.DOWNLOAD -> "Pobierz na urządzenie"
        RepairAction.NONE -> ""
    }

    /**
     * Wpis chowamy tylko wtedy, gdy nie ma go ani lokalnie, ani na Dysku, i nie jest to
     * świadome „usunięte tylko tutaj” (takie wpisy mają własny ekran i przywracanie).
     */
    fun shouldHide(hasLocal: Boolean, hasDrive: Boolean, deletedHere: Boolean): Boolean =
        !hasLocal && !hasDrive && !deletedHere
}
