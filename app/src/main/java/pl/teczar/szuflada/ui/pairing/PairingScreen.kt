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
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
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
import pl.teczar.szuflada.ui.components.MetaText
import pl.teczar.szuflada.ui.components.PrimaryAction
import java.net.Inet4Address
import java.net.NetworkInterface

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
    var status by remember { mutableStateOf<String?>(null) }
    val address = remember { localAddress() }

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
            Text("Po co to jest", style = MaterialTheme.typography.titleMedium)
            MetaText(
                "Telefon nie pyta o zgodę na nowy klucz debugowania, więc aplikacja nie może " +
                    "sama uzbroić nagrywania rozmów po reinstalacji. Parowanie kodem dodaje nasz " +
                    "klucz do zaufanych — potem wszystko działa bez komputera."
            )

            Text("Jak sparować", style = MaterialTheme.typography.titleMedium)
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
                label = { Text("Port albo adres z parowania") },
                placeholder = { Text("np. 37123 albo 192.168.100.138:37123") },
                supportingText = {
                    Text("Sam port wystarczy — adres telefonu biorę z sieci powyżej. Kropki wpisuj tylko, gdy podajesz cały adres.")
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

            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                PrimaryAction(
                    if (busy) "Paruję…" else "Paruj",
                    {
                        if (busy) return@PrimaryAction
                        val raw = target.trim()
                        val hostPart = if (raw.contains(':')) raw.substringBefore(':').trim() else ""
                        val portPart = if (raw.contains(':')) raw.substringAfter(':').trim() else raw
                        val portNumber = portPart.toIntOrNull()
                        val host = hostPart.ifBlank { address ?: "" }
                        if (portNumber == null || portNumber !in 1..65535) {
                            status = "Podaj port z okna parowania (sam numer, np. 37123)."
                            return@PrimaryAction
                        }
                        if (host.isBlank()) {
                            status = "Brak adresu Wi-Fi — wpisz adres w formacie 192.168.1.10:$portNumber."
                            return@PrimaryAction
                        }
                        busy = true
                        status = "Łączę się z $host:$portNumber…"
                        scope.launch {
                            val outcome = withContext(Dispatchers.IO) {
                                runCatching {
                                    val key = LocalAdb(
                                        context = context,
                                        keyDir = CallKeys.keyDir(context)
                                    ).applicationKey()
                                    PairingClient.pair(host, portNumber, code, key)
                                }.getOrElse { error ->
                                    PairingClient.Outcome(false, "Nie udało się wczytać klucza: ${error.message}")
                                }
                            }
                            status = outcome.message
                            busy = false
                        }
                    }
                )
            }

            status?.let { text ->
                Text(text, style = MaterialTheme.typography.bodyLarge)
            }

            MetaText(
                "Jeśli parowanie się nie uda, sprawdź kolejność: najpierw otwórz okno parowania " +
                    "w Ustawieniach, potem przepisz kod i wróć tutaj. Kod jest ważny tylko dla " +
                    "jednej próby — po błędzie otwórz nowe okno i weź świeży."
            )
        }
    }
}

/** Adres IPv4 telefonu w sieci lokalnej — po nim adbd wystawia usługę parowania. */
private fun localAddress(): String? = runCatching {
    NetworkInterface.getNetworkInterfaces()
        .toList()
        .filter { it.isUp && !it.isLoopback }
        .flatMap { it.inetAddresses.toList() }
        .filterIsInstance<Inet4Address>()
        .firstOrNull { it.isSiteLocalAddress }
        ?.hostAddress
}.getOrNull()
