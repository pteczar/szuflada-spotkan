package pl.teczar.szuflada.ui.help

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import pl.teczar.szuflada.ui.components.DividerSoft
import pl.teczar.szuflada.ui.theme.SzufladaColors

/**
 * Instrukcja w aplikacji. Powstała, bo obsługa przestała być oczywista: uzbrojenie nagrywania
 * rozmów jest niewidoczne (dzieje się w tle), a transkrypt powstaje na komputerze, nie w telefonie.
 *
 * Rozdziały są krótkie i rozwijane: na e-inku długi zwój tekstu odświeża się wolno, a człowiek
 * szuka jednej odpowiedzi, nie czyta całości.
 */
private data class HelpSection(val title: String, val body: String)

/** Ikony rozdziałów w tej samej kolejności co SECTIONS — rozdział bez ikony wyglądał jak akapit. */
private val SECTION_ICONS = listOf(
    pl.teczar.szuflada.R.drawable.ic_wave,
    pl.teczar.szuflada.R.drawable.ic_call,
    pl.teczar.szuflada.R.drawable.ic_txt,
    pl.teczar.szuflada.R.drawable.ic_cloud,
    pl.teczar.szuflada.R.drawable.ic_info
)

private val SECTIONS = listOf(
    HelpSection(
        "Nagrywanie spotkania",
        "Na telefonie dolny przycisk ma dwie połowy: dotknij lewej — „Spotkanie”. Na czytniku " +
            "jest jeden przycisk „Nagraj spotkanie”. Nagranie idzie z mikrofonu i działa bez " +
            "internetu. Zatrzymujesz je tym samym przyciskiem, a wpis pojawia się na liście " +
            "i wysyła się na Dysk, gdy sieć wróci."
    ),
    HelpSection(
        "Nagrywanie rozmów telefonicznych",
        "Dotknij prawej połowy dolnego przycisku — „Rozmowa” (ta sama akcja jest pod słuchawką " +
            "w pasku u góry). Od tej chwili telefon nasłuchuje: każda rozmowa nagra się sama, obie " +
            "strony, a nagranie zamknie się 25 sekund po jej zakończeniu. Prawa połowa przycisku " +
            "gaśnie i podpisuje się „nagrywa się sama”, a nad listą pojawia się pasek „Nasłuch " +
            "od HH:MM” z przyciskiem „Zatrzymaj”. Jeśli telefon zna rozmówcę, wpis dostanie jego " +
            "nazwę albo numer — inaczej zostaje „Rozmowa · HH:MM”. Rozmowy przez internet " +
            "(WhatsApp, Telegram) nagrywają się tylko z mikrofonu, czyli słychać Ciebie — wiersz " +
            "dostanie wtedy oznaczenie „Nagranie z komunikatora”. WhatsApp nie zapisuje rozmów w rejestrze " +
            "telefonu, więc taki wpis nie dostanie nazwy sam — zobaczysz chip „Nadaj nazwę”. " +
            "Dotknij wpisu i wybierz „Zmień temat”, żeby go podpisać."
    ),
    HelpSection(
        "Transkrypt i pliki TXT",
        "Transkrypt powstaje na komputerze, nie w telefonie — aplikacja tylko go odbiera. " +
            "„Przypisz transkrypt TXT” podłącza gotowy plik z Dysku do nagrania bez niego. " +
            "Bez transkryptu wiersz pokazuje „Brak TXT”, a to nie jest błąd: po prostu nikt " +
            "jeszcze go nie zrobił."
    ),
    HelpSection(
        "Dysk Google i czytnik e-ink",
        "Dysk jest jedynym miejscem wymiany między urządzeniami. „Odsłuch z Dysku” gra bez " +
            "pobierania, „Pobierz na urządzenie” zostawia kopię na czas bez internetu. " +
            "Czytnik pokazuje te same nagrania i rozmowy, ale nie nagrywa — nie ma mikrofonu " +
            "do rozmów i modemu, więc przyciski nagrywania są tam ukryte."
    ),
    HelpSection(
        "Oznaczenia na liście",
        "Fala przy wierszu to spotkanie, słuchawka to rozmowa. „Na Dysku” — plik jest w chmurze. " +
            "„Nie nagrano” — plik jest pusty (rozmowa nie trwała). „Nagranie z komunikatora” — " +
            "słychać tylko Ciebie. „Nagranie przerwane” — nagranie urwało się, ale zapisana część " +
            "jest odtwarzalna. „Wznów od HH:MM” — miejsce, w którym przerwałeś odsłuch."
    )
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HelpScreen(onBack: () -> Unit) {
    Scaffold(
        containerColor = SzufladaColors.Surface,
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = "Wróć do listy")
                    }
                },
                title = { Text("Pomoc", style = MaterialTheme.typography.titleLarge) },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = SzufladaColors.Surface)
            )
        }
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
        ) {
            SECTIONS.forEachIndexed { index, section ->
                var open by remember { mutableStateOf(index == 0) }
                Column(Modifier.fillMaxWidth()) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { open = !open }
                            .heightIn(min = 48.dp)
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                painter = androidx.compose.ui.res.painterResource(SECTION_ICONS.getOrElse(index) { pl.teczar.szuflada.R.drawable.ic_info }),
                                contentDescription = null,
                                modifier = Modifier.size(22.dp),
                                tint = SzufladaColors.Ink
                            )
                            Spacer(Modifier.width(12.dp))
                            Text(section.title, style = MaterialTheme.typography.titleMedium)
                        }
                        Icon(
                            imageVector = if (open) Icons.Filled.KeyboardArrowUp
                            else Icons.Filled.KeyboardArrowDown,
                            contentDescription = if (open) "Zwiń" else "Rozwiń",
                            modifier = Modifier.size(24.dp)
                        )
                    }
                    if (open) {
                        Text(
                            section.body,
                            style = MaterialTheme.typography.bodyLarge,
                            color = SzufladaColors.InkMuted,
                            modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp)
                        )
                    }
                    DividerSoft()
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}
