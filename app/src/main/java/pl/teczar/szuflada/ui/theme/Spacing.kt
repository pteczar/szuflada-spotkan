package pl.teczar.szuflada.ui.theme

import androidx.compose.ui.unit.dp

/**
 * Jedna skala odstępów dla całego interfejsu (krok 4 dp).
 *
 * Wcześniej odstępy były wpisywane punktowo (4, 8, 10, 12, 14 dp), więc po kilku
 * poprawkach układ wyglądał „zjechany”: przyciski stykały się z tekstem, a sekcje
 * miały raz 8, raz 12 dp. Nowe miejsca dostają wartość z tej skali, nie liczbę z palca.
 */
object SzufladaSpace {
    val xs = 4.dp
    val s = 8.dp
    val m = 12.dp
    val l = 16.dp
    val xl = 24.dp

    /** Margines boczny ekranu — wszędzie taki sam. */
    val screen = 16.dp

    /** Odstęp między sekcjami tego samego poziomu. */
    val section = 16.dp
}
