package pl.teczar.szuflada.ui.settings

import android.app.Activity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pl.teczar.szuflada.BuildConfig
import pl.teczar.szuflada.auth.AppLock
import pl.teczar.szuflada.auth.AuthLockPolicy
import pl.teczar.szuflada.data.ServiceLocator
import pl.teczar.szuflada.ui.components.DividerSoft
import pl.teczar.szuflada.ui.components.MetaText
import pl.teczar.szuflada.ui.components.PrimaryAction
import pl.teczar.szuflada.ui.components.SecondaryAction
import pl.teczar.szuflada.ui.components.StatusChip
import pl.teczar.szuflada.ui.components.ChipTone
import pl.teczar.szuflada.ui.theme.SzufladaColors

@OptIn(
    ExperimentalMaterial3Api::class,
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class
)
@Composable
fun SettingsScreen(
    vm: SettingsViewModel,
    onBack: () -> Unit,
    onOpenFolders: () -> Unit = {},
    onPickNotesFolder: () -> Unit = {},
    themeMode: String = "system",
    onThemeMode: (String) -> Unit = {},
    onOpenHelp: () -> Unit = {},
    onOpenPairing: () -> Unit = {},
    onAppLockChanged: () -> Unit = {},
    onLockNow: () -> Unit = {}
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    // Na czytniku nie ma modemu, więc sekcja o nagrywaniu rozmów byłaby instrukcją do przycisków,
    // których tam nie ma.
    // Odwołanie klucza odcina jedyną działającą drogę do nagrywania rozmów, a przycisk stoi
    // w przewijanym ekranie — bez pytania wystarczyło jedno niechciane dotknięcie.
    var confirmRevoke by androidx.compose.runtime.remember {
        androidx.compose.runtime.mutableStateOf(false)
    }
    // Warstwa uwierzytelnienia (#34): blokada aplikacji i „Blokuj ponownie”.
    var appLockAvailable by remember { mutableStateOf(AppLock.canAuthenticate(context)) }
    var appLockEnabled by remember { mutableStateOf(AppLock.isEnabled(context)) }
    var appLockTimeout by remember { mutableStateOf(AppLock.timeoutMs(context)) }
    val hasTelephony = context.packageManager
        .hasSystemFeature(android.content.pm.PackageManager.FEATURE_TELEPHONY)

    // Po powrocie z przeglądarki folderów nazwa biblioteki musi być aktualna.
    LaunchedEffect(Unit) {
        vm.refresh(); vm.refreshDndAccess()
        appLockAvailable = AppLock.canAuthenticate(context)
    }

    Scaffold(
        containerColor = SzufladaColors.Surface,
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = "Wróć")
                    }
                },
                title = { Text("Dysk Google i ustawienia", style = MaterialTheme.typography.titleLarge) },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = SzufladaColors.Surface)
            )
        }
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp)
                // Na BOOX-ie akapity szły na całą szerokość (ponad 120 znaków w linii).
                .widthIn(max = 720.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Pomoc na samym wierzchu: użytkownik szuka jej wtedy, gdy czegoś nie rozumie,
            // a nie po przewinięciu całego ekranu ustawień.
            if (hasTelephony) {
                Text("Nagrywanie rozmów", style = MaterialTheme.typography.titleMedium)
                MetaText(
                    "Telefon nie pyta o zgodę na nowy klucz debugowania, więc po reinstalacji " +
                        "aplikacja nie uzbroi nagrywania bez komputera. Parowanie kodem dodaje nasz " +
                        "klucz do zaufanych i rozwiązuje to na stałe."
                )
                MetaText(
                    if (pl.teczar.szuflada.call.pairing.PairingState.pairedAt(context) != null)
                        "Stan: sparowano — telefon zna klucz aplikacji."
                    else
                        "Stan: nie sparowano — uzbrojenie po reinstalacji wymaga komputera."
                )
                SecondaryAction("Parowanie z telefonem", onOpenPairing)

                // Tryb długożyjący (#22) — domyślnie wyłączony, włącza się świadomie.
                var longLived by androidx.compose.runtime.remember {
                    androidx.compose.runtime.mutableStateOf(
                        runCatching { pl.teczar.szuflada.call.CallArmer.isLongLived(context) }.getOrDefault(false)
                    )
                }
                androidx.compose.foundation.layout.Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                ) {
                    Text(
                        "Nagrywaj każdą rozmowę do wyłączenia",
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.weight(1f)
                    )
                    androidx.compose.material3.Switch(
                        checked = longLived,
                        onCheckedChange = { value ->
                            longLived = value
                            runCatching { pl.teczar.szuflada.call.CallArmer.setLongLived(context, value) }
                        }
                    )
                }
                MetaText(
                    "Tryb długożyjący: po uzbrojeniu demon zostaje w telefonie i nagrywa każdą " +
                        "kolejną rozmowę — także bez Wi-Fi — aż do wyłączenia przyciskiem albo " +
                        "restartu telefonu. Zmiana działa od następnego uzbrojenia."
                )
                MetaText(
                    "W tym trybie każda rozmowa — również prywatna — trafia do biblioteki i na " +
                        "Dysk. Gdy demon padnie, aplikacja to pokaże, ale ponowne uzbrojenie " +
                        "wymaga Wi-Fi."
                )

                // Auto-wznowienie po rozmowie telefonicznej (#29) — domyślnie włączone.
                var autoResumeAfterCall by androidx.compose.runtime.remember {
                    androidx.compose.runtime.mutableStateOf(
                        runCatching { ServiceLocator.settings.autoResumeAfterCall }.getOrDefault(true)
                    )
                }
                Text("Połączenie telefoniczne", style = MaterialTheme.typography.bodyLarge)
                MetaText(
                    "Gdy zadzwoni telefon, nagranie wstrzyma się i po rozmowie wznowi się samo — " +
                        "to samo spotkanie, jeden plik."
                )
                androidx.compose.foundation.layout.FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(
                        true to "Wznawiaj po rozmowie",
                        false to "Nie wznawiaj po rozmowie"
                    ).forEach { (value, label) ->
                        val onClick: () -> Unit = {
                            autoResumeAfterCall = value
                            runCatching { ServiceLocator.settings.autoResumeAfterCall = value }
                            Unit
                        }
                        if (value == autoResumeAfterCall) {
                            PrimaryAction(label, onClick)
                        } else {
                            SecondaryAction(label, onClick)
                        }
                    }
                }
            }

            Text("Pomoc", style = MaterialTheme.typography.titleMedium)
            MetaText(
                "Instrukcja: nagrywanie spotkań i rozmów, transkrypty, Dysk i oznaczenia na liście."
            )
            SecondaryAction("Otwórz pomoc", onOpenHelp)
            DividerSoft()

            // Blokada aplikacji (#34): cały ekran zasłonięty do czasu odcisku/PIN.
            Text("Bezpieczeństwo", style = MaterialTheme.typography.titleMedium)
            MetaText(
                "Blokada aplikacji zasłania listę spotkań, transkrypty i odsłuch, dopóki nie " +
                    "potwierdzisz tożsamości odciskiem palca albo kodem PIN. Nagrywanie spotkań " +
                    "i rozmów działa dalej, także przy zablokowanej aplikacji."
            )
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
            ) {
                Text(
                    "Blokada aplikacji",
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.weight(1f)
                )
                androidx.compose.material3.Switch(
                    checked = appLockEnabled,
                    enabled = appLockAvailable,
                    onCheckedChange = { value ->
                        appLockEnabled = value
                        AppLock.setEnabled(context, value)
                        onAppLockChanged()
                    }
                )
            }
            if (!appLockAvailable) {
                MetaText(
                    "Ustaw blokadę ekranu w Androidzie (kod PIN), żeby włączyć blokadę aplikacji. " +
                        "Bez niej system nie ma czym potwierdzić tożsamości."
                )
            }
            if (appLockEnabled) {
                Text(
                    "Blokuj ponownie po wyjściu z aplikacji",
                    style = MaterialTheme.typography.bodyLarge
                )
                androidx.compose.foundation.layout.FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AuthLockPolicy.TIMEOUTS.forEach { (ms, label) ->
                        val onClick: () -> Unit = {
                            appLockTimeout = ms
                            AppLock.setTimeoutMs(context, ms)
                        }
                        if (ms == appLockTimeout) {
                            PrimaryAction(label, onClick)
                        } else {
                            SecondaryAction(label, onClick)
                        }
                    }
                }
                SecondaryAction("Zablokuj teraz", onLockNow)
            }
            MetaText(
                "Blokada chroni tylko ekran aplikacji. Nie szyfruje plików na dysku telefonu " +
                    "ani nie zastępuje hasła do konta Google."
            )

            DividerSoft()
            Text("Konto", style = MaterialTheme.typography.titleMedium)
            when {
                !state.configured -> {
                    MetaText("Brak konfiguracji OAuth w tej instalacji. Dodaj clientId do oauth.properties i zbuduj ponownie.")
                }
                state.connected -> {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(state.email ?: "Konto Google", style = MaterialTheme.typography.bodyLarge)
                        }
                        StatusChip("Połączono", ChipTone.OK)
                    }
                    SecondaryAction("Rozłącz konto", { vm.disconnect() })
                }
                else -> {
                    MetaText("Połącz konto, aby wysyłać nagrania i odbierać transkrypty z Dysku.")
                    PrimaryAction("Połącz Dysk Google", { vm.connect(context as Activity) })
                    if (state.needsReconnect) {
                        MetaText("Wymagane ponowne połączenie: ${state.reason ?: "zgoda wygasła"}")
                    }
                }
            }

            DividerSoft()
            Text("Wygląd", style = MaterialTheme.typography.titleMedium)
            MetaText(
                "Motyw zmienia tylko kolory. Na e-inku jasny zwykle wygląda lepiej; " +
                    "na telefonie wieczorem wygodniejszy bywa ciemny."
            )
            androidx.compose.foundation.layout.FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(
                    "system" to "Jak system",
                    "light" to "Jasny",
                    "dark" to "Ciemny"
                ).forEach { (value, label) ->
                    if (value == themeMode) {
                        PrimaryAction(label, { onThemeMode(value) })
                    } else {
                        SecondaryAction(label, { onThemeMode(value) })
                    }
                }
            }

            DividerSoft()
            Text("Biblioteka", style = MaterialTheme.typography.titleMedium)
            MetaText(state.folderName ?: "Nie wybrano folderu")
            PrimaryAction("Przeglądaj foldery", onOpenFolders, enabled = state.connected)
            MetaText("Oba urządzenia muszą wskazać ten sam folder, aby widzieć tę samą szufladę.")

            DividerSoft()
            Text("Folder eksportu notatek (opcjonalnie)", style = MaterialTheme.typography.titleMedium)
            MetaText(state.notesExportName ?: "Nie wskazano")
            SecondaryAction(
                "Wskaż folder notatek",
                onPickNotesFolder,
                enabled = state.connected,
                // Ikona folderu: w tym miejscu wybiera się konkretny folder, nie „uprawnienie”.
                icon = androidx.compose.ui.res.painterResource(pl.teczar.szuflada.R.drawable.ic_folder)
            )

            if (hasTelephony) {
            DividerSoft()
            Text("Nagrywanie rozmów", style = MaterialTheme.typography.titleMedium)
            MetaText(
                "Rozmowy nagrywa proces uruchamiany przez powłokę telefonu. Umożliwia to klucz " +
                    "aplikacji — ten sam, który widać w oknie „Zezwól na debugowanie USB”."
            )
            MetaText(
                state.callKeyFingerprint?.let { "Odcisk klucza: $it" }
                    ?: "Brak klucza — pierwsze uzbrojenie go utworzy."
            )
            SecondaryAction("Odwołaj dostęp powłoki", { confirmRevoke = true })
            SecondaryAction(
                "Otwórz opcje programisty",
                { (context as? Activity)?.let { vm.openDeveloperSettings(it) } }
            )
            state.callRevokedMessage?.let { MetaText(it) }
            MetaText(
                if (state.dndAccess) "Powiadomienie o nagrywaniu jest widoczne także przy „Nie przeszkadzaj”."
                else "Przy włączonym „Nie przeszkadzaj” system ukrywa powiadomienie o nagrywaniu."
            )
            SecondaryAction(
                if (state.dndAccess) "Odśwież zgodę na Nie przeszkadzaj" else "Pokaż przy Nie przeszkadzaj",
                { (context as? Activity)?.let { vm.requestDndAccess(it) } }
            )

            }

            if (confirmRevoke) {
                androidx.compose.material3.AlertDialog(
                    onDismissRequest = { confirmRevoke = false },
                    title = { Text("Odwołać dostęp powłoki?") },
                    text = {
                        Text(
                            "Kasuje klucz aplikacji. Nagrywanie rozmów przestanie działać, dopóki " +
                                "telefon nie zatwierdzi nowego klucza. Tej czynności nie cofa jeden " +
                                "przycisk — nowy klucz trzeba parować albo zatwierdzić przy komputerze."
                        )
                    },
                    confirmButton = {
                        androidx.compose.material3.TextButton(
                            onClick = { confirmRevoke = false; vm.revokeCallAccess() }
                        ) { Text("Odwołaj") }
                    },
                    dismissButton = {
                        androidx.compose.material3.TextButton(onClick = { confirmRevoke = false }) {
                            Text("Anuluj")
                        }
                    }
                )
            }

            DividerSoft()
            Text("Uprawnienia", style = MaterialTheme.typography.titleMedium)
            MetaText(
                "Aplikacja prosi o pełny dostęp do Dysku, ponieważ potrzebuje: ostatnio otwieranych plików " +
                    "(także spoza biblioteki), przenoszenia wybranego pliku do folderu spotkania oraz zapisu " +
                    "danych odbudowy biblioteki w prywatnej przestrzeni aplikacji. Nie wysyła treści spotkań " +
                    "nigdzie indziej. Nagrania trafiają wyłącznie na Twoje konto Google."
            )

            DividerSoft()
            Text("Transkrypcja", style = MaterialTheme.typography.titleMedium)
            MetaText(
                "Transkrypcję uruchamiasz na komputerze akcją „Transkrybuj nagranie”. Wymagany jest lokalny " +
                    "Whisper i plik M4A pobrany przez Dysk Google dla komputerów. Aplikacja nie transkrybuje " +
                    "i nie korzysta z modeli językowych."
            )

            DividerSoft()
            MetaText("Wersja ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
        }
    }
}
