package pl.teczar.szuflada.call

/**
 * Stan kanału przechwytywania rozmów. Trzy stany, bo tyle da się uczciwie pokazać użytkownikowi;
 * wszystko inne byłoby zgadywaniem, czy nagranie w ogóle powstanie.
 */
enum class CallArmingState {
    /** Demon działa jako shell, rozmowy będą nagrywane. */
    ARMED,

    /** Telefon nie jest sparowany z własnym debugowaniem albo klucz wygasł. */
    NOT_PAIRED,

    /** Sparowany, ale demon nie odpowiada (restart telefonu, ubity proces). */
    DAEMON_DOWN,
}

/**
 * Reguły prezentacji stanu. Trzymane jako czysta logika, żeby dały się sprawdzić bez telefonu:
 * użytkownik musi wiedzieć, czy nagranie powstanie, zanim zacznie rozmowę.
 */
object CallArming {

    fun canRecord(state: CallArmingState): Boolean = state == CallArmingState.ARMED

    /** Etykieta na kafelku w bibliotece; tylko ARMED pozwala nagrywać. */
    fun label(state: CallArmingState): String = when (state) {
        CallArmingState.ARMED -> "Nagraj rozmowę"
        CallArmingState.NOT_PAIRED -> "Sparuj nagrywanie rozmów"
        CallArmingState.DAEMON_DOWN -> "Uruchom nagrywanie rozmów"
    }

    /** Jedno zdanie wyjaśnienia pod etykietą; puste, gdy wszystko działa. */
    fun explanation(state: CallArmingState): String = when (state) {
        CallArmingState.ARMED -> ""
        CallArmingState.NOT_PAIRED ->
            "Telefon musi raz sparować się z własnym debugowaniem. Bez tego nie nagra rozmowy."
        CallArmingState.DAEMON_DOWN ->
            "Po restarcie telefonu nagrywanie trzeba uruchomić ponownie. Trwa to chwilę."
    }
}
