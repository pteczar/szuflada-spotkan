package pl.teczar.szuflada.ui.rec

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationManagerCompat
import pl.teczar.szuflada.rec.RecordingUiState
import pl.teczar.szuflada.ui.components.MetaText
import pl.teczar.szuflada.ui.components.PauseAction
import pl.teczar.szuflada.ui.components.ResumeAction
import pl.teczar.szuflada.ui.components.StopAction
import pl.teczar.szuflada.ui.library.formatDuration
import pl.teczar.szuflada.ui.theme.SzufladaColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecordingScreen(
    state: RecordingUiState,
    onBack: () -> Unit,
    onStop: () -> Unit,
    onPause: () -> Unit = {},
    onResume: () -> Unit = {}
) {
    val context = LocalContext.current
    val notificationsEnabled = remember {
        NotificationManagerCompat.from(context).areNotificationsEnabled()
    }
    Scaffold(
        containerColor = SzufladaColors.Surface,
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = "Wróć do szuflady")
                    }
                },
                title = { Text("Nagrywanie", style = MaterialTheme.typography.titleLarge) },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = SzufladaColors.Surface)
            )
        }
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(24.dp)
                // Ta sama czytelna kolumna co w reszcie aplikacji — na tablecie tekst nie idzie
                // na całą szerokość ekranu.
                .widthIn(max = 640.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            horizontalAlignment = Alignment.Start
        ) {
            // Na BOOX-ie licznik był drobny wobec 1860 px szerokości — powiększony,
            // żeby czas było widać z odległości ramienia.
            Text(
                formatDuration(state.elapsedMs),
                style = MaterialTheme.typography.headlineMedium.copy(
                    fontFamily = FontFamily.Monospace,
                    fontSize = 44.sp
                )
            )
            MetaText("Od ${state.startedAtLocal} · mikrofon urządzenia")
            if (state.paused) {
                Text(
                    "Nagranie wstrzymane — mikrofon zwolniony, wznowienie dopisuje do tego samego pliku.",
                    style = MaterialTheme.typography.bodyLarge
                )
            }
            // A01: bez zgody na powiadomienia pasek nie pokaże nagrywania, więc „Stop” z paska
            // nie zadziała. Mówimy to wprost i dajemy skrót do ustawień, zamiast milczeć.
            if (!notificationsEnabled) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .background(SzufladaColors.Highlight)
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        "Bez zgody na powiadomienia nie zatrzymasz nagrania z paska",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        "Nagrywanie trwa — użyj przycisku Stop tutaj albo włącz powiadomienia dla aplikacji.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    TextButton(onClick = {
                        runCatching {
                            context.startActivity(
                                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                    .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            )
                        }
                    }) { Text("Włącz powiadomienia") }
                }
            }
            if (state.error != null) {
                Text(state.error!!, color = SzufladaColors.Danger)
            }
            Text(
                // Na telefonie zdanie o BOOX Notes i rysiku było bez sensu.
                if (android.os.Build.MANUFACTURER.contains("onyx", true) ||
                    android.os.Build.MODEL.contains("BOOX", true)
                ) {
                    "Możesz wrócić do BOOX Notes i pisać rysikiem. Nagrywanie działa dalej, także przy zgaszonym ekranie."
                } else {
                    "Możesz zablokować ekran albo przejść do innej aplikacji — nagrywanie działa dalej."
                },
                style = MaterialTheme.typography.bodyLarge
            )
            Spacer(Modifier.height(8.dp))
            if (state.paused) {
                ResumeAction(onResume)
            } else {
                PauseAction(onPause)
            }
            Spacer(Modifier.height(8.dp))
            StopAction(onStop)
            Spacer(Modifier.height(24.dp))
            MetaText(
                "Plik zapisuje się na tym urządzeniu. Po Stop pytanie o temat pojawi się w szufladzie, " +
                    "a wysyłka na Dysk zacznie się automatycznie."
            )
        }
    }
}
