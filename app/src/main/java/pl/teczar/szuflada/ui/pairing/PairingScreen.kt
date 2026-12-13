package pl.teczar.szuflada.ui.pairing

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import pl.teczar.szuflada.call.CallKeys
import pl.teczar.szuflada.call.LocalAdb
import pl.teczar.szuflada.call.pairing.PairingClient
import pl.teczar.szuflada.call.pairing.PairingDiscovery
import pl.teczar.szuflada.call.pairing.PairingNotifier
import pl.teczar.szuflada.call.pairing.PairingState
import pl.teczar.szuflada.call.pairing.localPairingAddress
import pl.teczar.szuflada.ui.components.MetaText
import pl.teczar.szuflada.ui.components.PrimaryAction
import pl.teczar.szuflada.ui.components.SecondaryAction

/**
 * Parowanie z telefonem bez komputera — ekran testowy i docelowy.
 *
 * Telefon nie pokazuje okna zgody na nowy klucz, więc bez parowania aplikacja nie uzbroi
 * nagrywania po reinstalacji. Tutaj przepisujemy port i kod z Ustawień → Opcje programisty →
 * „Paruj urządzenie z kodem”. Ważne: okno parowania zamyka się przy przejściu do innej
 * aplikacji, więc trzeba albo korzystać z podzielonego ekranu, albo wrócić szybko.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PairingScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // Pole przyjmuje sam port (np. 37123) albo cały adres z okna parowania (192.168.100.138:37123).
    var target by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var searching by remember { mutableStateOf(false) }
    var checking by remember { mutableStateOf(false) }
    var pairedAt by remember { mutableStateOf(PairingState.pairedAt(context)) }
    var status by remember { mutableStateOf<String?>(null) }
    val address = remember { localPairingAddress() }

    // Okno parowania ogłasza się w sieci tylko wtedy, gdy jest otwarte — dlatego szukamy od razu
    // po wejściu i na żądanie, a nie w tle przez cały czas.
    fun searchForWindow() {
        if (searching) return
        searching = true
        scope.launch {
            val found = withContext(Dispatchers.IO) { PairingDiscovery.find(context) }
            if (found != null) {
                target = found.port.toString()
                status = "Znalazłem okno parowania (port ${found.port}). Wpisz sześciocyfrowy kod i dotknij „Paruj”."
            } else {
                status = "Nie widzę otwartego okna parowania. Otwórz je w Ustawieniach i dotknij „Szukaj okna”."
            }
            searching = false
        }
    }

    fun checkPairing() {
        if (checking) return
        checking = true
        scope.launch {
            val result = withContext(Dispatchers.IO) { PairingState.verify(context) }
            pairedAt = PairingState.pairedAt(context)
            status = result.message
            checking = false
        }
    }

    LaunchedEffect(Unit) {
        searchForWindow()
        checkPairing()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Parowanie z telefonem", style = MaterialTheme.typography.titleLarge) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = "Wróć")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors()
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp)
                .widthIn(max = 720.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
                    Text(
                        if (pairedAt != null) "Telefon zna klucz aplikacji" else "Telefon nie zna jeszcze klucza aplikacji",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        pairedAt?.let { "Sparowano ${pairingDate(it)}. Nagrywanie zadziała bez komputera." }
                            ?: "Bez parowania uzbrojenie po reinstalacji wymaga podrzucenia klucza z komputera.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
            SecondaryAction(
                if (checking) "Sprawdzam…" else "Sprawdź połączenie",
                { checkPairing() }
            )

            Text("Po co to jest", style = MaterialTheme.typography.titleMedium)
            MetaText(
                "Telefon nie pyta o zgodę na nowy klucz debugowania, więc aplikacja nie może " +
                    "sama uzbroić nagrywania rozmów po reinstalacji. Parowanie kodem dodaje nasz " +
                    "klucz do zaufanych — potem wszystko działa bez komputera."
            )

            Text("Najprościej: kod w powiadomieniu", style = MaterialTheme.typography.titleMedium)
            MetaText(
                "Okno parowania zamyka się, gdy wychodzisz z Ustawień, a wtedy kod przestaje działać. " +
                    "Dlatego kod wpisuje się w belce powiadomień — Ustawienia zostają otwarte pod nią. " +
                    "Dotknij przycisku, wróć do Ustawień, otwórz „Paruj urządzenie z kodem”, rozwiń " +
                    "belkę, wpisz kod i dotknij „Paruj”."
            )
            PrimaryAction(
                "Pokaż powiadomienie z polem na kod",
                {
                    PairingNotifier.prompt(context)
                    status = "Powiadomienie jest w belce. Otwórz okno parowania w Ustawieniach, " +
                        "rozwiń belkę i wpisz kod."
                }
            )

            Text("Albo ręcznie", style = MaterialTheme.typography.titleMedium)
            MetaText(
                "1. Ustawienia → Opcje programisty → Debugowanie bezprzewodowe → „Paruj urządzenie z kodem”.\n" +
                    "2. Przepisz tutaj port i sześciocyfrowy kod. Okno w Ustawieniach zamyka się przy " +
                    "przejściu do innej aplikacji — najlepiej działa podzielony ekran, wtedy oba okna " +
                    "są widoczne naraz.\n" +
                    "3. Dotknij „Paruj”. Po powodzeniu telefon pokaże to urządzenie na liście sparowanych."
            )

            if (address == null) {
                MetaText("Nie widzę adresu Wi-Fi — włącz Wi-Fi i spróbuj ponownie.")
            } else {
                MetaText("Adres telefonu w sieci: $address")
            }

            OutlinedTextField(
                value = target,
                onValueChange = { value ->
                    target = value.filter { it.isDigit() || it == '.' || it == ':' }.take(21)
                },
                label = { Text("Port albo adres i port") },
                placeholder = { Text("np. 37123 albo 192.168.100.138:37123") },
                supportingText = {
                    Text("Najprościej sam port. Możesz też wkleić cały adres z okna parowania — rozdzielę go po dwukropku albo ostatniej kropce.")
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = code,
                onValueChange = { value -> code = value.filter { it.isDigit() }.take(6) },
                label = { Text("Kod z telefonu") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword, imeAction = ImeAction.Done),
                modifier = Modifier.fillMaxWidth()
            )

            // Komunikat musi być nad przyciskiem: pod nim chował się poza ekranem i wyglądało
            // to tak, jakby przycisk nie reagował.
            status?.let { text ->
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text,
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                SecondaryAction(
                    if (searching) "Szukam…" else "Szukaj okna",
                    { searchForWindow() }
                )
                PrimaryAction(
                    if (busy) "Paruję…" else "Paruj",
                    {
                        if (busy) return@PrimaryAction
                        val parsed = parseTarget(target, address)
                        if (parsed == null) {
                            status = "Nie rozumiem „${target.trim()}”. Wpisz sam port " +
                                "(np. 37123) albo cały adres z okna parowania " +
                                "(192.168.100.138:37123 — dwukropek albo kropka, jak wygodniej)."
                            return@PrimaryAction
                        }
                        val (host, portNumber) = parsed
                        busy = true
                        status = "Łączę się z $host:$portNumber…"
                        scope.launch {
                            val outcome = withContext(Dispatchers.IO) {
                                // Tylko wyjątki, nie błędy: NoSuchMethodError albo OutOfMemoryError
                                // nie mogą udawać „nie udało się wczytać klucza".
                                try {
                                    val key = LocalAdb(
                                        context = context,
                                        keyDir = CallKeys.keyDir(context)
                                    ).applicationKey()
                                    PairingClient.pair(host, portNumber, code, key)
                                } catch (e: Exception) {
                                    PairingClient.Outcome(false, "Nie udało się wczytać klucza: ${e.message}")
                                }
                            }
                            if (outcome.ok) {
                                // Sukces protokołu to nie dowód, że telefon zna klucz — dopiero
                                // powłoka otwarta tym kluczem jest dowodem. Bez tego kroku
                                // moglibyśmy zapisać „sparowano" dla klucza, który nie działa.
                                status = "Klucz przyjęty. Sprawdzam połączenie…"
                                val check = withContext(Dispatchers.IO) { PairingState.verify(context) }
                                pairedAt = PairingState.pairedAt(context)
                                status = if (check.paired) outcome.message else check.message
                            } else {
                                status = outcome.message
                            }
                            busy = false
                        }
                    }
                )
            }

            MetaText(
                "Jeśli parowanie się nie uda, sprawdź kolejność: najpierw otwórz okno parowania " +
                    "w Ustawieniach, potem przepisz kod i wróć tutaj. Kod jest ważny tylko dla " +
                    "jednej próby — po błędzie otwórz nowe okno i weź świeży."
            )
        }
    }
}

/**
 * Rozbiera to, co użytkownik wpisał, na adres i port.
 *
 * Okno parowania pokazuje `192.168.100.138:37577`, ale klawiatura numeryczna nie ma dwukropka,
 * więc ludzie wpisują `192.168.100.138.37577` — dlatego separatorem może być dwukropek albo
 * ostatnia kropka. Sam numer oznacza port, a adres bierzemy z sieci.
 */
internal fun parseTarget(raw: String, fallbackHost: String?): Pair<String, Int>? {
    val text = raw.trim()
    if (text.isEmpty()) return null
    if (text.all { it.isDigit() }) {
        val port = text.toIntOrNull() ?: return null
        val host = fallbackHost ?: return null
        return if (port in 1..65535) host to port else null
    }
    // Sam adres bez portu (cztery grupy po 1–3 cyfry) to nie port — bez tego „192.168.1.5"
    // zostałoby rozczytane jako host 192.168.1 i port 5.
    val groups = text.split('.')
    if (':' !in text && groups.size == 4 &&
        groups.all { part -> part.isNotEmpty() && part.length <= 3 && part.all { it.isDigit() } }
    ) {
        return null
    }
    val separator = maxOf(text.lastIndexOf(':'), text.lastIndexOf('.'))
    if (separator <= 0 || separator == text.lastIndex) return null
    val host = text.substring(0, separator).trim().trimEnd('.', ':')
    val port = text.substring(separator + 1).trim().toIntOrNull() ?: return null
    if (host.isBlank() || port !in 1..65535) return null
    if (!isLocalAddress(host)) return null
    return host to port
}

/** Parowanie ma sens tylko z telefonem w tej samej sieci — nie z dowolnym adresem z internetu. */
internal fun isLocalAddress(host: String): Boolean {
    if (host == "localhost") return true
    val parts = host.split('.')
    if (parts.size != 4) return false
    val numbers = parts.map { it.toIntOrNull() ?: return false }
    if (numbers.any { it !in 0..255 }) return false
    return numbers[0] == 127 || numbers[0] == 10 ||
        (numbers[0] == 192 && numbers[1] == 168) ||
        (numbers[0] == 172 && numbers[1] in 16..31)
}

/** Data sparowania w formie „13 grudnia, 12:40". */
private fun pairingDate(millis: Long): String =
    java.text.SimpleDateFormat("d MMMM, HH:mm", java.util.Locale("pl", "PL"))
        .format(java.util.Date(millis))
